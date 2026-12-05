package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 长按空格给了语音、开着「键盘面板滑动光标」：不长按直接横滑空格移光标（用户 11-22）；
 * 长按到点开了语音以后横着挪不移光标；移动光标关闭时不接横滑。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class SpaceSwipeCursorTest {
    @get:Rule val rule = createComposeRule()

    // 每个用例从独立的一次触摸开始。Robolectric 复用进程，上一用例移光标的
    // 200ms 防误触窗口不能吞掉下一用例的第一下空格。
    @org.junit.Before @org.junit.After
    fun resetGuard() = SpaceAfterCursorGuard.resetForTest()

    private var moved = 0
    private var spaces = 0
    private var voiceStarts = 0

    private fun setKey(gesture: CursorGestureMode) {
        rule.setContent {
            CompositionLocalProvider(
                LocalKeyboardInputPreferences provides KeyboardInputPreferences(spaceHold = SpaceHoldAction.VOICE_TOGGLE,
                    cursorGesture = gesture),
                LocalKeyboardInputActions provides KeyboardInputActions(
                    onCursorMove = { moved += it },
                    onVoiceToggle = { voiceStarts++ },
                    onVoiceHoldEnd = {}),
            ) {
                Box(Modifier.size(320.dp, 64.dp)) {
                    SpaceKeyButton(onClick = { spaces++ }, backgroundColor = Color.White, textColor = Color.Black,
                        modifier = Modifier.testTag("space"))
                }
            }
        }
    }

    /** 从左边往右一小步一小步滑过大半个空格（每步 16 ms，远不到长按时长）。 */
    private fun swipeRight() {
        rule.onNodeWithTag("space").performTouchInput {
            down(Offset(10f, centerY))
            repeat(25) { moveBy(Offset(width * 0.03f, 0f)) }
            up()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test fun `quick horizontal swipe on space moves the cursor when keyboard swipe is on`() {
        setKey(CursorGestureMode.KEYBOARD)
        rule.mainClock.autoAdvance = false
        swipeRight()
        assertTrue("没移光标：$moved", moved > 0)
        assertEquals("横滑不该出空格", 0, spaces)
        assertEquals("横滑不该开语音", 0, voiceStarts)
    }

    @Test fun `swipe on space does nothing when keyboard swipe is off`() {
        setKey(CursorGestureMode.NONE)
        rule.mainClock.autoAdvance = false
        swipeRight()
        assertEquals(0, moved)
        assertEquals(0, spaces)
        assertEquals(0, voiceStarts)
    }

    @Test fun singleMoveInsidePhoneSpaceKeyDoesNotWaitForAnotherMotionEvent() {
        setKey(CursorGestureMode.KEYBOARD)
        rule.onNodeWithTag("space").performTouchInput {
            down(center)
            moveBy(Offset(-38.dp.toPx(), 1.dp.toPx()), 50)
            up()
        }
        rule.runOnIdle {
            assertTrue(moved < 0)
            assertEquals(0, spaces)
            assertEquals(0, voiceStarts)
        }
    }

    @Test fun smallDriftStillTapsSpace() {
        setKey(CursorGestureMode.SPACE)
        rule.onNodeWithTag("space").performTouchInput {
            down(center)
            moveBy(Offset(18.dp.toPx(), 0f), 50)
            up()
        }
        rule.runOnIdle {
            assertEquals(0, moved)
            assertEquals(1, spaces)
        }
    }

    @Test fun sharedBottomGapCountsTheFirstMotionEvent() {
        rule.setContent {
            Box(Modifier.size(320.dp, 48.dp).bottomLiftCursor({ moved += it }) { emptyList() })
        }
        rule.onNodeWithTag("bottom-lift-cursor").performTouchInput {
            down(center)
            moveBy(Offset(-36.dp.toPx(), 0f), 50)
            up()
        }
        rule.runOnIdle { assertTrue(moved < 0) }
    }

    @Test fun `after the hold started voice, sliding sideways does not move the cursor`() {
        setKey(CursorGestureMode.KEYBOARD)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("space").performTouchInput { down(Offset(10f, centerY)) }
        rule.mainClock.advanceTimeBy(600L)
        assertEquals(1, voiceStarts)
        rule.onNodeWithTag("space").performTouchInput {
            repeat(10) { moveBy(Offset(width * 0.03f, 0f)) }
            up()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(0, moved)
        assertFalse(spaces > 0)
    }
}
