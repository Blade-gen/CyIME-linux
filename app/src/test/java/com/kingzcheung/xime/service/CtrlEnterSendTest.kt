package com.kingzcheung.xime.service

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.kingzcheung.xime.service.CtrlEnterSend.Outcome
import com.kingzcheung.xime.service.CtrlEnterSend.Snapshot
import org.junit.Assert.assertEquals
import org.junit.Test

/** 用户 11-05：Claude 里 Ctrl+回车发不出去。发送动作没反应才补回车键，补出来的只是换行就删掉。 */
class CtrlEnterSendTest {
    private val typed = Snapshot("你好", "")

    @Test fun newlineConvertedToSpaceIsNotAnIgnoredSendOrADeletableNewline() {
        assertEquals(Outcome.SPACE_ADDED, CtrlEnterSend.outcome(typed, Snapshot("你好 ", "")))
        assertEquals(Outcome.SPACE_ADDED, CtrlEnterSend.outcome(Snapshot("前", "后"), Snapshot("前 ", "后")))
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(typed, Snapshot("你好  ", "")))
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(typed, Snapshot("你好", " ")))
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(typed, Snapshot("你好 ", "别的内容")))
        val long = "字".repeat(4096)
        assertEquals(Outcome.SPACE_ADDED, CtrlEnterSend.outcome(Snapshot(long, ""), Snapshot(long.drop(1) + " ", "")))
    }

    @Test fun chatShortcutOnlyAppliesToTextFieldsWithNoCompetingAction() {
        val text = InputType.TYPE_CLASS_TEXT
        val multi = text or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        val send = EditorInfo.IME_ACTION_SEND
        assertEquals(false, CtrlEnterSend.messageField(EditorInfo.IME_ACTION_NONE, multi))
        assertEquals(true, CtrlEnterSend.messageField(send or EditorInfo.IME_FLAG_NO_ENTER_ACTION, multi))
        assertEquals(true, CtrlEnterSend.messageField(EditorInfo.IME_ACTION_NONE,
            multi or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE))
        assertEquals(true, CtrlEnterSend.canTeachSend(send, text))
        assertEquals(true, CtrlEnterSend.canTeachSend(send or EditorInfo.IME_FLAG_NO_ENTER_ACTION, multi))
        assertEquals(true, CtrlEnterSend.canTeachSend(EditorInfo.IME_ACTION_NONE, multi))
        assertEquals(false, CtrlEnterSend.canTeachSend(EditorInfo.IME_ACTION_NONE, text))
        for (action in listOf(EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_DONE,
                EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS)) {
            assertEquals(false, CtrlEnterSend.canTeachSend(action or EditorInfo.IME_FLAG_NO_ENTER_ACTION, multi))
        }
        for (type in listOf(InputType.TYPE_NULL, InputType.TYPE_CLASS_NUMBER, multi or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                multi or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, multi or InputType.TYPE_TEXT_VARIATION_URI)) {
            assertEquals(false, CtrlEnterSend.canTeachSend(send, type))
        }
    }

    @Test fun clearedBoxCountsAsSent() {
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(typed, Snapshot("", "")))
    }

    @Test fun untouchedBoxMeansTheAppIgnoredIt() {
        assertEquals(Outcome.UNCHANGED, CtrlEnterSend.outcome(typed, Snapshot("你好", "")))
    }

    @Test fun onlyANewlineAtTheCursorIsTakenBack() {
        assertEquals(Outcome.NEWLINE_ADDED, CtrlEnterSend.outcome(typed, Snapshot("你好\n", "")))
        assertEquals(Outcome.NEWLINE_ADDED, CtrlEnterSend.outcome(Snapshot("前", "后"), Snapshot("前\n", "后")))
        // 用户接着打了字、或换行不在光标处：不删。
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(typed, Snapshot("你好\n啊", "")))
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(Snapshot("前", "后"), Snapshot("前", "\n后")))
    }

    @Test fun fullReadWindowStillSeesTheNewline() {
        val long = "字".repeat(4096)
        assertEquals(Outcome.NEWLINE_ADDED, CtrlEnterSend.outcome(Snapshot(long, ""), Snapshot(long.drop(1) + "\n", "")))
    }

    @Test fun lostConnectionCountsAsSent() {
        assertEquals(Outcome.CHANGED, CtrlEnterSend.outcome(typed, null))
    }
}
