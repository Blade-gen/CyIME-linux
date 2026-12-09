package com.kingzcheung.xime.ui.render

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.caption.CaptionController
import com.kingzcheung.xime.ui.caption.CaptionScreen
import com.kingzcheung.xime.ui.caption.SegmentUi
import com.kingzcheung.xime.ui.caption.SpeakerUi
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar

/**
 * The whole caption page with a fixed conversation at a hospital window (two people, one written
 * reply, the last sentence still being said and not yet given a voice), for comparing layouts across
 * phone/tablet sizes and themes. Only draws when CYIME_RENDER_OUT=<dir> is set; the file name gets
 * CYIME_RENDER_TAG (e.g. before/after) and the device qualifiers.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptionPageRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-port-xxhdpi")
    @Test fun phonePortrait() = render("phone-port", "soft_blue", dark = false)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-port-xxhdpi")
    @Test fun phonePortraitDarkBlack() = render("phone-port-pureblack-dark", "pure_black", dark = true)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun phoneLandscape() = render("phone-land", "soft_blue", dark = false)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w1280dp-h800dp-land-xhdpi")
    @Test fun tabletLandscape() = render("tablet-land", "soft_blue", dark = false)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w800dp-h1280dp-port-xhdpi")
    @Test fun tabletPortrait() = render("tablet-port", "soft_blue", dark = true)

    // Split screen (user 2026-12-07: 「分屏的时候 尺寸调整到某些情况时 下面透明按钮和内容重叠了」): half a phone,
    // the smallest strip Android allows, and half a landscape tablet.
    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h420dp-land-xxhdpi")
    @Test fun phoneSplitHalf() = render("phone-split-half", "soft_blue", dark = false)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h260dp-land-xxhdpi")
    @Test fun phoneSplitSmall() = render("phone-split-small", "soft_blue", dark = true)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w640dp-h800dp-port-xhdpi")
    @Test fun tabletSplitHalf() = render("tablet-split-half", "soft_blue", dark = false)

    @Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h891dp-port-xxhdpi")
    @Test fun phoneOneSpeaker() = render("phone-one-speaker", "soft_blue", dark = false, oneSpeaker = true)

    private fun render(name: String, theme: String, dark: Boolean, oneSpeaker: Boolean = false) {
        val out = System.getenv("CYIME_RENDER_OUT")
        assumeTrue(!out.isNullOrEmpty())
        val context = ApplicationProvider.getApplicationContext<Context>()
        KeyboardThemes.initFromConfig(context)
        SettingsPreferences.setKeyboardTheme(context, theme)
        SettingsPreferences.setDarkMode(context, if (dark) 1 else 0)
        // Models present, as on a set-up phone: the page is judged without the first-run download banners.
        context.getSharedPreferences("caption_mode", Context.MODE_PRIVATE).edit().putBoolean("optional_models_dismissed", true).apply()
        val controller = CaptionController(context)
        listening(controller)
        fill(controller, oneSpeaker)
        rule.mainClock.autoAdvance = false
        rule.setContent { CaptionScreen(controller, onExit = {}) }
        rule.mainClock.advanceTimeBy(3000)
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { root.draw(android.graphics.Canvas(bitmap)) }
        File(out!!).mkdirs()
        val tag = System.getenv("CYIME_RENDER_TAG").orEmpty().ifEmpty { "page" }
        File(out, "caption-$tag-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The page as it is while listening (the status is private to the controller). */
    @Suppress("UNCHECKED_CAST")
    private fun listening(controller: CaptionController) {
        val field = CaptionController::class.java.getDeclaredField("status\$delegate").apply { isAccessible = true }
        (field.get(controller) as MutableState<CaptionController.Status>).value = CaptionController.Status.Listening
    }

    private fun fill(controller: CaptionController, oneSpeaker: Boolean) {
        val base = Calendar.getInstance().apply { set(2026, 11, 7, 14, 3, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val staff = SpeakerUi(1, 1)
        val patient = SpeakerUi(2, 2)
        val me = SpeakerUi(CaptionController.REPLY_SPEAKER, 0)
        controller.speakers.addAll(if (oneSpeaker) listOf(staff) else listOf(staff, patient, me))
        var id = 1L
        fun say(who: SpeakerUi?, atS: Int, durS: Int, text: String, final: Boolean = true) {
            val line = SegmentUi(id++, base + atS * 1000L)
            line.text = text
            line.speakerId = who?.id
            line.durationMs = durS * 1000L
            line.confirmed = final
            line.reveal.showAll()
            controller.segments.add(line)
        }
        if (oneSpeaker) {
            say(staff, 0, 4, "各位好，今天的会主要说三件事。")
            say(staff, 6, 6, "第一，下周一开始食堂改到地下一层，早饭七点开门。")
            say(staff, 14, 7, "第二，体检报告已经发到各部门，没拿到的找小王。")
            say(staff, 23, 5, "第三，年底总结周五前交，")
            say(staff, 30, 4, "格式和去年一样", final = false)
            return
        }
        say(staff, 0, 3, "您好，请问挂的是哪个科？")
        say(patient, 4, 3, "内科，医保卡要给您吗？")
        say(staff, 8, 4, "医保卡不用，身份证原件给我看一下。")
        say(staff, 13, 2, "复印件不用。")
        say(patient, 16, 2, "好，给您。")
        say(staff, 19, 6, "内科在三楼，出电梯右转，A017 号到三号窗口。")
        say(me, 26, 1, "好的，谢谢")
        say(staff, 28, 3, "您先坐那边等叫号，")
        // Still being said; its voice is not known yet.
        say(null, 32, 2, "大概还要二十分钟", final = false)
    }
}
