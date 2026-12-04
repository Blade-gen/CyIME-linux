package com.kingzcheung.xime.glide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class GlideCalibrationTest {
    private val layout = GlideKeyboard(1f, mapOf('d' to (0f to 0f), 'h' to (1f to 0f), 'j' to (2f to 0f)))
    private val words = listOf(GlideCandidate("dh", .2f), GlideCandidate("dj", .28f))
    private val store = mutableMapOf<String, String>()
    private fun trace(x: Float = 1.48f, profile: String = "flypy") =
        GlideEndpoints(profile, layout, 0f, 0f, x, 0f, "dh")
    private fun teach(code: String = "dj") = trace().learn(code, store::get) { k, v -> store[k] = v }

    @Test fun onlyRecurrentCorrectionsOfAmbiguousEndpointsTransfer() {
        teach()
        assertSame(words, trace().rank(words, store::get))
        teach()
        assertEquals(listOf("dj", "dh"), trace().rank(words, store::get).map { it.word })
        assertSame(words, trace(1.05f).rank(words, store::get))
        assertSame(words, trace(profile = "full").rank(words, store::get))
        assertSame(words, trace(profile = "zrm").rank(words, store::get))
        val clear = listOf(words[0], GlideCandidate("dj", .5f))
        assertSame(clear, trace().rank(clear, store::get))
    }

    @Test fun differentMiddleLetterMistakesCanShareAConfirmedTarget() {
        val keys = GlideKeyboard(1f, mapOf('s' to (0f to 0f), 'u' to (2f to 0f)))
        fun stroke(code: String) = GlideEndpoints("full", keys, 0f, 0f, 2f, 0f, code)
        val options = listOf(GlideCandidate("shitu", .2f), GlideCandidate("shuru", .28f))
        for (mistake in listOf("shufu", "shidu")) {
            assertSame(options, stroke("shitu").rank(options, store::get))
            stroke(mistake).learn("shuru", store::get) { k, v -> store[k] = v }
        }
        assertEquals("shuru", stroke("shitu").rank(options, store::get).first().word)
    }

    @Test fun unchangedOrUnalignedCodesDoNotTrain() {
        teach("dh")
        teach("dhj")
        trace(0f).learn("dj", store::get) { k, v -> store[k] = v }
        assertEquals(0, store.size)
    }
}
