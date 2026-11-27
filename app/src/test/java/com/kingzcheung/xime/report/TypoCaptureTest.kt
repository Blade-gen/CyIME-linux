package com.kingzcheung.xime.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypoCaptureTest {
    private var n = 0
    private val capture = TypoCapture(newId = { "id${n++}" }, today = { "2026-11-23" })
    private val method = "kb/zh_hans/pinyin/qwerty"

    private fun commit(text: String, keys: String = "", shown: List<String> = emptyList(), at: Long) =
        TypoCapture.Commit(text, keys, shown, method, "中文 · 全拼 · 26键", at)

    @Test fun retypedAfterWholeDelete() {
        val keys = "wodingdenatanggaotiewandianlesishifenzhong"
        assertTrue(capture.committed(commit("我定的拿糖高铁晚点了四十分钟", keys, listOf("我定的拿糖高铁晚点了四十分钟", "我定的"), at = 0)).isEmpty())
        assertTrue(capture.wholeDeleted("我定的拿糖高铁晚点了四十分钟", at = 1_000).isEmpty())
        assertTrue(capture.committed(commit("我订的", "wodingde", listOf("我定的", "我订的"), at = 3_000)).isEmpty())
        assertTrue(capture.committed(commit("那趟高铁晚点了四十分钟", "natanggaotiewandianlesishifenzhong",
            listOf("那趟高铁晚点了四十分钟"), at = 5_000)).isEmpty())
        val out = capture.ended()
        assertEquals(1, out.size)
        val r = out.single()
        assertEquals(TypoReport.Kind.RETYPED, r.kind)
        assertEquals("我定的拿糖高铁晚点了四十分钟", r.wrong)
        assertEquals("我订的那趟高铁晚点了四十分钟", r.right)
        assertEquals(keys, r.keys)
        // 分两次上屏，第一次是选出来的（首选不是它）。
        assertEquals(TypoReport.RightFrom.PICKED, r.rightFrom)
        assertEquals("", r.rightKeys)
    }

    @Test fun pauseFinishesRetyped() {
        capture.committed(commit("上了一天班浑身都是班委", "shangleyitianbanhunshendoushibanwei", at = 0))
        capture.wholeDeleted("上了一天班浑身都是班委", at = 500)
        capture.committed(commit("上了一天班浑身都是班味", "shangleyitianbanhunshendoushibanwei",
            listOf("上了一天班浑身都是班委"), at = 2_000))
        val out = capture.tick(2_000 + TypoCapture.PAUSE_MS + 1)
        assertEquals("上了一天班浑身都是班味", out.single().right)
        assertEquals("shangleyitianbanhunshendoushibanwei", out.single().rightKeys)
        assertTrue(capture.ended().isEmpty())
    }

    @Test fun punctuationFromCommaPickIsIgnored() {
        capture.committed(commit("小米汽车的交付右眼起了，", at = 0))
        capture.wholeDeleted("小米汽车的交付右眼起了", at = 100)
        capture.committed(commit("小米汽车的交付又延期了，", at = 200))
        val r = capture.ended().single()
        assertEquals("小米汽车的交付右眼起了", r.wrong)
        assertEquals("小米汽车的交付又延期了", r.right)
    }

    @Test fun deleteWithoutRetypeIsNotReported() {
        capture.committed(commit("雷均有开发布会了", at = 0))
        capture.wholeDeleted("雷均有开发布会了", at = 100)
        assertTrue(capture.ended().isEmpty())
    }

    @Test fun unrelatedLongTextIsNotPaired() {
        capture.committed(commit("周末去大批渴求", at = 0))
        capture.wholeDeleted("周末去大批渴求", at = 100)
        capture.committed(commit("算了不说这个了我们还是聊聊下周去哪里玩吧顺便约上他们几个", at = 200))
        assertTrue(capture.ended().isEmpty())
    }

    @Test fun deletingTheCorrectionAgainKeepsWaiting() {
        capture.committed(commit("他一说酒红问了", at = 0))
        capture.wholeDeleted("他一说酒红问了", at = 100)
        capture.committed(commit("他一说就红问了", at = 200))
        capture.wholeDeleted("他一说就红问了", at = 300)
        capture.committed(commit("他一说就红温了", at = 400))
        val r = capture.ended().single()
        assertEquals("他一说酒红问了", r.wrong)
        assertEquals("他一说就红温了", r.right)
    }

    @Test fun deleteOfOtherTextDoesNothing() {
        capture.committed(commit("这瓜包数码", at = 0))
        assertTrue(capture.wholeDeleted("别的", at = 100).isEmpty())
        assertTrue(capture.ended().isEmpty())
    }

    @Test fun pickedNonFirstLongSentence() {
        val out = capture.committed(commit("先拉通一下各部门的进度", "xianlatongyixiagebumendejindu",
            listOf("先啦捅一下各部门的进度", "显卡捅一下各部门的进度"), at = 0))
        val r = out.single()
        assertEquals(TypoReport.Kind.PICKED, r.kind)
        assertEquals("先啦捅一下各部门的进度", r.wrong)
        assertEquals("先拉通一下各部门的进度", r.right)
        assertEquals(r.keys, r.rightKeys)
    }

    @Test fun pickedShortWordIsNotReported() {
        assertTrue(capture.committed(commit("浓人", "nongren", listOf("弄人", "浓人"), at = 0)).isEmpty())
    }

    @Test fun firstCandidateIsNotReported() {
        assertTrue(capture.committed(commit("我们先对其一下颗粒度", "womenxianduiqiyixiakelidu",
            listOf("我们先对其一下颗粒度"), at = 0)).isEmpty())
    }

    @Test fun stuckTakesFirstHanCandidate() {
        val r = capture.stuck("zheguabaoshuma", listOf("这瓜包数码", "遮盖好数码"), method, "中文 · 全拼 · 26键")!!
        assertEquals(TypoReport.Kind.STUCK, r.kind)
        assertEquals("这瓜包数码", r.wrong)
        assertEquals("", r.right)
        assertNull(capture.stuck("abc", listOf("abc"), method, ""))
    }

    @Test fun privacyDropsNumbersAndLinks() {
        assertFalse(TypoPrivacy.allowed("我的手机号是13812345678"))
        assertFalse(TypoPrivacy.allowed("验证码 4821"))
        assertFalse(TypoPrivacy.allowed("一三八一二三四五六七八"))
        assertFalse(TypoPrivacy.allowed("发到abc@qq.com"))
        assertFalse(TypoPrivacy.allowed("看这个https://b23.tv/x"))
        assertTrue(TypoPrivacy.allowed("我订的那趟高铁晚点了四十分钟"))
        assertTrue(TypoPrivacy.allowed("下个APP试试"))
    }

    @Test fun editRightClearsKeysAndSource() {
        val r = capture.stuck("haibietile", listOf("还别提了"), method, "")!!
        val chosen = r.withRight("害别提了", TypoReport.RightFrom.TYPED)
        assertEquals(TypoReport.RightFrom.TYPED, chosen.rightFrom)
        assertEquals(TypoReport.RightFrom.NONE, chosen.withRight("  ", TypoReport.RightFrom.TYPED).rightFrom)
    }
}
