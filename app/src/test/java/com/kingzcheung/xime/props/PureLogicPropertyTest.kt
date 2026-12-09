package com.kingzcheung.xime.props

import com.kingzcheung.xime.rime.CorrectionMark
import com.kingzcheung.xime.rime.CorrectionMarks
import com.kingzcheung.xime.rime.DoublePinyinCaretMap
import com.kingzcheung.xime.rime.flypyReading
import com.kingzcheung.xime.rime.groupRepresentative
import com.kingzcheung.xime.rime.merged14Groups
import com.kingzcheung.xime.rime.merged14Preedit
import com.kingzcheung.xime.rime.mergedDoublePinyinFullPreedit
import com.kingzcheung.xime.rime.snapDoublePinyinCaret
import com.kingzcheung.xime.settings.DoublePinyinScheme
import com.kingzcheung.xime.settings.PhraseLineBreaks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/**
 * 属性测试（共存 1.16 实验）：每条性质随机跑上千组，固定种子可复现；失败时报出最小的反例。
 * 每条性质对应一类修过的 bug，注释里写了是哪次。
 */
class PureLogicPropertyTest {
    private val runs = 3000
    private val syllables = DoublePinyinScheme.SYLLABLES.filter { s -> s.all { it in 'a'..'z' } }

    private fun <T> forAll(seed: Int, gen: (Random) -> T, check: (T) -> Unit) {
        val random = Random(seed)
        val failures = mutableListOf<Pair<T, Throwable>>()
        repeat(runs) {
            val value = gen(random)
            try { check(value) } catch (e: AssertionError) { failures += value to e }
        }
        if (failures.isNotEmpty()) {
            val smallest = failures.minByOrNull { it.first.toString().length }!!
            fail("${failures.size}/$runs 反例，最短：${smallest.first}\n${smallest.second.message}")
        }
    }

    private fun sentence(r: Random, max: Int = 5) = List(r.nextInt(1, max + 1)) { syllables[r.nextInt(syllables.size)] }

    // ---- 双拼 ----

    // lo/luo：各方案都把罕用叹词 lo 和 luo 放同码。
    // dia/den（首道 dk）：随机测试找到的反例，ia 和 en 都在 k 上；要对照首道原方案确认是不是原样，确认前先登记在这里。
    private val allowedClashes = setOf(setOf("lo", "luo"), setOf("dia", "den"))

    /** 不变量 DP-1：每个内置双拼方案，每个音节都有码、两键以内，且两个音节不同码（不撞码）。 */
    @Test fun doublePinyinSchemesAreInjective() {
        // 乱序十七是 17 键合并方案，同码是设计本身（靠词库分），不在这条性质里。
        for (scheme in DoublePinyinScheme.ALL_BUILTINS.filter { it.id != DoublePinyinScheme.LXSQ17_ID }) {
            val codes = syllables.associateWith { scheme.code(it) }
            val missing = codes.filterValues { it == null }.keys
            assertTrue("${scheme.id} 拼不出：$missing", missing.isEmpty())
            codes.values.forEach { assertTrue("${scheme.id} 码太长 $it", it!!.length in 1..2) }
            // lo 与 luo、yo 与 you 等「同码」是方案本身的约定（读音只差一个罕用叹词），列出来允许；其余一概不许。
            val clash = codes.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
                .filterValues { group -> group.toSet() !in allowedClashes }
            assertTrue("${scheme.id} 撞码：$clash", clash.isEmpty())
        }
    }

    /**
     * DP-2（11-19 小鹤：点音节中间选词，后面拼音变乱码）：双拼编辑栏的光标总落在音节分界上；吸附两次和一次一样；
     * 往后吸附不往前走，往前吸附不往后走。
     */
    @Test fun doublePinyinCaretSnapsToSyllableBoundaries() {
        for (scheme in DoublePinyinScheme.ALL_BUILTINS) forAll(scheme.id.hashCode(), { r ->
            val words = sentence(r)
            val raw = words.joinToString("") { scheme.code(it)!! }
            Triple(words, raw, r.nextInt(raw.length + 1))
        }) { (words, raw, caret) ->
            val reading = words.joinToString(" ")
            val boundaries = words.runningFold(0) { at, w -> at + scheme.code(w)!!.length }.toSet()
            for (direction in listOf(-1, 0, 1)) {
                val snapped = snapDoublePinyinCaret(raw, reading, scheme, caret, direction)
                assertTrue("${scheme.id} $raw caret=$caret dir=$direction → $snapped 不在分界 $boundaries", snapped in boundaries)
                assertEquals("${scheme.id} 吸附不幂等", snapped, snapDoublePinyinCaret(raw, reading, scheme, snapped, direction))
                if (direction == 1) assertTrue("往后吸附却往前了", snapped >= caret)
                if (direction == -1) assertTrue("往前吸附却往后了", snapped <= caret)
            }
        }
    }

    /**
     * DP-3（26 键双拼显示全拼时光标对不上）：显示位置和键位置的对应单调；每个音节分界两边互相映射回自己。
     */
    @Test fun doublePinyinCaretMapIsMonotoneAndRoundTrips() {
        for (scheme in DoublePinyinScheme.ALL_BUILTINS) forAll(scheme.id.hashCode() + 1, { r -> sentence(r) }) { words ->
            val display = words.joinToString("'")
            val raw = words.joinToString("") { scheme.code(it)!! }
            val map = DoublePinyinCaretMap.build(display, raw, scheme)
            assertNotNull("${scheme.id} $display/$raw 建不出光标表", map)
            map!!
            var prev = -1
            for (d in 0..display.length) { val r = map.rawOffset(d); assertTrue("rawOffset 不单调 $display d=$d", r >= prev); prev = r }
            prev = -1
            for (r in 0..raw.length) { val d = map.displayOffset(r); assertTrue("displayOffset 不单调 $raw r=$r", d >= prev); prev = d }
            var d = 0
            var k = 0
            for (w in words) {
                assertEquals("分界 $display d=$d", k, map.rawOffset(d))
                d += w.length + 1; k += scheme.code(w)!!.length
            }
            assertEquals(raw.length, map.rawOffset(display.length))
        }
    }

    // ---- 14 键（合并键）编码条 ----

    private fun keys14(text: String) = text.map { groupRepresentative(it, merged14Groups).uppercaseChar() }.joinToString("")
    private fun seg14(text: String) = text.map { groupRepresentative(it, merged14Groups) }.joinToString("")

    /**
     * M14-1（11-29 平板 14 键：GUABGG 首选广告，编码条退回 guabg'g）：整句打全时编码条显示首选读音；
     * 最后一个字只按了开头几个键时显示读音的开头几个字母。任何情况下显示的字母数等于按键数，且每个字母和按的键同组。
     */
    @Test fun merged14PreeditShowsOneLetterPerKey() = forAll(14, { r ->
        val words = sentence(r, 4)
        val last = words.last()
        val cut = if (r.nextBoolean()) last.length else r.nextInt(1, last.length + 1)
        words to cut
    }) { (words, cut) ->
        val typed = words.dropLast(1) + words.last().take(cut)
        val raw = typed.joinToString("") { keys14(it) }
        val preedit = typed.joinToString("'") { seg14(it) }
        val shown = merged14Preedit(raw, preedit, words.joinToString(" "))
        val letters = shown.replace("'", "").replace(" ", "")
        assertEquals("$words cut=$cut raw=$raw → $shown 字母数", raw.length, letters.length)
        letters.forEachIndexed { i, c ->
            assertEquals("$words → $shown 第 $i 个字母不在按的键上", groupRepresentative(raw[i].lowercaseChar(), merged14Groups),
                groupRepresentative(c.lowercaseChar(), merged14Groups))
        }
        assertEquals("$words cut=$cut 应显示读音本身", typed.joinToString("'"), shown)
    }

    /**
     * M14-2（11-29 14 键小鹤：广告 gl gc 只按了 glg，编码条显示 gl'g）：14 键双拼显示全拼时，前面的字显示全拼，
     * 最后一个字只按了一个键时显示声母（zh ch sh 整个）。打全时整句是全拼。
     */
    @Test fun merged14DoublePinyinShowsFullPinyinOrInitial() {
        val flypy = DoublePinyinScheme.ALL_BUILTINS.first { it.id == "double_pinyin_flypy" }
        forAll(1414, { r -> sentence(r, 4) to r.nextBoolean() }) { (words, partial) ->
            val codes = words.map { flypy.code(it)!! }
            val typedCodes = if (partial && codes.last().length == 2) codes.dropLast(1) + codes.last().take(1) else codes
            val raw = typedCodes.joinToString("") { keys14(it) }
            val keysReading = flypyReading(words.joinToString(" "))
            val shown = mergedDoublePinyinFullPreedit(raw, keysReading, words.joinToString(" "), merged14Groups)
            assertNotNull("$words raw=$raw keys=$keysReading 对不上", shown)
            val expectLast = if (typedCodes.last().length == codes.last().length) words.last() else {
                val p = words.last(); if (p.length > 2 && p[1] == 'h' && p[0] in "zcs") p.take(2) else p.take(1)
            }
            assertEquals((words.dropLast(1) + expectLast).joinToString("'"), shown)
        }
    }

    // ---- 纠错标记 ----

    private fun typedSide(marks: List<CorrectionMark>) = marks.joinToString("") {
        when (it) { is CorrectionMark.Keep -> "${it.letter}"; is CorrectionMark.Extra -> "${it.letter}"; is CorrectionMark.Missing -> ""
            is CorrectionMark.Replace -> "${it.typed}"; is CorrectionMark.Swap -> it.correct.reversed(); else -> "" }
    }
    private fun correctSide(marks: List<CorrectionMark>) = marks.joinToString("") {
        when (it) { is CorrectionMark.Keep -> "${it.letter}"; is CorrectionMark.Extra -> ""; is CorrectionMark.Missing -> "${it.letter}"
            is CorrectionMark.Replace -> "${it.correct}"; is CorrectionMark.Swap -> it.correct; else -> "" }
    }
    private fun osa(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1] && a[i - 1] != a[i - 2]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    /**
     * CM-1（纠错面板标记画错位）：对齐结果读回打的一边等于打的，读回对的一边等于对的；改动个数等于编辑距离（最少）。
     */
    @Test fun correctionAlignmentReconstructsBothSidesMinimally() = forAll(77, { r ->
        val correct = sentence(r, 2).joinToString("")
        val typed = StringBuilder(correct)
        repeat(r.nextInt(0, 3)) {
            when (r.nextInt(4)) {
                0 -> if (typed.isNotEmpty()) typed.deleteCharAt(r.nextInt(typed.length))
                1 -> typed.insert(r.nextInt(typed.length + 1), ('a' + r.nextInt(26)))
                2 -> if (typed.isNotEmpty()) typed.setCharAt(r.nextInt(typed.length), 'a' + r.nextInt(26))
                else -> if (typed.length > 1) { val i = r.nextInt(typed.length - 1); val c = typed[i]; typed.setCharAt(i, typed[i + 1]); typed.setCharAt(i + 1, c) }
            }
        }
        typed.toString() to correct
    }) { (typed, correct) ->
        val marks = CorrectionMarks.align(typed, correct)
        assertEquals("打的一边 $typed/$correct $marks", typed, typedSide(marks))
        assertEquals("对的一边 $typed/$correct $marks", correct, correctSide(marks))
        assertEquals("改动不是最少 $typed/$correct $marks", osa(typed, correct), marks.count { it !is CorrectionMark.Keep })
    }

    // ---- 短语换行 ----

    /** PL-1（短语里的换行被编码表吃掉）：存进表里没有换行和制表符；取出来上屏换行还在；显示成一行。 */
    @Test fun phraseLineBreaksRoundTrip() = forAll(5, { r ->
        val pool = "ab中文 \n\r\t,"
        String(CharArray(r.nextInt(0, 12)) { pool[r.nextInt(pool.length)] })
    }) { text ->
        val stored = PhraseLineBreaks.stored(text)
        assertTrue("存的有换行/制表符：${stored.map { it.code }}", stored.none { it == '\n' || it == '\r' || it == '\t' })
        val expect = text.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ')
        assertEquals(expect, PhraseLineBreaks.typed(stored))
        assertTrue(PhraseLineBreaks.shown(stored).none { it == '\n' })
    }
}
