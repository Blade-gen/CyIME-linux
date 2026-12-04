package com.kingzcheung.xime.glide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GlidePhrasesTest {
    private val phrases = File("src/main/assets/glide_phrases.bin").inputStream().use { GlidePhrases.read(it) }

    @Test fun ambiguousTurnCanRecoverAPhraseMissingFromAllOriginalCandidates() {
        // 按截图错码合成并简化的轨迹，非用户触点。H 后在 U/I/O 附近折返。
        val height = 600f / 2.2f / 3
        val centers = buildMap {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").forEachIndexed { row, letters ->
                val inset = listOf(.5f, 1f, 2f)[row]
                letters.forEachIndexed { i, c -> put(c, (i + inset) * 60f to (row + .5f) * height) }
            }
        }
        val keyboard = GlideKeyboard(60f, centers)
        val entries = File("src/main/assets/glide_pinyin.txt").readLines().map { it.split(' ') }
        val words = pinyinCodes(entries, null)
        val syllables = glideSyllables(entries, null)
        val xs = floatArrayOf(491f, 88f, 752f, 301f, 773f, 234f, 191f, 600f, 651f, 777f, 363f, 656f, 765f)
        val ys = floatArrayOf(541f, 481f, 841f, 884f, 132f, 262f, 917f, 527f, 156f, 314f, 988f, 491f, 151f)
        for (i in xs.indices) { xs[i] = xs[i] * 600 / 1000; ys[i] = ys[i] * 3 * height / 1000 }
        val original = GlideDecoder(keyboard, words, syllables = syllables).decode(xs, ys)
        assertEquals("ganxiezhuochi", original.first().word)
        assertFalse(original.any { it.word == "ganxiezhichi" })

        val decoder = GlideDecoder(keyboard, words, syllables = syllables, phrases = { phrases })
        val now = decoder.decode(xs, ys)
        assertEquals("ganxiezhichi", now.first().word)
        assertEquals(now.first(), decoder.decode(xs, ys, limit = 1).single())
        assertEquals(original.first(), now[1])
        assertEquals(chineseGlideAlternatives(original), chineseGlideAlternatives(now))
    }

    @Test fun phraseLookupProtectsExistingPhrasesAndDoesNotAddOrDropWholeSyllables() {
        assertTrue("ganxiezhichi" in phrases.matches("ganxiezhuochi"))
        assertTrue("zuoyexiewanle" in phrases.matches("zuoyexiwanle"))
        assertTrue("kuaididaolema" in phrases.matches("kuaidizailema"))
        assertTrue(phrases.matches("ganxiezhichi").isEmpty())
        assertFalse("ganxiezhichi" in phrases.matches("ganxiezhichini"))
        assertFalse("dagongderen" in phrases.matches("dagongren"))
        assertTrue(phrases.matches("zhichi").isEmpty())
        assertTrue(GlidePhrases.EMPTY.matches("ganxiezhuochi").isEmpty())
    }
}
