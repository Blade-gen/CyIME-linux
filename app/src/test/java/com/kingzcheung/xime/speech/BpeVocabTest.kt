package com.kingzcheung.xime.speech

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class BpeVocabTest {
    private fun varint(out: ByteArrayOutputStream, v: Int) { var x = v; while (x >= 0x80) { out.write(x and 0x7f or 0x80); x = x ushr 7 }; out.write(x) }
    private fun field(out: ByteArrayOutputStream, tag: Int, bytes: ByteArray) { varint(out, tag); varint(out, bytes.size); out.write(bytes) }
    private fun piece(text: String, score: Float, type: Int): ByteArray = ByteArrayOutputStream().also { o ->
        field(o, 1 shl 3 or 2, text.toByteArray())
        varint(o, 2 shl 3 or 5); val b = score.toRawBits(); for (i in 0 until 4) o.write(b ushr (8 * i) and 0xff)
        varint(o, 3 shl 3 or 0); varint(o, type)
    }.toByteArray()

    @Test fun readsPiecesAndScores_skipsOtherFields() {
        val model = ByteArrayOutputStream().also { o ->
            field(o, 1 shl 3 or 2, piece("<unk>", 0f, 2))
            field(o, 1 shl 3 or 2, piece("▁烟", -5.5f, 1))
            field(o, 2 shl 3 or 2, byteArrayOf(8, 1, 16, 2))   // trainer_spec
            field(o, 1 shl 3 or 2, piece("绯", -1234.25f, 1))
        }.toByteArray()
        assertEquals(listOf("<unk>" to 0f, "▁烟" to -5.5f, "绯" to -1234.25f), BpeVocab.parse(model))
    }
}
