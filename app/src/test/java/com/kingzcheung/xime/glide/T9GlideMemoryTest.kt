package com.kingzcheung.xime.glide

import com.kingzcheung.xime.keyboard.LetterKeyRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * #214：九键上 高兴 4269464 和 高中 42694664、行 9464 和 中 94664 划出来是同一条线，首选只能按词频猜，猜错的一直错。
 * 点过一次备选就记住，下次划同一条线给点过的词加一份习惯权重（GlideRanking.HABIT），没有前文时它排第一。
 */
class T9GlideMemoryTest {
    private val w = 120f
    private val h = 90f
    private val keys: Map<Char, LetterKeyRect> = buildMap {
        for (digit in 2..9) {
            val index = digit - 1
            put('0' + digit, LetterKeyRect(index % 3 * (w + 6f), index / 3 * (h + 6f), w, h))
        }
    }
    private val entries = File("src/main/assets/glide_pinyin.txt").readLines().filter { it.isNotBlank() }.map { it.trim().split(' ') }
    private val words = File("src/main/assets/glide_pinyin_words.txt").readLines()
    private val codeEntries = T9Glide.codeEntries(entries)
    private val index = codeEntries.toMap()
    private val wordOf: (String) -> String? = { code -> index[code]?.let { words.getOrNull(it) } }
    /** 和上线一样：一个数字串上各拼音最常用的词，最多 4 个。 */
    private val wordsOnCode: Map<String, List<String>> = HashMap<String, MutableList<String>>().apply {
        this@T9GlideMemoryTest.entries.forEachIndexed { i, syllables ->
            val code = T9Glide.digits(syllables.joinToString("")) ?: return@forEachIndexed
            getOrPut(code) { ArrayList() }.let { if (it.size < 4) it += words[i] }
        }
    }
    private val lines = T9Glide.lines(codeEntries.map { it.first })
    private val decoder = GlideDecoder(T9Glide.keyboard(keys), codeEntries.map { it.first }, T9Glide.MAX_ENDPOINT)

    private fun center(digit: Char) = keys.getValue(digit).let { (it.x + it.width / 2) to (it.y + it.height / 2) }

    /** 依次经过各键中心的折线（连按的键只经过一次）。 */
    private fun trace(digits: String): Pair<FloatArray, FloatArray> {
        val points = GlideDecoder.collapseRepeats(digits).map { center(it) }
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        points.zipWithNext().forEach { (a, b) ->
            for (step in 0 until 16) {
                val t = step / 16f
                xs += a.first + (b.first - a.first) * t; ys += a.second + (b.second - a.second) * t
            }
        }
        xs += points.last().first; ys += points.last().second
        return xs.toFloatArray() to ys.toFloatArray()
    }

    /** 和 GlideLexicon.t9Glide 一样：前 8 名加同一条线上的词，按习惯重排（这里没有前文）。 */
    private fun rank(digits: String, preferred: String?): List<String> {
        val (xs, ys) = trace(digits)
        val decoded = decoder.decode(xs, ys, limit = GlideLexicon.T9_RANK_POOL)
        val pool = (decoded + decoded.flatMap { decoder.sameShape(it) }).distinctBy { it.word }
            .sortedWith(compareBy<GlideCandidate> { it.cost }.thenBy { it.word })
        return GlideRanking.rerank(pool, { wordsOnCode[it].orEmpty() }, null, preferred).map { it.word }
    }

    private fun glide(digits: String, preferred: String?): Pair<String, List<String>> {
        val ranked = rank(digits, preferred)
        return ranked.first() to T9Glide.alternatives(ranked, { lines[it].orEmpty() }, wordOf).take(2)
    }

    @Test fun aChosenAlternativeComesFirstNextTime() {
        // 不记时：高兴 的线首选是 高中，高兴 在备选里。
        val (before, beforeAlternatives) = glide("4269464", null)
        assertEquals("高中", wordOf(before))
        assertTrue(beforeAlternatives.toString(), "高兴" in beforeAlternatives)
        // 点过 高兴 以后：首选是 高兴，高中 退到备选。
        val (after, afterAlternatives) = glide("4269464", "高兴")
        assertEquals("4269464", after)
        assertTrue(afterAlternatives.toString(), "高中" in afterAlternatives)
        // 行 和 中 同理；晚安 和 早餐 也是。
        assertEquals("9464", glide("9464", "行").first)
        assertEquals("92626", glide("92626", "晚安").first)
    }

    @Test fun unknownOrAlreadyFirstChoiceChangesNothing() {
        val plain = rank("4269464", null)
        assertEquals(plain, rank("4269464", "不在这条线上"))
        assertEquals(plain, rank("4269464", wordOf(plain.first())))
    }

    @Test fun choicesPersistAndOldOnesAreDropped() {
        val dir = Files.createTempDirectory("t9glide").toFile()
        try {
            T9GlideMemory.remember(dir, "4269464", "高兴")
            T9GlideMemory.remember(dir, "4269464", "高中")
            assertEquals("高中", T9GlideMemory.preferred(dir, "4269464"))
            assertNull(T9GlideMemory.preferred(dir, "9464"))
            // 换一个目录再换回来，从文件重新读。
            val other = Files.createTempDirectory("t9glide2").toFile()
            assertNull(T9GlideMemory.preferred(other, "4269464"))
            assertEquals("高中", T9GlideMemory.preferred(dir, "4269464"))
            for (i in 0..T9GlideMemory.LIMIT) T9GlideMemory.remember(dir, "2$i", "词")
            assertNull(T9GlideMemory.preferred(dir, "4269464"))
            assertEquals("词", T9GlideMemory.preferred(dir, "2${T9GlideMemory.LIMIT}"))
            other.deleteRecursively()
        } finally { dir.deleteRecursively() }
    }
}
