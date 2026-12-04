package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** 两指交替，按下间隔 50 ms、按住 75 ms。只数按键主体，排除初始布局和候选变化。 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w360dp-h480dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PressDrawScopeTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val runs = AtomicInteger()
    private var tracing = true
    private val tracer = object : CompositionTracer {
        override fun isTraceInProgress() = tracing
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            if (info.contains(".SwipeableKeyButton (") || info.contains(".KeyButton (")) runs.incrementAndGet()
        }
        override fun traceEventEnd() {}
    }

    @After fun stop() { tracing = false }

    @Test fun twoFingersKeepBothCapsIndependent() {
        AppFonts.initialize(rule.activity.application)
        Composer.setTracer(tracer)
        val output = StringBuilder()
        val mode = mutableIntStateOf(0)
        rule.setContent {
            XimeTheme(darkTheme = false) {
                val prefs = KeyboardInputPreferences(keyHighlightEnabled = mode.intValue != 0,
                    keyAnimationEnabled = mode.intValue == 2, keyGlowEnabled = mode.intValue == 2)
                CompositionLocalProvider(LocalKeyboardInputPreferences provides prefs) {
                    Row(Modifier.width(320.dp).height(68.dp).testTag("row")) {
                        SwipeableKeyButton("a", { output.append('a') }, Color.LightGray, Color.Black, Modifier.weight(1f))
                        SwipeableKeyButton("b", { output.append('b') }, Color.LightGray, Color.Black, Modifier.weight(1f))
                        KeyButton("1", { output.append('1') }, Color.LightGray, Color.Black, Modifier.weight(1f))
                        KeyButton("2", { output.append('2') }, Color.LightGray, Color.Black, Modifier.weight(1f))
                    }
                }
            }
        }
        val row = rule.onNodeWithTag("row")
        val labels = "ab12"
        val positions = labels.map { rule.onNodeWithText(it.toString(), true).fetchSemanticsNode().boundsInRoot.center }
        val origin = row.fetchSemanticsNode().boundsInRoot.topLeft
        val bounds = row.fetchSemanticsNode().boundsInWindow
        fun shot(name: String): Bitmap {
            val view = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnIdle { view.draw(android.graphics.Canvas(bmp)) }
            val crop = Bitmap.createBitmap(bmp, bounds.left.toInt(), bounds.top.toInt(), bounds.width.toInt(), bounds.height.toInt())
            System.getenv("CYIME_RENDER_OUT")?.let { dir ->
                File(dir).mkdirs()
                File(dir, "keys-$name.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return crop
        }
        assertTrue("tracer", runs.get() >= 4)
        for (m in 0..2) {
            rule.runOnIdle { mode.intValue = m }
            rule.waitForIdle()
            val rest = shot("$m-rest")
            runs.set(0)
            output.clear()
            rule.mainClock.autoAdvance = false
            fun tick() { rule.mainClock.advanceTimeBy(25, ignoreFrameDuration = true); rule.waitForIdle() }
            for (i in 0 until 8) {
                row.performTouchInput {
                    if (i != 0) advanceEventTime(if (i == 1) 50 else 25)
                    down(i % 2, positions[i % 4] - origin)
                }
                tick()
                if (i == 1) {
                    val both = shot("$m-both")
                    assertEquals("held mode=$m", m == 0, rest.sameAs(both))
                }
                if (i != 0) {
                    row.performTouchInput { advanceEventTime(25); up((i - 1) % 2) }
                    tick()
                    if (i == 1 && m == 1) {
                        val one = shot("one")
                        assertEquals(rest.getPixel(32, 50), one.getPixel(32, 50))
                        assertNotEquals(rest.getPixel(192, 50), one.getPixel(192, 50))
                    }
                } else tick()
            }
            row.performTouchInput { advanceEventTime(50); up(1) }
            rule.mainClock.autoAdvance = true
            rule.waitForIdle()
            assertEquals("ab12ab12", output.toString())
            assertTrue("released mode=$m", rest.sameAs(shot("$m-up")))
            println("PRESS_DRAW mode=$m submitted=${output.length} bodyRuns=${runs.get()}")
        }
    }
}
