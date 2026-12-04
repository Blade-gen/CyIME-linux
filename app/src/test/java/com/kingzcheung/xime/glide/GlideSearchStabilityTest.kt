package com.kingzcheung.xime.glide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlideSearchStabilityTest {
    // QWERTY 底排 n 和 m 的中线正对顶排 i。用户键位不变，只改变注册顺序。
    private val points = mapOf('n' to (7f to 2.5f), 'm' to (8f to 2.5f), 'i' to (7.5f to .5f))
    private val xs = floatArrayOf(7.5f, 7.5f)
    private val ys = floatArrayOf(2.5f, .5f)
    private val syllables = listOf("ni", "mi")
    private val words = listOf("in")

    private fun keyboard(order: String) = GlideKeyboard(1f, order.associateWith { points.getValue(it) })

    @Test fun endpointIndexPreservesScoresAndOrderAcrossBitSetBoundaries() {
        val layout = keyboard("nmi")
        val entries = List(140) { listOf("ni", "mi", "in", "im")[it % 4] }
        val scan = GlideDecoder(layout, entries)
        val indexed = GlideDecoder(layout, entries, syllables = emptyList())
        for (start in listOf(6f, 7f, 7.5f, 8f, 9f)) {
            val x = floatArrayOf(start, 7.5f)
            for (limit in listOf(1, 6, 140)) {
                val expected = scan.decode(x, ys, limit)
                assertTrue(expected.isNotEmpty())
                assertEquals(expected, indexed.decode(x, ys, limit))
            }
        }
    }

    @Test fun continuousChineseCodesCanExceedTheWordTemplateLimit() {
        // 两键往返，排除词频、歧义和 Rime 选词的影响，只验证已解出的长编码不会被截掉。
        val layout = GlideKeyboard(1f, mapOf('n' to (0f to 0f), 'i' to (2f to 0f)))
        val decoder = GlideDecoder(layout, emptyList(), syllables = listOf("ni"))
        for (count in listOf(21, 36, 37)) {
            val x = FloatArray(count * 2) { if (it % 2 == 0) 0f else 2f }
            val y = FloatArray(x.size)
            val code = "ni".repeat(count)
            assertEquals(code, SyllableGlide(layout, listOf("ni")).decode(x, y).first())
            val result = decoder.decode(x, y)
            if (count <= 36) assertEquals(code, result.first().word) else assertTrue(result.isEmpty())
            assertTrue(GlideDecoder(layout, listOf(code)).decode(x, y).isEmpty())
        }
    }

    @Test fun equalCostPathsDoNotDependOnKeyRegistrationOrder() {
        val layouts = listOf("nmi", "mni", "inm", "imn").map(::keyboard)
        assertEquals(1, layouts.map { it.revision }.distinct().size)
        val results = layouts.map { layout ->
            val glide = SyllableGlide(layout, syllables, words)
            assertEquals(setOf("ni", "mi"), glide.decode(xs, ys).toSet())
            GlideDecoder(layout, words, syllables = syllables).decode(xs, ys)
        }
        assertTrue(results.first().size >= 2)
        results.forEach { assertEquals(results.first(), it) }
    }

    @Test fun repeatedVisitsToTheSameKeyDoNotReuseGeometryFromAnEarlierTurn() {
        val layout = keyboard("mni")
        val glide = SyllableGlide(layout, syllables, words)
        // 同一处可以对应多个词典前缀，同一个 i 在下一段又有不同去向。
        for (target in listOf("nimini", "minimi")) {
            val path = target.map { points.getValue(it) }
            val tx = FloatArray(path.size) { path[it].first }
            val ty = FloatArray(path.size) { path[it].second }
            assertEquals(target, glide.decode(tx, ty).firstOrNull())
        }
    }

    @Test fun noRequestedCandidatesDoesNotEnterTheSearchOrReadAnEmptyHeap() {
        val layout = keyboard("nmi")
        val glide = SyllableGlide(layout, syllables, words)
        val decoder = GlideDecoder(layout, listOf("ni", "mi"), syllables = syllables)
        for (limit in listOf(0, -1)) {
            assertTrue(glide.decode(xs, ys, limit).isEmpty())
            assertTrue(decoder.decode(xs, ys, limit).isEmpty())
        }
    }
}
