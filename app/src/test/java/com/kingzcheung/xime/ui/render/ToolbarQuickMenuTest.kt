package com.kingzcheung.xime.ui.render

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.down
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.keyboard.PressMenuOptions
import com.kingzcheung.xime.keyboard.ToolbarPressMenu
import com.kingzcheung.xime.ui.keyboard.TOOLBAR_MENU_HAND_OFF_MARGIN_MS
import com.kingzcheung.xime.ui.keyboard.TOOLBAR_REORDER_HOLD_MS
import com.kingzcheung.xime.ui.keyboard.ToolbarPressMenuGate
import com.kingzcheung.xime.ui.keyboard.ToolbarPressMenuState
import com.kingzcheung.xime.ui.keyboard.ToolbarQuickMenus
import com.kingzcheung.xime.ui.keyboard.toolbarPressMenu
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 工具栏按钮长按快捷选项（12-07）：最后一格是「设置」、没有选项也没有设置时照旧只能点；
 * 手指不动按满时列表在拖动排序之前收起交还，点按照旧是点按。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class ToolbarQuickMenuTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val state = ToolbarPressMenuState()
    private val events = mutableListOf<String>()

    @After fun closeGate() { ToolbarPressMenuGate.open = false }

    @Test fun settingsComesLastAndEachOptionRunsItsOwnPick() = runBlocking {
        val menu = ToolbarQuickMenus.menu("输入方式", { events += "settings" }) {
            listOf(ToolbarQuickMenus.Entry("qwerty", "26 键") { events += "qwerty" },
                ToolbarQuickMenus.Entry("t9", "九键") { events += "t9" }) to "qwerty"
        }!!
        val options = menu.load()!!
        assertEquals(listOf("qwerty", "t9", ToolbarQuickMenus.SETTINGS), options.options)
        assertEquals("qwerty", options.selected)
        assertEquals(ToolbarQuickMenus.SETTINGS_LABEL, options.labels[ToolbarQuickMenus.SETTINGS])
        assertEquals("九键", options.labels["t9"])
        menu.onChoose(options.key, "t9")
        menu.onChoose(options.key, ToolbarQuickMenus.SETTINGS)
        assertEquals(listOf("t9", "settings"), events)
    }

    @Test fun buttonWithNothingToOfferStaysTapOnly() {
        assertNull(ToolbarQuickMenus.menu("撤销", null))
    }

    @Test fun settingsOnlyButtonStillGetsAList() = runBlocking {
        val options = ToolbarQuickMenus.menu("语音", { events += "settings" })!!.load()!!
        assertEquals(listOf(ToolbarQuickMenus.SETTINGS), options.options)
        assertNull(options.selected)
    }

    @Test fun emptyEntriesWithoutSettingsShowNoList() = runBlocking {
        assertNull(ToolbarQuickMenus.menu("表情", null) { emptyList<ToolbarQuickMenus.Entry>() to null }!!.load())
    }

    private fun open(handOff: Long?) {
        rule.setContent {
            val scope = rememberCoroutineScope()
            val source = remember { MutableInteractionSource() }
            Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                Box(Modifier.size(48.dp).testTag("button").toolbarPressMenu(
                    { ToolbarPressMenu(load = { PressMenuOptions("k", "t", listOf("a", "b"), null) },
                        onChoose = { _, option -> events += "choose:$option" }) },
                    state, source, scope, onLongPress = { events += "long" }, onClick = { events += "click" },
                    handOffAfterMillis = handOff))
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    @Test fun stillHoldClosesTheListBeforeReorderStarts() {
        open(TOOLBAR_REORDER_HOLD_MS - TOOLBAR_MENU_HAND_OFF_MARGIN_MS)
        rule.onNodeWithTag("button").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(800L)
        assertTrue("list opens at the long-press time", state.open)
        assertTrue(ToolbarPressMenuGate.open)
        // 排序在 TOOLBAR_REORDER_HOLD_MS 开始：那时列表和门都要已经关上。
        rule.mainClock.advanceTimeBy(TOOLBAR_REORDER_HOLD_MS - 800L - 20L)
        assertFalse("list hands the hold back before reorder", state.open)
        assertFalse(ToolbarPressMenuGate.open)
        rule.onNodeWithTag("button").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100L)
        assertEquals(listOf("long"), events)
    }

    @Test fun withoutHandOffTheListStaysUntilRelease() {
        open(null)
        rule.onNodeWithTag("button").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(TOOLBAR_REORDER_HOLD_MS + 500L)
        assertTrue(state.open)
        rule.onNodeWithTag("button").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100L)
        assertFalse(state.open)
        assertEquals(listOf("long"), events)
    }

    @Test fun tapIsStillATap() {
        open(TOOLBAR_REORDER_HOLD_MS - TOOLBAR_MENU_HAND_OFF_MARGIN_MS)
        rule.onNodeWithTag("button").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(80L)
        rule.onNodeWithTag("button").performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100L)
        assertEquals(listOf("click"), events)
        assertFalse(state.open)
    }
}
