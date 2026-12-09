package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 用户 2026-11-04：除了忘掉，长按候选还能固定（这个编码下排第一，固定多个按先后排），已固定的能取消。
 * 忘掉和取消照旧；手写候选（pinned = null）卡片和以前一样，只有忘掉。
 * 用户 2026-11-13（卡词频）：排第 2 位以后的词还能固定在当前位置。
 * 用户 2026-11-16：按钮改成图标加短名「固定首位」「固定当前位置(N)」「取消固定」「忘记」，说明最多一行，按钮都在一行里看得见。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class CandidatePinCardTest {
    @get:Rule val rule = createComposeRule()

    private var pins = 0
    private var forgets = 0
    private var cancels = 0
    private var heres = 0

    private fun show(pinned: Boolean?, pinnedPlace: Int = 0, placeHere: Int = 0) {
        rule.setContent {
            MaterialTheme {
                ForgetLearningConfirm("OneDrive", null, Modifier.requiredSize(380.dp, 300.dp),
                    onCancel = { cancels++ }, onConfirm = { forgets++ }, pinned = pinned, onPin = { pins++ },
                    pinnedPlace = pinnedPlace, placeHere = placeHere, onPinHere = { heres++ })
            }
        }
    }

    @Test
    fun notPinnedOffersPin() {
        show(pinned = false)
        rule.onNodeWithText("「OneDrive」").assertIsDisplayed()
        rule.onNodeWithText("固定首位").assertIsDisplayed()
        rule.onNodeWithText("忘记").assertIsDisplayed()
        rule.onNodeWithTag("forget-learning-confirm-extra").performClick()
        assertEquals(1, pins)
        assertEquals(0, forgets)
    }

    @Test
    fun pinnedOffersUnpin() {
        show(pinned = true)
        rule.onNodeWithText("取消固定").performClick()
        assertEquals(1, pins)
    }

    @Test
    fun forgetAndCancelStay() {
        show(pinned = false)
        rule.onNodeWithText("忘记").performClick()
        rule.onNodeWithContentDescription("取消").performClick()
        assertEquals(1, forgets)
        assertEquals(1, cancels)
        assertEquals(0, pins)
    }

    @Test
    fun withoutPinTheCardIsUnchanged() {
        show(pinned = null)
        rule.onNodeWithText("忘掉学习").assertIsDisplayed()
        rule.onNodeWithTag("forget-learning-confirm-extra").assertDoesNotExist()
    }

    @Test
    fun laterWordOffersPinHere() {
        show(pinned = false, placeHere = 3)
        rule.onNodeWithText("固定首位").assertIsDisplayed()
        rule.onNodeWithText("固定当前位置(3)").assertIsDisplayed()
        rule.onNodeWithText("忘记").assertIsDisplayed()
        rule.onNodeWithTag("forget-learning-confirm-extra2").performClick()
        assertEquals(1, heres)
        assertEquals(0, pins)
    }

    @Test
    fun firstWordHasOnlyPin() {
        show(pinned = false, placeHere = 1)
        rule.onNodeWithText("固定首位").assertIsDisplayed()
        rule.onNodeWithTag("forget-learning-confirm-extra2").assertDoesNotExist()
    }

    /** 平板横屏键盘那么矮、手机竖屏那么窄时，三个按钮也都完整显示。 */
    @Test
    fun allButtonsFitOnNarrowCard() {
        rule.setContent {
            MaterialTheme {
                ForgetLearningConfirm("OneDrive", null, Modifier.requiredSize(320.dp, 200.dp),
                    onCancel = {}, onConfirm = {}, pinned = false, onPin = {}, placeHere = 27, onPinHere = {})
            }
        }
        rule.onNodeWithText("固定首位").assertIsDisplayed()
        rule.onNodeWithText("固定当前位置(27)").assertIsDisplayed()
        rule.onNodeWithText("忘记").assertIsDisplayed()
    }

    @Test
    fun pinnedWordSaysWhere() {
        show(pinned = true, pinnedPlace = 2, placeHere = 2)
        rule.onNodeWithText("已固定在第 2 位", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("forget-learning-confirm-extra2").assertDoesNotExist()
        rule.onNodeWithText("取消固定").performClick()
        assertEquals(1, pins)
    }

    /** 他 12-07「九键也能长按换字」：九键长按首选的卡片多一排字，点一个字就去换这个字的同音字；固定和忘记照旧。 */
    @Test
    fun t9CardOffersSameReadingCharacters() {
        val swapped = mutableListOf<Int>()
        rule.setContent {
            MaterialTheme {
                ForgetLearningConfirm("明天", null, Modifier.requiredSize(380.dp, 300.dp),
                    onCancel = { cancels++ }, onConfirm = { forgets++ }, pinned = false, onPin = { pins++ },
                    swapChars = listOf("明", "天"), onSwapChar = { swapped += it })
            }
        }
        rule.onNodeWithText("点一个字换同音字").assertIsDisplayed()
        rule.onNodeWithText("固定首位").assertIsDisplayed()
        rule.onNodeWithTag("forget-learning-confirm-char-part-1").performClick()
        assertEquals(listOf(1), swapped)
        assertEquals(0, pins)
        assertEquals(0, forgets)
    }

    @Test
    fun otherLayoutsHaveNoSameReadingRow() {
        show(pinned = false)
        rule.onNodeWithText("点一个字换同音字").assertDoesNotExist()
    }
}
