package com.kingzcheung.xime.ui.render

import android.app.Application
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.DistanceBackspace
import com.kingzcheung.xime.ui.keyboard.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 按住删除连删后能下滑撤回（12-07）：连删开始只记一次、松手先结束记录再做松手动作（下滑撤回），
 * 点一下不记；[DistanceBackspace.adoptRemoved] 按输入框实际少的那段放回，改过别处就不放。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class HeldDeleteUndoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private lateinit var field: EditText
    private val events = mutableListOf<String>()
    private var pixelsPerDp = 1f
    private val original = "甲👩‍💻é乙尾"

    private fun open() {
        AppFonts.initialize(rule.activity)
        rule.setContent {
            pixelsPerDp = LocalDensity.current.density
            Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                AndroidView(factory = { ctx -> EditText(ctx).also { field = it; it.setText(original); it.setSelection(original.length - 1)
                    it.showSoftInputOnFocus = false } }, modifier = Modifier.align(Alignment.TopCenter).width(260.dp).height(64.dp))
                CompositionLocalProvider(LocalDeleteHold provides { events += "start"; DeleteHoldSession { events += "finish" } }) {
                    Box(Modifier.size(76.dp, 56.dp)) {
                        SwipeableIconKeyButton(rememberVectorPainter(Icons.AutoMirrored.Filled.Backspace), { events += "tap" },
                            Color.DarkGray, Color.White, Modifier.testTag("delete"), onLongClick = { events += "-" },
                            onSwipeUp = { events += "clear" }, onSwipeDown = { events += "undo" }, distanceDelete = true)
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test fun tapDoesNotStartAHoldRecord() {
        open()
        rule.onNodeWithTag("delete").performTouchInput { down(center); advanceEventTime(60); up() }
        rule.runOnIdle { assertEquals(listOf("tap"), events) }
    }

    @Test fun holdStartsOnceAndFinishesBeforeTheReleaseUndo() {
        open()
        rule.onNodeWithTag("delete").performTouchInput {
            down(center); advanceEventTime(900)
            moveTo(center + Offset(0f, 160f * pixelsPerDp)); advanceEventTime(40)
            up()
        }
        rule.runOnIdle {
            val text = events.joinToString(" ")
            assertEquals(text, 1, events.count { it == "start" })
            assertEquals(text, 1, events.count { it == "finish" })
            assertTrue(text, events.indexOf("start") < events.indexOf("-"))
            assertTrue(text, events.indexOf("finish") < events.indexOf("undo"))
            assertFalse(text, "tap" in events)
        }
    }

    @Test fun plainHoldFinishesOnRelease() {
        open()
        rule.onNodeWithTag("delete").performTouchInput { down(center); advanceEventTime(900); up() }
        rule.runOnIdle {
            assertEquals(events.joinToString(" "), listOf("start", "finish"), events.filter { it != "-" })
        }
    }

    @Test fun adoptedHoldPutsBackWhatTheRepeatsRemoved() {
        open()
        rule.runOnIdle {
            val ic = checkNotNull(field.onCreateInputConnection(EditorInfo()))
            val held = checkNotNull(DistanceBackspace.open(ic))
            // 连删三下（每下删一个字形），和删除键一样走 deleteSurroundingText。
            assertTrue(ic.deleteSurroundingText(1, 0))                      // 乙
            assertTrue(ic.deleteSurroundingText(2, 0))                      // e + ◌́
            assertTrue(ic.deleteSurroundingText("👩‍💻".length, 0))
            assertEquals("甲尾", field.text.toString())
            assertTrue(held.adoptRemoved())
            assertTrue(held.hasRemoved)
            assertTrue(held.move(0))
            assertEquals(original, field.text.toString())
            assertEquals(original.length - 1, field.selectionStart)
        }
    }

    @Test fun adoptRefusesAfterTheFieldChangedElsewhere() {
        open()
        rule.runOnIdle {
            val ic = checkNotNull(field.onCreateInputConnection(EditorInfo()))
            val nothing = checkNotNull(DistanceBackspace.open(ic))
            assertFalse("nothing was removed", nothing.adoptRemoved())
            val held = checkNotNull(DistanceBackspace.open(ic))
            assertTrue(ic.deleteSurroundingText(1, 0))
            field.text.replace(0, 1, "另")
            assertFalse(held.adoptRemoved())
            val after = checkNotNull(DistanceBackspace.open(ic))
            assertTrue(ic.deleteSurroundingText(1, 0))
            field.text.append("新")
            assertFalse("text after the caret changed", after.adoptRemoved())
        }
    }
}
