package com.kingzcheung.xime.glide

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * 按前三键分块，预览和抬手可复用最近解压的一块。块内按末键、长度、全码排序，
 * 直接在连续文本上二分，不建几十万个字符串和模板。生成器见 tools/glide_lab/build_glide_phrases.py。
 */
class GlidePhrases private constructor(private val blocks: Array<ByteArray?>) {
    @Volatile private var recent: Pair<Int, String>? = null

    private fun block(code: String): String? {
        var index = 0
        for (i in 0..2) {
            if (code[i] !in 'a'..'z') return null
            index = index * 26 + (code[i] - 'a')
        }
        recent?.let { if (it.first == index) return it.second }
        val bytes = blocks[index] ?: return null
        val text = try {
            GZIPInputStream(bytes.inputStream()).bufferedReader(Charsets.US_ASCII).use { it.readText() }
        } catch (_: IOException) {
            return null
        }
        if (!text.endsWith('\n')) return null
        recent = index to text
        return text
    }

    private fun key(text: String, start: Int, end: Int) = (text[end - 1] - 'a') * 64 + (end - start)

    private fun lowerBound(data: String, target: Int): Int {
        var lo = 0
        var hi = data.length
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            val start = data.lastIndexOf('\n', mid - 1) + 1
            val end = data.indexOf('\n', mid)
            if (key(data, start, end) < target) lo = end + 1 else hi = start
        }
        return lo
    }

    /** 保留首尾，只容许中间一小段不同。原码已是短语时不改，也不把末尾完整的键串吞掉。 */
    internal fun matches(code: String): List<String> {
        if (code.length !in LENGTHS) return emptyList()
        val data = block(code) ?: return emptyList()
        val target = key(code, 0, code.length)
        var start = lowerBound(data, target - MAX_LENGTH_DELTA)
        val found = ArrayList<Pair<Int, String>>()
        while (start < data.length) {
            val end = data.indexOf('\n', start)
            if (key(data, start, end) > target + MAX_LENGTH_DELTA) break
            val n = end - start
            val shorter = minOf(n, code.length)
            var left = 3
            while (left < shorter && data[start + left] == code[left]) left++
            if (left == n && n == code.length) return emptyList()
            if (left < shorter) {
                var right = 0
                while (right < shorter - left && data[end - 1 - right] == code[code.lastIndex - right]) right++
                val shared = left + right
                val width = maxOf(n, code.length) - shared
                // 不凭词频插进一整段新按键，如把「打工人」补成「打工的人」。
                val insertion = shared == shorter && n > code.length + 1
                if (!insertion && width <= MAX_CHANGE && shared >= MIN_SHARED) {
                    found += width to data.substring(start, end)
                }
            }
            start = end + 1
        }
        return found.sortedBy { it.first }.take(MAX_TEMPLATES).map { it.second }
    }

    internal companion object {
        val LENGTHS = 8..36
        private const val BLOCKS = 26 * 26 * 26
        val EMPTY = GlidePhrases(arrayOfNulls(BLOCKS))
        private const val MAX_LENGTH_DELTA = 2
        private const val MAX_CHANGE = 4
        private const val MIN_SHARED = 7
        private const val MAX_TEMPLATES = 12

        fun read(input: InputStream): GlidePhrases {
            val blocks = arrayOfNulls<ByteArray>(BLOCKS)
            val stream = DataInputStream(input.buffered())
            if (stream.readInt() != 0x47504831) return EMPTY // GPH1
            while (true) {
                val high = stream.read()
                if (high < 0) break
                val index = high * 256 + stream.readUnsignedByte()
                val size = stream.readInt()
                if (index !in blocks.indices || size !in 1..1_048_576) return EMPTY
                blocks[index] = ByteArray(size).also { stream.readFully(it) }
            }
            return GlidePhrases(blocks)
        }
    }
}
