package com.kingzcheung.xime.ui.keyboard

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

/** 量候选宽度要和画出来的一样：纠错候选量纠错那段，「打过的词」图标和画的同样大。 */
class CandidateItemWidthTest {
    @Test fun secondaryTextIsTheCommentWithoutCorrection() {
        assertEquals("yong", candidateSecondaryText("yong", "").text)
        assertEquals("", candidateSecondaryText("", "").text)
    }

    @Test fun secondaryTextIsTheCorrectionWhenThereIsOne() {
        // 注释不显示（如窄屏）时纠错照样画出来，宽度也要算上。
        assertEquals("yong hao", candidateSecondaryText("", "yogn=yong hao").text)
        assertEquals("yong", candidateSecondaryText("zong", "yogn=yong").text)
    }

    @Test fun learnedMarkScalesWithCandidateFont() {
        // 点的直径字高 0.18（11-23 定的，20sp 时 3.6）；笔 0.3，比原来缩小后的笔（0.225）大一点（用户 11-27）。
        assertEquals(3.6f, learnedMarkSize(20.sp).value, 0.001f)
        assertEquals(6f, learnedMarkSize(20.sp, pen = true).value, 0.001f)
    }

    @Test fun learnedMarkSitsAfterTheTextAndWidensOnlyWhatThePaddingLacks() {
        // 用户 11-27：标记不压字。字后面空字高 0.1（20sp 时 2）再画标记，候选右边 4dp 留白不够的才加宽。
        with(Density(1f)) {
            assertEquals(2f, learnedMarkGap(20.sp), 0.001f)
            assertEquals(1.5f, learnedMarkGap(10.sp), 0.001f)
            assertEquals(2, learnedMarkReservedPx(20.sp, false, 4.dp, followed = false)) // 2 + 3.6 − 4 = 1.6
            assertEquals(4, learnedMarkReservedPx(20.sp, true, 4.dp, followed = false)) // 2 + 6 − 4
            // 「候选词间距加宽」留白够了就一点不加
            assertEquals(0, learnedMarkReservedPx(20.sp, true, 12.dp, followed = false))
            // 后面跟拼音时整个让出来，拼音不压标记
            assertEquals(6, learnedMarkReservedPx(20.sp, false, 4.dp, followed = true))
            assertEquals(8, learnedMarkReservedPx(20.sp, true, 4.dp, followed = true))
        }
    }
}
