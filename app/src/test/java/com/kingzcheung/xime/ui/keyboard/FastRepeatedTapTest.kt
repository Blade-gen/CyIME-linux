package com.kingzcheung.xime.ui.keyboard

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 打快了吞键（用户反馈 10-30）：小鹤双拼打「输入」= uuru，两只拇指交替按同一个 u，
 * 前一下还没抬后一下已按下，后一下不能丢。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h1280dp-xhdpi")
class FastRepeatedTapTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val typed = StringBuilder()
    private var touchSlop = 0f
    private var chineseGlideTraces = 0

    private fun show(schema: String = "", ascii: Boolean = false, width: Int = 360, height: Int = 240,
                     prefs: KeyboardInputPreferences = KeyboardInputPreferences()) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        KeysConfigHelper.loadConfig(app)
        KeysConfigHelper.setActiveKeyboardSchema(schema)
        com.kingzcheung.xime.ui.theme.KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val vm = KeyboardViewModel(app)
        val onKeyPress: (String) -> Unit = { key -> typed.append(key) }
        rule.setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            CompositionLocalProvider(LocalKeyboardExplicitWidth provides true,
                LocalKeyboardInputActions provides KeyboardInputActions(
                    onLetterSwipeAction = { typed.append(it.removePrefix("text:")) }),
                LocalKeyboardInputPreferences provides prefs) {
                MaterialTheme {
                    Box(Modifier.requiredSize(width.dp, height.dp)) {
                        KeyboardLayout(onKeyPress, vm, KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {},
                            glide = GlideCallbacks(
                                onGlideWord = { _, _ -> }, onGlideCode = { _, _, _ -> },
                                // 中文滑行抬手交出轨迹时同步调用，不依赖后台词库的识别结果。
                                onGlidePreviewHold = { chineseGlideTraces++; null },
                            )),
                            KeyboardUiState(currentSchemaId = schema, isAsciiMode = ascii), ascii,
                            Modifier.requiredSize(width.dp, height.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun point(letter: Char): Offset {
        val single = "qwerty-key:$letter"
        val tag = if (runCatching { rule.onNodeWithTag(single, true).fetchSemanticsNode() }.isSuccess) single
            else "qwerty-key:" + listOf("qw", "er", "ty", "ui", "op", "as", "df", "gh", "jk", "zx", "cv", "bn").first { letter in it }
        val bounds = rule.onNodeWithTag(tag, true).fetchSemanticsNode().boundsInRoot
        val pair = tag.substringAfter(':')
        return if (pair.length == 2) Offset(bounds.left + bounds.width * (pair.indexOf(letter) * 2 + 1) / 4f, bounds.center.y)
            else bounds.center
    }

    /** 一组触摸一次注入，相邻事件隔 [gap] 毫秒，远短于长按。 */
    private fun touches(gap: Long = 40L, block: TouchInjectionScope.(step: () -> Unit) -> Unit) {
        rule.onRoot().performTouchInput { block { advanceEventTime(gap) } }
        rule.waitForIdle()
    }

    /** 两只拇指：右拇指 u，左拇指 u（右拇指还没抬），左拇指 r，右拇指 u。 */
    private fun alternatingThumbsUuru(expected: String) {
        val u = point('u'); val r = point('r')
        touches { step ->
            down(0, u); step()
            down(1, u); step()
            up(0); step()
            down(0, r); step()
            up(1); step()
            down(1, u); step()
            up(0); step()
            up(1)
        }
        assertEquals(expected, typed.toString())
    }

    @Test fun alternatingThumbs26() { show(); alternatingThumbsUuru("uuru") }

    @Test fun alternatingThumbsEnglishGlide() {
        show(ascii = true, prefs = KeyboardInputPreferences(glideTyping = true)); alternatingThumbsUuru("uuru")
    }

    /**
     * 用户 11-10：开着滑行快打吞键。手指在键上挪了一点（过了触摸阈值、没成滑行），这一下照常出字；
     * 两手交替时也一样（中文滑行走同一个按键手势）。
     */
    @Test fun driftingTapWithGlideStillTypes() {
        show(ascii = true, prefs = KeyboardInputPreferences(glideTyping = true))
        val g = point('g'); val h = point('h')
        // xhdpi：触摸阈值 8dp = 16px，这里挪 24px，还在 g 键里。
        touches { step -> down(0, g); step(); moveTo(0, g + Offset(24f, 6f)); step(); up(0) }
        assertEquals("g", typed.toString())
        touches { step -> down(0, h); step(); moveTo(0, h + Offset(-20f, -10f)); step(); down(1, g); step(); up(0); step(); up(1) }
        assertEquals("ghg", typed.toString())
    }

    /**
     * 用户 11-11「打两个字第二个字被吞」：快打时落在键的上沿，手指往上抖进上一排（半个键高，不到滑行接管的距离），
     * 以前出了键又超过 0.6 个短边，不算点按也不是滑行，这一下没了。现在照常出字；中文滑行同一个按键手势。
     */
    private fun upwardDriftTypesG() {
        val bounds = rule.onNodeWithTag("qwerty-key:g", true).fetchSemanticsNode().boundsInRoot
        val start = Offset(bounds.center.x, bounds.top + 4f)
        touches { step ->
            down(0, start); step()
            moveTo(0, start - Offset(0f, bounds.height * 0.25f)); step()
            moveTo(0, start - Offset(0f, bounds.height * 0.5f)); step()
            up(0)
        }
        assertEquals("g", typed.toString())
    }

    @Test fun upwardDriftOffTheKeyWithEnglishGlideStillTypes() {
        show(ascii = true, prefs = KeyboardInputPreferences(glideTyping = true)); upwardDriftTypesG()
    }

    @Test fun upwardDriftOffTheKeyWithChineseGlideStillTypes() {
        show("rime_ice", prefs = KeyboardInputPreferences(chineseGlideTyping = true)); upwardDriftTypesG()
    }

    /** 14 键点双字母键提交整键：四下都要到。 */
    @Test fun alternatingThumbs14() { show("pinyin_14jian"); alternatingThumbsUuru("uiuierui") }

    /** 后按下的手指先抬起：两下都算，顺序按按下的先后。 */
    @Test fun secondFingerLiftsFirst() {
        show()
        val u = point('u')
        touches { step -> down(0, u); step(); down(1, u); step(); up(1); step(); up(0) }
        assertEquals("uu", typed.toString())
    }

    /** 第一根手指一直没抬，同一键上又连点两下：三下都算，抬起那根旧手指不再多出一个。 */
    @Test fun oldFingerStillDownWhileTappingAgain() {
        show()
        val u = point('u')
        touches { step ->
            down(0, u); step()
            down(1, u); step(); up(1); step()
            down(2, u); step(); up(2); step()
            up(0)
        }
        assertEquals("uuu", typed.toString())
    }

    /** 同一根手指快速连点，每下照常一个。 */
    @Test fun oneFingerFastTaps() {
        show()
        val u = point('u'); val r = point('r')
        touches(gap = 20L) { step ->
            down(0, u); step(); up(0); step()
            down(0, u); step(); up(0); step()
            down(0, r); step(); up(0); step()
            down(0, u); step(); up(0)
        }
        assertEquals("uuru", typed.toString())
    }

    // ---- 几根手指交叠时按按下的先后出字。 ----
    // 以前各键各管各的、抬手才出字：后按的键先抬手，出来的顺序就反了（按着 n 点 i 出 in，按着空格点下一个字母，
    // 字母先进了拼音）。

    private fun center(tag: String): Offset = rule.onNodeWithTag(tag, true).fetchSemanticsNode().boundsInRoot.center

    /** [first] 按下没抬，[second] 按下并先抬起，[first] 最后抬。 */
    private fun nested(first: Offset, second: Offset) {
        touches { step -> down(0, first); step(); down(1, second); step(); up(1); step(); up(0) }
    }

    @Test fun nestedLettersTypeInPressOrder26() { show(); nested(point('n'), point('i')); assertEquals("ni", typed.toString()) }

    @Test fun nestedLettersTypeInPressOrderEnglishGlide() {
        show(ascii = true, prefs = KeyboardInputPreferences(glideTyping = true))
        nested(point('n'), point('i'))
        assertEquals("ni", typed.toString())
    }

    @Test fun nestedLettersTypeInPressOrderChineseGlide() {
        show("rime_ice", prefs = KeyboardInputPreferences(chineseGlideTyping = true))
        nested(point('n'), point('i'))
        assertEquals("ni", typed.toString())
    }

    /** #813：每 50 ms 按下一个字母，双指时 y 往上挪过 touchSlop，o 先抬，u 按下后 y 才抬。 */
    @Test fun rapidYouWithSymbolSwipes() {
        show("rime_ice", prefs = KeyboardInputPreferences(symbolSwipeDp = 50f,
            chineseLetterSwipes = mapOf("y.up" to "text:6")))
        val y = point('y'); val o = point('o'); val u = point('u')
        // 先确认这颗键真的有上滑动作，避免没有绑定方向的普通触摸也让用例通过。
        touches { _ ->
            down(0, y); moveTo(0, y + Offset(0f, -60.dp.toPx()), delayMillis = 50L); up(0)
        }
        assertEquals("6", typed.toString())
        for (overlap in listOf(false, true)) {
            typed.clear()
            touches(gap = 25L) { step ->
                repeat(100) {
                    down(0, y)
                    if (overlap) moveTo(0, y + Offset(0f, -(touchSlop + 4f)), delayMillis = 25L)
                    else { step(); up(0) }
                    step()
                    down(1, o); step(); up(1); step()
                    down(1, u); step()
                    if (overlap) up(0)
                    up(1); step()
                }
            }
            assertEquals("overlap=$overlap", "you".repeat(100), typed.toString())
            assertEquals(0, chineseGlideTraces)
        }
    }

    /** #813：真实的 26 键父层不能把两指横跨 y、o、u 的距离拼成一条滑行。 */
    @Test fun rapidYouWithChineseGlide() {
        show("rime_ice", prefs = KeyboardInputPreferences(chineseGlideTyping = true))
        val y = point('y'); val o = point('o'); val u = point('u')
        for (interval in listOf(10L, 20L, 40L, 50L, 60L)) {
            for (drift in listOf(false, true)) {
                typed.clear()
                touches(gap = interval / 2) { step ->
                    down(0, y)
                    if (drift) moveTo(0, y + (u - y) * 0.4f, delayMillis = interval / 2) else step()
                    step()
                    down(1, o); step()
                    up(1); step()
                    down(1, u); step()
                    up(0); step()
                    up(1)
                }
                val case = "interval=$interval drift=$drift"
                assertEquals(case, 0, chineseGlideTraces)
                assertEquals(case, "you", typed.toString())
            }
        }
    }

    /** 相同键位由同一根手指连续划过，必须真正交给中文滑行且不附带点按。 */
    @Test fun continuousYouStrokeWithChineseGlide() {
        show("rime_ice", prefs = KeyboardInputPreferences(chineseGlideTyping = true))
        val y = point('y'); val o = point('o'); val u = point('u')
        touches { _ ->
            down(0, y)
            moveTo(0, o, delayMillis = 50L)
            moveTo(0, u, delayMillis = 50L)
            up(0)
        }
        assertEquals(1, chineseGlideTraces)
        assertEquals("", typed.toString())
    }

    /** 14 键点双字母键提交整键：n 在 bn 键上，i 在 ui 键上。 */
    @Test fun nestedKeysTypeInPressOrder14() { show("pinyin_14jian"); nested(point('n'), point('i')); assertEquals("bnui", typed.toString()) }

    /** 第一根手指一直按着，另一根手指连点两个键：三个字母按按下的先后。 */
    @Test fun firstLetterHeldThroughTwoTaps() {
        show()
        val h = point('h'); val a = point('a'); val o = point('o')
        touches { step ->
            down(0, h); step()
            down(1, a); step(); up(1); step()
            down(1, o); step(); up(1); step()
            up(0)
        }
        assertEquals("hao", typed.toString())
    }

    /** 开着滑行时前一根手指挪了一点（没成滑行）：照样按按下的先后。 */
    @Test fun nestedLettersWithDriftAndGlide() {
        show(ascii = true, prefs = KeyboardInputPreferences(glideTyping = true))
        val g = point('g'); val h = point('h')
        touches { step ->
            down(0, g); step(); moveTo(0, g + Offset(24f, 6f)); step()
            down(1, h); step(); up(1); step()
            up(0)
        }
        assertEquals("gh", typed.toString())
    }

    /** 空格还没抬就点了下一个字母：空格在前。 */
    @Test fun letterTappedWhileSpaceIsStillDown() {
        show(); nested(center("space-key"), point('a')); assertEquals("spacea", typed.toString())
    }

    /** 最后一个字母还没抬就点了空格：字母在前。 */
    @Test fun spaceTappedWhileLetterIsStillDown() {
        show(); nested(point('a'), center("space-key")); assertEquals("aspace", typed.toString())
    }

    /** 字母还没抬就点了删除：先出字母再删（删掉的是它）。 */
    @Test fun deleteTappedWhileLetterIsStillDown() {
        show(); nested(point('a'), center("qwerty-delete-key")); assertEquals("adelete", typed.toString())
    }

    /** 删除还没抬就点了下一个字母：先删再出字母（以前删掉的是刚打的这个字母）。 */
    @Test fun letterTappedWhileDeleteIsStillDown() {
        show(); nested(center("qwerty-delete-key"), point('a')); assertEquals("deletea", typed.toString())
    }

    /** 字母还没抬就点了回车：字母在前。 */
    @Test fun enterTappedWhileLetterIsStillDown() {
        show(); nested(point('a'), center("qwerty-enter-key")); assertEquals("aenter", typed.toString())
    }

    /** 反例：后按的键后抬（平常的两指交替）一直是按下的先后，不变。 */
    @Test fun rolloverKeepsPressOrder() {
        show()
        val n = point('n'); val i = point('i')
        touches { step -> down(0, n); step(); down(1, i); step(); up(0); step(); up(1) }
        assertEquals("ni", typed.toString())
    }
}
