package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.RimeEngine
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.service.*
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

// Robolectric API 34 cannot allocate the Surface destroyed by the framework magnifier.
// Exercise the real gesture and editor, stubbing only the system overlay.
@org.robolectric.annotation.Implements(android.widget.Magnifier::class)
class SentenceTestMagnifier {
    @org.robolectric.annotation.Implementation fun show(x: Float, y: Float) {}
    @org.robolectric.annotation.Implementation fun show(x: Float, y: Float, mx: Float, my: Float) {}
    @org.robolectric.annotation.Implementation fun dismiss() {}
    @org.robolectric.annotation.Implementation fun update() {}
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], shadows = [SentenceTestMagnifier::class], application = Application::class, qualifiers = "sw800dp-w1024dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class T9SentenceReplacementTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun capture(name: String) {
        val folder = System.getenv("CYIME_RENDER_OUT") ?: return
        val rect = rule.onNodeWithTag("keyboard").fetchSemanticsNode().boundsInWindow
        rule.runOnIdle {
            val root = rule.activity.window.decorView
            val frame = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(frame))
            File(folder, "t9-$name.png").outputStream().use {
                Bitmap.createBitmap(frame,rect.left.toInt(),rect.top.toInt(),rect.width.toInt(),rect.height.toInt())
                    .compress(Bitmap.CompressFormat.PNG,100,it)
            }
        }
    }

    @Test fun liftOneCharacterPreviewCancelThenConfirm() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        val schema = "t9_pinyin"
        // Replay the native first-candidate snapshot. The editor must preserve the other six characters.
        val original = "中华人民共和国"
        val digits = "94664482736646466443486"
        val snapshot = RimeEngine.SentenceEditSnapshot(digits, original, listOf(0,5,8,11,14,18,20,23), 8L)
        val cs = mutableStateOf(CandidateState(inputText = digits, preeditText = "zhong'hua'ren'min'gong'he'guo",
            isComposing = true, candidates = listOf(original, "中华", "中国"), engineRevision = 8L))
        val commits = mutableListOf<String>()
        val vm = spy(KeyboardViewModel(app))
        lateinit var callbacks: KeyboardCallbacks
        callbacks = KeyboardCallbacks(
            onKeyPress = { key, _ ->
                assertEquals("unexpected raw key $key", true, callbacks.onPreeditKeyInput?.invoke(key))
            },
            onCandidateSelect = { fail("unexpected unedited candidate") },
            candidateMenu = CandidateMenuCallbacks(onReselectSentenceRange = { _,_,_ -> fail("single character routed to prefix reselection") }),
            preeditEdit = PreeditEditCallbacks(
                onOpenSentenceEdit = { start,end,revision,reply ->
                    assertEquals(8L,revision)
                    reply(SentenceEditSession(1L,schema,snapshot,start,end,t9SameReading = true))
                },
                onSentenceCandidates = { owner,code,_,_,reply ->
                    assertEquals("人",owner.originalWord)
                    assertEquals("736",code)
                    val words = "人认任忍仁刃韧壬妊仞稔饪纫荏衽轫纴讱葚".map { RimeEngine.SentenceEditCandidate(it.toString(),code) }
                    reply(RimeEngine.SentenceEditCandidates(words,emptyList()))
                },
                onApplySentenceEdit = { owner,segments,commit,reply ->
                    assertTrue(commit)
                    assertEquals("736",segments.single().code)
                    commits += owner.sentence(segments.single().text)
                    reply(true)
                }
            )
        )
        val t9 = mock<T9InputController> {
            on { leftPanelState } doReturn T9InputController.LeftPanelState.IDLE
            on { firstOptions } doReturn emptyList()
        }
        doReturn(t9).whenever(vm).bindT9Controller(callbacks)
        vm.dispatch(KeyboardDispatchAction.InputSessionStarted(false, schema))
        rule.setContent {
            KeyboardView(vm, KeyboardUiState(currentSchemaId = schema, keyboardHeightDp = 300),
                callbacks, Modifier.size(740.dp, 300.dp).testTag("keyboard"),
                candidateState = cs, inputSessionManagedByHost = true)
        }
        fun change() {
            val first = rule.onNodeWithText(original, true, useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            first.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val point = layouts.single().getBoundingBox(2).center
            first.performTouchInput { down(point) }
            rule.mainClock.advanceTimeBy(650)
            first.performTouchInput { moveTo(point - Offset(0f,55f)); up() }
            rule.waitForIdle()
            rule.onNodeWithTag("candidate-left-rail", true).assertDoesNotExist()
            capture("choices")
            rule.onAllNodesWithText("仁", useUnmergedTree = true).onFirst().performTouchInput { click(center) }
            rule.waitForIdle()
            capture("preview")
            rule.onNodeWithText("中华仁民共和国", useUnmergedTree = true).assertIsDisplayed()
            assertTrue(commits.isEmpty())
        }
        capture("start")
        change()
        rule.onNodeWithTag("expanded-delete-key", true).performTouchInput { click(center) }
        rule.waitForIdle()
        assertEquals(digits,cs.value.inputText)
        change()
        rule.onNodeWithText("中华仁民共和国",useUnmergedTree = true).performTouchInput { click(center) }
        rule.waitForIdle()
        assertEquals(listOf("中华仁民共和国"),commits)
        commits.clear()
        change()
        rule.onNodeWithTag("expanded-enter-key", true).performTouchInput { click(center) }
        rule.waitForIdle()
        assertEquals(listOf("中华仁民共和国"),commits)
    }
}
