package com.kingzcheung.xime.ui.render

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.ui.keyboard.sentenceCandidateGesture
import com.kingzcheung.xime.ui.keyboard.sentenceCandidateText
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w600dp-h420dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SentenceSingleDragTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val words = "明天开会讨论输入法"
    private lateinit var layout: TextLayoutResult
    private val selected = mutableListOf<IntRange>()
    private var preview: IntRange? = null
    private var focus = Offset.Unspecified
    private var taps = 0
    private var menus = 0
    private fun mount(allowSingle: Boolean = true, width: Int = 240) {
        rule.setContent {
            var marked by remember { mutableStateOf<IntRange?>(null) }
            Box(Modifier.background(Color.White).padding(48.dp)
                .combinedClickable(onClick = { taps++ }, onLongClick = null)) {
                BasicText(sentenceCandidateText(words, 0, marked, null, Color.Blue),
                    // Robolectric cannot destroy the platform Magnifier surface. Assert its source coordinate
                    // below and render the production text highlight with the actual pointer handler instead.
                    Modifier.width(width.dp).testTag("sentence").sentenceCandidateGesture(
                        words, allowSingle, { layout }, { focus = it }, { preview = it; marked = it },
                        { a, b -> selected.add(a until b) }, { menus++ }),
                    style = TextStyle(color = Color.Black, fontSize = 24.sp), maxLines = 2, onTextLayout = { layout = it })
            }
        }
        rule.waitForIdle()
    }
    private val text get() = rule.onNodeWithTag("sentence", useUnmergedTree = true)
    private fun center(i: Int) = layout.getBoundingBox(i).center
    private fun hold(i: Int) {
        text.performTouchInput { down(center(i)) }
        rule.mainClock.advanceTimeBy(650)
    }
    private fun move(p: Offset) { text.performTouchInput { moveTo(p) } }
    private fun release() { text.performTouchInput { up() }; rule.waitForIdle() }
    @Test fun tapCommitsAndIdleHoldKeepsTheMenu() {
        mount()
        text.performTouchInput { down(center(1)); up() }
        hold(2); move(center(2) + Offset(1f,-1f)); release()
        assertEquals(1,taps);assertEquals(1,menus);assertTrue(selected.isEmpty())
    }
    @Test fun liftingThenSlidingTargetsOneCharacterOnTheTouchedLine() {
        mount(width = 132)
        val anchor = 5
        val target = 6
        assertEquals(layout.getLineForOffset(anchor),layout.getLineForOffset(target))
        assertEquals(2,layout.lineCount)
        val rise = 70f
        hold(anchor)
        move(center(anchor) - Offset(0f,rise))
        assertEquals(anchor..anchor,preview)
        move(center(target) - Offset(0f,rise))
        assertEquals(target..target,preview)
        assertEquals(center(target),focus)
        System.getenv("CYIME_RENDER_OUT")?.let { dir ->
            val f = File(dir,"sentence-single-focus.png")
            f.parentFile?.mkdirs()
            val view = rule.activity.window.decorView
            val frame = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            rule.runOnIdle { view.draw(android.graphics.Canvas(frame)) }
            val area = text.fetchSemanticsNode().boundsInWindow
            val cropped = android.graphics.Bitmap.createBitmap(frame, area.left.toInt(), area.top.toInt(), area.width.toInt(), area.height.toInt())
            f.outputStream().use { cropped.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        }
        release()
        assertEquals(listOf(target..target),selected);assertEquals(0,menus);assertEquals(0,taps)
        assertNull(preview)
    }
    @Test fun crossCharacterSelectionKeepsItsRangeAfterReturningToTheAnchor() {
        mount()
        hold(1);move(center(4));move(center(1));release()
        assertEquals(listOf(1..4),selected);assertEquals(0,menus)
    }
    @Test fun unsupportedSingleEditKeepsItsMenuOnTheSameCharacter() {
        mount(allowSingle = false)
        hold(2);move(center(2) - Offset(0f,60f));release()
        assertEquals(1,menus);assertTrue(selected.isEmpty())
    }
}
