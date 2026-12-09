package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.service.HardwareCursorAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareCandidateGeometryTest {
    private fun position(
        anchor: HardwareCursorAnchor? = null,
        width: Int = 500,
        height: Int = 400,
        cardWidth: Int = 180,
        cardHeight: Int = 100,
        originX: Int = 0,
        originY: Int = 0,
        margin: Int = 8,
        gap: Int = 8,
        avoidBounds: HardwareCandidateExclusion? = null,
    ) = hardwareCandidatePosition(width, height, cardWidth, cardHeight, anchor, originX, originY, margin, gap, avoidBounds)

    @Test fun followsCursorBelowItsStartInHostCoordinates() {
        val anchor = HardwareCursorAnchor(350f, 270f, 350f, 290f)
        assertEquals(HardwareCandidatePosition(250, 98), position(anchor, originX = 100, originY = 200))
        assertEquals(HardwareCandidatePosition(290, 98), position(anchor.copy(left = 390f, right = 390f), originX = 100, originY = 200))
    }

    @Test fun insufficientSpaceBelowMovesCardAboveCursor() {
        val anchor = HardwareCursorAnchor(100f, 350f, 100f, 365f)
        assertEquals(HardwareCandidatePosition(100, 242), position(anchor))
    }

    @Test fun rightEdgeUsesMeasuredCardWidth() {
        val anchor = HardwareCursorAnchor(490f, 100f, 490f, 120f)
        assertEquals(HardwareCandidatePosition(372, 128), position(anchor, cardWidth = 120))
        assertEquals(HardwareCandidatePosition(192, 128), position(anchor, cardWidth = 300))
    }

    @Test fun missingAndFullyOutsideAnchorsUseStableBottomCenter() {
        val fallback = HardwareCandidatePosition(160, 292)
        val anchors = listOf(
            null,
            HardwareCursorAnchor(-10f, 50f, -1f, 70f),
            HardwareCursorAnchor(501f, 50f, 510f, 70f),
            HardwareCursorAnchor(100f, -20f, 100f, -1f),
            HardwareCursorAnchor(100f, 401f, 100f, 420f),
        )
        anchors.forEach { assertEquals("anchor $it", fallback, position(it)) }
    }

    @Test fun zeroAndPartiallyVisibleAnchorsRemainUsable() {
        assertEquals(HardwareCandidatePosition(8, 8), position(HardwareCursorAnchor(0f, 0f, 0f, 0f)))
        assertEquals(HardwareCandidatePosition(8, 28), position(HardwareCursorAnchor(-3f, 0f, 2f, 20f)))
        assertEquals(HardwareCandidatePosition(8, 292), position(HardwareCursorAnchor(0f, 400f, 0f, 400f)))
    }

    @Test fun portraitLandscapeAndSplitWindowsClampToTheirOwnViewport() {
        for ((width, height) in listOf(400 to 800, 800 to 400, 240 to 380, 380 to 240)) {
            val originX = 600
            val originY = 120
            val anchor = HardwareCursorAnchor((originX + width - 2).toFloat(),
                (originY + height - 30).toFloat(), (originX + width - 2).toFloat(), (originY + height - 10).toFloat())
            assertEquals(HardwareCandidatePosition(width - 180 - 8, height - 30 - 100 - 8),
                position(anchor, width, height, originX = originX, originY = originY))
        }
    }

    @Test fun tinyAndNotYetMeasuredWindowsDoNotProduceInvalidRanges() {
        assertEquals(HardwareCandidatePosition(0, 0), position(width = 5, height = 7, cardWidth = 20, cardHeight = 30))
        assertEquals(HardwareCandidatePosition(0, 0), position(HardwareCursorAnchor(0f, 0f, 0f, 0f), width = 0, height = 0))
        assertEquals(HardwareCandidatePosition(10, 3), position(width = 120, height = 50, cardWidth = 100, cardHeight = 44, margin = 12))
    }

    @Test fun unusableAnchorGeometryFallsBackWithoutMovingToTop() {
        val fallback = position()
        assertEquals(fallback, position(HardwareCursorAnchor(Float.NaN, 50f, 100f, 70f)))
        assertEquals(fallback, position(HardwareCursorAnchor(100f, 50f, Float.POSITIVE_INFINITY, 70f)))
        assertEquals(fallback, position(HardwareCursorAnchor(100f, 80f, 100f, 70f)))
    }

    @Test fun bottomFallbackMovesAboveToolbarWithGap() {
        val toolbar = HardwareCandidateExclusion(140, 340, 360, 392)
        assertEquals(HardwareCandidatePosition(160, 232), position(avoidBounds = toolbar))
        assertEquals(HardwareCandidatePosition(160, 232), position(
            HardwareCursorAnchor(100f, 401f, 100f, 420f), avoidBounds = toolbar))
    }

    @Test fun unaffectedCaretPlacementRemainsExact() {
        val anchor = HardwareCursorAnchor(100f, 100f, 100f, 120f)
        val toolbar = HardwareCandidateExclusion(140, 340, 360, 392)
        assertEquals(position(anchor), position(anchor, avoidBounds = toolbar))
        assertEquals(position(anchor), position(anchor,
            avoidBounds = HardwareCandidateExclusion(10, 10, 10, 30)))
    }

    @Test fun collisionUsesNearestAvailableSideInsteadOfAlwaysBottom() {
        assertEquals(HardwareCandidatePosition(100, 208), position(
            HardwareCursorAnchor(100f, 100f, 100f, 120f),
            avoidBounds = HardwareCandidateExclusion(90, 120, 310, 200)))
        assertEquals(HardwareCandidatePosition(100, 62), position(
            HardwareCursorAnchor(100f, 140f, 100f, 160f),
            avoidBounds = HardwareCandidateExclusion(90, 170, 310, 330)))
        assertEquals(HardwareCandidatePosition(258, 8), position(
            HardwareCursorAnchor(150f, 140f, 150f, 160f), cardHeight = 280,
            avoidBounds = HardwareCandidateExclusion(130, 0, 250, 400)))
        assertEquals(HardwareCandidatePosition(62, 8), position(
            HardwareCursorAnchor(220f, 140f, 220f, 160f), cardHeight = 280,
            avoidBounds = HardwareCandidateExclusion(250, 0, 370, 400)))
    }

    @Test fun exclusionUsesHostCoordinatesIndependentlyOfScreenOrigin() {
        val toolbar = HardwareCandidateExclusion(90, 120, 310, 200)
        assertEquals(HardwareCandidatePosition(100, 208), position(
            HardwareCursorAnchor(700f, 300f, 700f, 320f), originX = 600, originY = 200,
            avoidBounds = toolbar))
    }

    @Test fun impossibleAvoidanceStillKeepsCardInsideSmallViewport() {
        for (width in listOf(180, 240, 400)) {
            for (height in listOf(100, 180, 400)) {
                val result = position(width = width, height = height,
                    avoidBounds = HardwareCandidateExclusion(0, 0, width, height))
                assertTrue(result.x >= 0 && result.x + 180 <= width)
                assertTrue(result.y >= 0 && result.y + 100 <= height)
            }
        }
    }

    @Test
    fun cardCoveringTheTypingLineMovesAboveItWithoutLeavingTheDock() {
        // 聊天输入框紧贴底部候选条：拼音卡原本压在输入行上，挪到这一行上方，横向不动。
        val line = HardwareCandidateExclusion(0, 300, 500, 340)
        val dock = HardwareCandidateExclusion(0, 350, 500, 400)
        val moved = avoidHardwareCaretLine(HardwareCandidatePosition(40, 290), 180, 50, 400, line, dock, 8, 4)
        assertEquals(40, moved.x)
        assertTrue("card ends above the caret line", moved.y + 50 <= 300)
    }

    @Test
    fun cardAwayFromTheTypingLineStaysPut() {
        val preferred = HardwareCandidatePosition(40, 100)
        assertEquals(preferred, avoidHardwareCaretLine(preferred, 180, 50, 400,
            HardwareCandidateExclusion(0, 300, 500, 340), null, 8, 4))
        assertEquals(preferred, avoidHardwareCaretLine(preferred, 180, 50, 400, null, null, 8, 4))
    }

    @Test
    fun caretNearTheTopPushesTheCardBelowTheLine() {
        val moved = avoidHardwareCaretLine(HardwareCandidatePosition(0, 10), 180, 50, 400,
            HardwareCandidateExclusion(0, 10, 500, 40), null, 8, 4)
        assertTrue(moved.y >= 40)
    }

    @Test
    fun sameLineJitterDoesNotFlipCandidateCard() {
        var memory: HardwarePlacementMemory? = null
        for (dy in listOf(0, 2, 0, 2, 0, 2)) {
            val anchor = HardwareCursorAnchor(
                100f,
                290f + dy,
                100f,
                320f + dy,
            )
            val preferred = position(
                anchor = anchor,
                cardHeight = 64,
            )
            memory = steadyHardwarePlacement(
                preferred = preferred,
                previous = memory,
                line = HardwareCandidateExclusion(0, 290 + dy, 500, 320 + dy),
                toolbar = null,
                viewWidth = 500,
                viewHeight = 400,
                cardWidth = 180,
                cardHeight = 64,
                marginPx = 8,
                minGapPx = 2,
            )
            assertEquals(328, memory.position.y)
        }
    }

    @Test
    fun changingCardHeightDoesNotBounceBack() {
        var memory: HardwarePlacementMemory? = null
        val positions = mutableListOf<Int>()
        val anchor = HardwareCursorAnchor(100f, 290f, 100f, 320f)
        for (height in listOf(64, 68, 64, 68)) {
            memory = steadyHardwarePlacement(
                preferred = position(
                    anchor = anchor,
                    cardHeight = height,
                ),
                previous = memory,
                line = HardwareCandidateExclusion(0, 290, 500, 320),
                toolbar = null,
                viewWidth = 500,
                viewHeight = 400,
                cardWidth = 180,
                cardHeight = height,
                marginPx = 8,
                minGapPx = 2,
            )
            positions += memory.position.y
        }
        assertEquals(listOf(328, 214, 214, 214), positions)
    }

    @Test
    fun realLineBreakReleasesPreviousPlacement() {
        val previous = HardwarePlacementMemory(
            HardwareCandidatePosition(100, 328),
            HardwareCandidateExclusion(0, 290, 500, 320),
        )
        val anchor = HardwareCursorAnchor(100f, 330f, 100f, 360f)
        val preferred = position(
            anchor = anchor,
            cardHeight = 64,
        )
        val result = steadyHardwarePlacement(
            preferred = preferred,
            previous = previous,
            line = HardwareCandidateExclusion(0, 330, 500, 360),
            toolbar = null,
            viewWidth = 500,
            viewHeight = 400,
            cardWidth = 180,
            cardHeight = 64,
            marginPx = 8,
            minGapPx = 2,
        )
        assertEquals(preferred, result.position)
        assertEquals(258, result.position.y)
    }

    @Test
    fun widthOverflowToolbarCollisionAndGradualScrollReleasePreviousPlacement() {
        val baseLine = HardwareCandidateExclusion(0, 120, 500, 150)
        val initial = HardwarePlacementMemory(HardwareCandidatePosition(340, 158), baseLine)

        // 1. 候选卡变宽但仍未越过右侧边距（340 + 150 <= 500 - 8）：保持原 X
        val stillFits = steadyHardwarePlacement(
            preferred = HardwareCandidatePosition(342, 158),
            previous = initial,
            line = baseLine,
            toolbar = null,
            viewWidth = 500,
            viewHeight = 400,
            cardWidth = 150,
            cardHeight = 64,
            marginPx = 8,
            minGapPx = 2,
        )
        assertEquals(HardwareCandidatePosition(340, 158), stillFits.position)

        // 2. 候选卡继续变宽越过右侧边距（340 + 220 > 500 - 8）：释放旧位置并向左修正
        val rightClamped = HardwareCandidatePosition(272, 158)
        val overflowed = steadyHardwarePlacement(
            preferred = rightClamped,
            previous = initial,
            line = baseLine,
            toolbar = null,
            viewWidth = 500,
            viewHeight = 400,
            cardWidth = 220,
            cardHeight = 64,
            marginPx = 8,
            minGapPx = 2,
        )
        assertEquals(rightClamped, overflowed.position)

        // 3. 工具条移动到旧位置上：释放旧位置并采用避让后的新位置
        val avoidedToolbar = HardwareCandidatePosition(340, 48)
        val toolbarBlocked = steadyHardwarePlacement(
            preferred = avoidedToolbar,
            previous = initial,
            line = baseLine,
            toolbar = HardwareCandidateExclusion(300, 150, 480, 210),
            viewWidth = 500,
            viewHeight = 400,
            cardWidth = 150,
            cardHeight = 64,
            marginPx = 8,
            minGapPx = 2,
        )
        assertEquals(avoidedToolbar, toolbarBlocked.position)

        // 4. 页面每帧缓慢滚动 4px：因比较基准固定为 old.line 而非相邻帧，累计达半行高（15px）时必定解锁跟随
        var rolling: HardwarePlacementMemory? = initial
        for (step in 1..4) {
            val dy = step * 4
            val scrolledLine = HardwareCandidateExclusion(0, 120 + dy, 500, 150 + dy)
            val pref = HardwareCandidatePosition(340, 158 + dy)
            rolling = steadyHardwarePlacement(
                preferred = pref,
                previous = rolling,
                line = scrolledLine,
                toolbar = null,
                viewWidth = 500,
                viewHeight = 400,
                cardWidth = 150,
                cardHeight = 64,
                marginPx = 8,
                minGapPx = 2,
            )
        }
        assertEquals(HardwareCandidatePosition(340, 158 + 16), rolling!!.position)
    }
}
