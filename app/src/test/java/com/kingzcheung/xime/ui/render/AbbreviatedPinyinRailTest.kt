package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.PinyinSyllableChoices
import com.kingzcheung.xime.rime.PinyinSyllableOption
import com.kingzcheung.xime.rime.RimeCandidate
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.service.CandidateState
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardDispatchAction
import com.kingzcheung.xime.ui.keyboard.KeyboardView
import com.kingzcheung.xime.ui.keyboard.PreeditEditCallbacks
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 26 键简拼 ym 显示为 y'm。这里模拟引擎的读音回调，实际的音节图由原生测试核对。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h760dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AbbreviatedPinyinRailTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun expandedAndSingleCharacterPagesKeepTheReadingRailForInitials() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val vm = spy(KeyboardViewModel(app))
        val state = mutableStateOf(CandidateState())
        val picks = mutableListOf<String>()
        val first = listOf("ye", "yao", "you", "yi", "yu", "yuan", "yin")
        val second = listOf("mei", "ma", "mian", "ming", "men", "mi")
        var raw = "ym"
        var selected: String? = null
        fun show(reading: String?) {
            selected = reading
            val words = when (reading) {
                "ye" -> listOf("也没", "页面", "夜幕", "爷们", "也", "页", "业", "夜", "叶", "野", "耶", "爷")
                "yao" -> listOf("要么", "要买", "要命", "要", "药", "摇", "腰", "咬", "邀", "遥", "妖")
                else -> listOf("也没", "页面", "有吗", "要么", "又没", "一面", "玉米", "郁闷", "幽默",
                    "一名", "一枚", "要买", "一门", "圆满", "以免", "有没", "要命", "一秒", "一米",
                    "一幕", "隐瞒", "优美", "域名", "羊毛", "羽毛", "也", "要", "有", "一", "于", "叶",
                    "业", "页", "以", "已", "元", "用", "因", "月", "药", "摇", "腰", "咬", "邀", "遥", "妖")
            }
            state.value = CandidateState(engineRevision = state.value.engineRevision + 1,
                inputText = raw, preeditText = raw.toList().joinToString("'"), candidates = words.take(5), isComposing = true,
                hasNextPage = true, expandedCandidatesLoaded = true,
                expandedCandidates = words.map { RimeCandidate(it, "") })
        }
        fun choices(): PinyinSyllableChoices {
            val start = if (selected == null) 0 else 1
            val labels = if (raw[start] == 'y') first else second
            return PinyinSyllableChoices(1, "rime_ice", state.value.engineRevision, raw, 0, "",
                labels.mapIndexed { i, label -> PinyinSyllableOption(i, label, start, start + 1) },
                chosen = start)
        }
        var hold = true
        var hasReadings = true
        var reject = true
        val undos = mutableListOf<String>()
        var deliver: (() -> Unit)? = null
        val callbacks = KeyboardCallbacks(
            onKeyPress = { key, _ -> error("Unexpected key $key") },
            onCandidateSelect = { error("Unexpected commit") },
            onCommitText = { error("Unexpected symbol $it") },
            preeditEdit = PreeditEditCallbacks(
                onRequestPinyinSyllables = { revision, reply ->
                    val snapshot = choices()
                    assertEquals(revision, snapshot.engineRevision)
                    if (hold) deliver = { reply(snapshot) } else reply(snapshot.takeIf { hasReadings })
                },
                onSelectPinyinSyllable = { snapshot, index, reply ->
                    assertEquals(state.value.engineRevision, snapshot.engineRevision)
                    assertEquals(raw, snapshot.inputText)
                    val option = snapshot.options[index]
                    assertEquals(0, option.start)
                    assertEquals(1, option.end)
                    if (reject) {
                        reject = false
                        reply(null)
                    } else {
                        picks += option.pinyin
                        show(option.pinyin)
                        reply(choices())
                    }
                },
                onUndoPinyinSyllable = { snapshot, _, reply ->
                    assertEquals(state.value.engineRevision, snapshot.engineRevision)
                    assertEquals(1, snapshot.chosen)
                    undos += snapshot.inputText
                    show(null)
                    reply(choices())
                },
            ))
        doReturn(mock<T9InputController>()).whenever(vm).bindT9Controller(callbacks)
        rule.runOnIdle {
            vm.dispatch(KeyboardDispatchAction.InputSessionStarted(false, "rime_ice"))
            show(null)
        }
        rule.setContent {
            KeyboardView(vm, KeyboardUiState(currentSchemaId = "rime_ice", isDarkTheme = true,
                inputSessionId = 1, keyboardHeightDp = 276), callbacks,
                modifier = Modifier.size(360.dp, 276.dp).testTag("keyboard"), candidateState = state,
                inputSessionManagedByHost = true)
        }
        val rail = hasAnyAncestor(hasTestTag("expanded-pinyin-options"))
        fun item(text: String) = rule.onNode(hasText(text) and rail, useUnmergedTree = true)
        fun noSymbols() = listOf("？", "！", "……", "~").forEach { item(it).assertDoesNotExist() }
        rule.onNodeWithTag("candidate-expansion").performClick()
        rule.onNodeWithTag("expanded-filter-key").assertIsDisplayed()
        noSymbols()
        rule.runOnIdle { hold = false; requireNotNull(deliver).invoke() }
        // 选音被拒后仍可重选，不把下一次点击变成符号上屏。
        item("ye").performClick()
        item("ye").assertIsDisplayed()
        item("yao").assertIsDisplayed()
        noSymbols()
        for (code in listOf("ym", "yy")) {
            if (raw != code) rule.runOnIdle { raw = code; show(null) }
            rule.onNodeWithTag("expanded-pinyin-options", true).performScrollToIndex(first.lastIndex)
            item("ye").assertIsNotDisplayed()
            // 不依赖第二次查询。即使下个声母相同，选完末项也应看到新音节的首项。
            rule.runOnIdle { hold = true }
            item("yin").assertIsDisplayed().performClick()
            item(if (code == "ym") "mei" else "ye").assertIsDisplayed()
            rule.onNodeWithTag("expanded-delete-key", true).performTouchInput { click(center) }
            item("ye").assertIsDisplayed()
            rule.runOnIdle {
                assertEquals(code, state.value.inputText)
                assertEquals(null, selected)
                hold = false
            }
        }
        assertEquals(listOf("ym", "yy"), undos)
        rule.runOnIdle { raw = "ym"; show(null) }
        for (single in listOf(false, true)) {
            if (single) {
                rule.runOnIdle { show(null) }
                rule.onNodeWithTag("expanded-filter-key").performClick()
                rule.onNodeWithText("也没", true).assertDoesNotExist()
                rule.onNodeWithText("要", true).assertIsDisplayed()
            } else {
                rule.onNodeWithText("要么", true).assertIsDisplayed()
            }
            item("ye").assertIsDisplayed()
            item("yao").assertIsDisplayed()
            noSymbols()
            save(if (single) "ym-single" else "ym-expanded")
            item(if (single) "yao" else "ye").performClick()
            item("mei").assertIsDisplayed()
            item("ye").assertDoesNotExist()
            noSymbols()
            rule.onNodeWithText(if (single) "要" else "也没", true).assertIsDisplayed()
            rule.onNodeWithText(if (single) "也" else "要么", true).assertDoesNotExist()
            rule.runOnIdle {
                assertEquals(single, vm.singleCharFilter.value)
                assertEquals("ym", state.value.inputText)
            }
            save(if (single) "ym-yao-single" else "ym-ye")
        }
        assertEquals(listOf("yin", "yin", "ye", "yao"), picks)
        // 已经换码时，不可点上一次的读音。组字时确实查不出读音，左栏也空着、不放会直接上屏的标点（#847），
        // 迟到的查询也不能把上一次的读音放回来。
        rule.runOnIdle { hold = true; deliver = null; show(null) }
        item("mei").assertDoesNotExist()
        noSymbols()
        rule.runOnIdle { hold = false; hasReadings = false; show(null) }
        noSymbols()
        rule.runOnIdle { requireNotNull(deliver).invoke() }
        item("ye").assertDoesNotExist()
        noSymbols()
    }

    @Test fun backspaceWaitsForEachReadingEditAndDiscardsStaleDeletes() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val vm = spy(KeyboardViewModel(app))
        val state = mutableStateOf(CandidateState())
        val session = mutableStateOf(1L)
        val undos = mutableListOf<Int>()
        var pending: ((PinyinSyllableChoices?) -> Unit)? = null
        var rejected: (() -> Unit)? = null
        var chosen = 0
        fun show(count: Int, raw: String = "ym") {
            chosen = count
            val words = listOf("也没", "页面", "有吗", "要么", "又没", "一面", "玉米", "郁闷", "幽默")
            state.value = CandidateState(engineRevision = state.value.engineRevision + 1,
                inputText = raw, preeditText = raw, candidates = words.take(5), isComposing = true,
                hasNextPage = true, expandedCandidatesLoaded = true,
                expandedCandidates = words.map { RimeCandidate(it, "") })
        }
        fun choices(): PinyinSyllableChoices {
            val start = chosen.coerceAtMost(1)
            val raw = state.value.inputText
            val reading = if (raw[start] == 'y') "ye" else "mei"
            return PinyinSyllableChoices(session.value, "rime_ice", state.value.engineRevision, raw, 0, "",
                listOf(PinyinSyllableOption(0, reading, start, start + 1)), chosen = chosen)
        }
        val callbacks = KeyboardCallbacks(
            onKeyPress = { key, _ -> error("Unexpected raw key $key") },
            onCandidateSelect = { error("Unexpected commit") },
            preeditEdit = PreeditEditCallbacks(
                onRequestPinyinSyllables = { _, reply -> reply(choices()) },
                onSelectPinyinSyllable = { snapshot, _, reply ->
                    assertEquals(choices(), snapshot)
                    check(pending == null)
                    pending = reply
                },
                onUndoPinyinSyllable = { snapshot, notConsumed, reply ->
                    assertEquals(choices(), snapshot)
                    check(pending == null)
                    undos += snapshot.chosen
                    rejected = notConsumed
                    pending = reply
                },
            ))
        doReturn(mock<T9InputController>()).whenever(vm).bindT9Controller(callbacks)
        rule.runOnIdle {
            vm.dispatch(KeyboardDispatchAction.InputSessionStarted(false, "rime_ice"))
            show(0)
        }
        rule.setContent {
            KeyboardView(vm, KeyboardUiState(currentSchemaId = "rime_ice", isDarkTheme = true,
                inputSessionId = session.value, keyboardHeightDp = 276), callbacks,
                modifier = Modifier.size(360.dp, 276.dp), candidateState = state, inputSessionManagedByHost = true)
        }
        fun delete() = rule.onNodeWithTag("expanded-delete-key", true).performTouchInput { click(center) }
        fun complete(count: Int) = rule.runOnIdle {
            val reply = requireNotNull(pending)
            pending = null
            show(count)
            reply(choices())
        }
        val rail = hasAnyAncestor(hasTestTag("expanded-pinyin-options"))
        fun item(text: String) = rule.onNode(hasText(text) and rail, true)
        rule.onNodeWithTag("candidate-expansion").performClick()
        item("ye").performClick()
        delete()
        assertEquals(emptyList<Int>(), undos)
        complete(1)
        assertEquals(listOf(1), undos)
        complete(0)
        item("ye").assertIsDisplayed()

        rule.runOnIdle { show(2) }
        item("mei").assertIsDisplayed()
        delete()
        delete()
        assertEquals(listOf(1, 2), undos)
        complete(1)
        assertEquals(listOf(1, 2, 1), undos)
        complete(0)
        item("ye").assertIsDisplayed()
        assertEquals("ym", state.value.inputText)

        // 旧撤销失败时，普通删除和排队的第二次退格都不能落到新编码或新输入框。
        for (switchSession in listOf(false, true)) {
            rule.runOnIdle { show(1) }
            item("mei").assertIsDisplayed()
            delete()
            delete()
            rule.runOnIdle {
                if (switchSession) session.value++ else show(0, "yy")
            }
            rule.runOnIdle { pending = null; requireNotNull(rejected).invoke() }
        }
        assertEquals(listOf(1, 2, 1, 1, 1), undos)
    }

    private fun save(name: String) {
        val out = System.getenv("CYIME_RENDER_OUT") ?: return
        val root = rule.activity.window.decorView
        val bounds = rule.onNodeWithTag("keyboard", true).fetchSemanticsNode().boundsInWindow
        val bitmap = Bitmap.createBitmap(bounds.width.toInt(), bounds.height.toInt(), Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(Canvas(bitmap).apply { translate(-bounds.left, -bounds.top) }) }
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
