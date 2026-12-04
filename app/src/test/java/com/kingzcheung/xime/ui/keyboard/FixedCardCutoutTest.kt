package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** #556：横屏挖孔压进固定卡片多少，按键就往里让多少；没压到不让。 */
class FixedCardCutoutTest {
    @Test
    fun aFullWidthCardStepsAsideByTheWholeCutoutBand() {
        assertEquals(32f, fixedCardCutoutOverlapDp(cutoutDp = 32f, cardEdgeDp = 0f), 0.001f)
    }

    @Test
    fun aNarrowedCardOnlyStepsAsideByWhatStillOverlaps() {
        assertEquals(12f, fixedCardCutoutOverlapDp(cutoutDp = 32f, cardEdgeDp = 20f), 0.001f)
        assertEquals(0f, fixedCardCutoutOverlapDp(cutoutDp = 32f, cardEdgeDp = 40f), 0.001f)
    }

    @Test
    fun noCutoutOnThisSideChangesNothing() {
        assertEquals(0f, fixedCardCutoutOverlapDp(cutoutDp = 0f, cardEdgeDp = 0f), 0.001f)
    }

    /** 分体：系统把窗口让开左边挖孔 32dp（窗口里量不到挖孔），右边贴屏幕边 → 右边补 32dp，两半离屏幕边一样远。 */
    @Test fun splitMirrorsALetterboxedCutoutOntoTheOtherSide() {
        assertEquals(0f to 32f, symmetricSidePaddingDp(32f, 0f, 0f, 0f))
    }

    /** 窗口画进挖孔、卡片里让开挖孔（#556）：让开的照旧，另一边补同样多。 */
    @Test fun splitMirrorsAnInCardCutoutPadding() {
        assertEquals(30f to 30f, symmetricSidePaddingDp(0f, 30f, 0f, 0f))
        assertEquals(30f to 30f, symmetricSidePaddingDp(0f, 0f, 0f, 30f))
    }

    /** 横屏三键导航在右边：左边补齐；两边本来一样、或差得离谱（自由窗口）时不动。 */
    @Test fun splitPadsOnlyTheNearerSideWithinReason() {
        assertEquals(48f to 0f, symmetricSidePaddingDp(0f, 0f, 48f, 0f))
        assertEquals(10f to 10f, symmetricSidePaddingDp(0f, 10f, 0f, 10f))
        assertEquals(0f to 0f, symmetricSidePaddingDp(300f, 0f, 0f, 0f))
    }
}
