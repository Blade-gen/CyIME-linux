package com.kingzcheung.xime.stats

import com.kingzcheung.xime.stats.TypingStatsData.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 按真人打字的节奏喂进去，看速度落在手机上打中文的正常范围里（11-27 群友 255、1192、10490 字/分）。 */
class TypingSpeedClockTest {

    /** 模拟一个人在屏幕键盘上打字：记下每次上屏的字数和时间，最后算速度，和 TypingStats 里的用法一样。 */
    private class Typist(seed: Int) {
        val rnd = Random(seed)
        val clock = TypingSpeedClock()
        var now = 1_000L
        var presses = 0L
        var typedMs = 0L
        var typedChars = 0L
        var bulkChars = 0L

        fun wait(from: Int, to: Int) { now += rnd.nextInt(from, to) }
        fun key() { wait(180, 330); clock.touch(now); presses++ }
        fun pick() { wait(300, 700); clock.touch(now); presses++ }
        fun commit(chars: Long, source: Source = Source.PINYIN, soft: Boolean = true) {
            if (TypingSpeedClock.isBulk(chars, source, soft, presses)) { bulkChars += chars; presses = 0; return }
            val speedChars = TypingSpeedClock.speedChars(chars, source, false, soft, presses)
            presses = 0
            val span = clock.commit(now, speedChars)
            typedMs += span.ms; typedChars += span.chars
        }
        /** 全拼打一个词：每个字三个键左右，最后点候选。 */
        fun word(chars: Int) { repeat(chars * 3 + rnd.nextInt(-1, 2)) { key() }; pick(); commit(chars.toLong()) }
        fun sentence() {
            repeat(rnd.nextInt(4, 7)) { word(rnd.nextInt(1, 4)); if (rnd.nextInt(4) == 0) wait(800, 2_500) }
            key(); commit(1) // 标点
        }
        fun speed(): Long? = TypingStatsData.speedOf(typedChars, typedMs)
    }

    @Test
    fun steadyPinyinTypingLandsInNormalRange() {
        val t = Typist(7)
        repeat(30) { t.sentence(); t.wait(3_000, 30_000) } // 句子之间看对方回复、想事情
        val speed = t.speed()!!
        assertTrue("speed $speed", speed in 30..90)
        t.clock.stop()
        assertTrue("best ${t.clock.best}", t.clock.best in speed..120)
    }

    @Test
    fun longPausesDoNotCountAndDoNotLiftTheSpeed() {
        val a = Typist(11).apply { repeat(20) { sentence(); wait(5_500, 6_000) } }
        val b = Typist(11).apply { repeat(20) { sentence(); wait(60_000, 61_000) } }
        assertEquals(a.speed(), b.speed())
    }

    @Test
    fun associationChainsCountTwoPerTapAndTheTimeBetween() {
        val t = Typist(3)
        repeat(20) {
            t.word(2)
            repeat(3) { t.pick(); t.commit(4) } // 联想一下出四个字，只算两个
            t.key(); t.commit(1)
            t.wait(4_000, 20_000)
        }
        val speed = t.speed()!!
        assertTrue("speed $speed", speed in 40..200)
    }

    @Test
    fun bigBlocksFromOneTapAreNotTyping() {
        val t = Typist(5)
        repeat(10) { t.sentence(); t.wait(2_000, 4_000) }
        val before = t.speed()
        // 分词面板、插件候选、翻译：点一下上屏一大段
        t.pick(); t.commit(3_000)
        t.pick(); t.commit(800)
        repeat(10) { t.sentence(); t.wait(2_000, 4_000) }
        assertEquals(3_800, t.bulkChars)
        val after = t.speed()!!
        assertTrue("before $before after $after", after in 30..90)
    }

    @Test
    fun bulkRule() {
        // 屏幕键盘：按键数 × 4 + 4 以内都算打的（整句、四字成语、短语）
        assertFalse(TypingSpeedClock.isBulk(12, Source.PINYIN, true, 30))
        assertFalse(TypingSpeedClock.isBulk(8, Source.PINYIN, true, 1))
        assertTrue(TypingSpeedClock.isBulk(9, Source.PINYIN, true, 1))
        assertTrue(TypingSpeedClock.isBulk(200, Source.PINYIN, true, 3))
        // 手写的笔画不算按键；实体键盘没有按键可数：一次超过 50 字才算整段
        assertFalse(TypingSpeedClock.isBulk(20, Source.HANDWRITING, true, 0))
        assertFalse(TypingSpeedClock.isBulk(30, Source.PINYIN, false, 0))
        assertTrue(TypingSpeedClock.isBulk(51, Source.PINYIN, false, 0))
    }

    @Test
    fun speedCharsOnlyTypedOnes() {
        assertEquals(0, TypingSpeedClock.speedChars(6, Source.VOICE, false, true, 0))
        assertEquals(0, TypingSpeedClock.speedChars(6, Source.PINYIN, true, true, 9))
        assertEquals(2, TypingSpeedClock.speedChars(4, Source.PINYIN, false, true, 1))
        assertEquals(4, TypingSpeedClock.speedChars(4, Source.PINYIN, false, true, 9))
        assertEquals(3, TypingSpeedClock.speedChars(3, Source.HANDWRITING, false, true, 0))
        assertEquals(5, TypingSpeedClock.speedChars(5, Source.PINYIN, false, false, 0))
    }

    @Test
    fun commitAfterAPauseWithNoKeysHasNoKnownTime() {
        val c = TypingSpeedClock()
        c.touch(1_000)
        assertEquals(TypingSpeedClock.Span(0, 0), c.commit(20_000, 5)) // 实体键盘停了 19 秒后上屏
        assertEquals(TypingSpeedClock.Span(2_000, 3), c.commit(22_000, 3))
    }

    @Test
    fun bestNeedsAFullMinuteAndAHumanPace() {
        val c = TypingSpeedClock()
        var t = 1_000L
        c.touch(t)
        // 40 秒打 60 个字：不到 1 分钟，不算纪录
        repeat(20) { t += 2_000; c.commit(t, 3) }
        c.stop()
        assertEquals(0, c.best)
        // 每句之间停 10 秒：停的不计时，几句连起来满 1 分钟就算：20 句 × 2 次 × 2 秒 = 80 秒、120 个字 → 90 字/分
        c.touch(t)
        repeat(20) { repeat(2) { t += 2_000; c.commit(t, 3) }; t += 10_000; c.touch(t) }
        c.stop()
        assertEquals(90, c.best)
        c.best = 0
        // 2 分钟 160 个字：80 字/分
        c.touch(t)
        repeat(40) { t += 3_000; c.commit(t, 4) }
        assertEquals(80, c.bestIncludingCurrent())
        c.stop()
        assertEquals(80, c.best)
        // 1 分钟 400 个字：不是人打得出来的，不当纪录
        c.touch(t)
        repeat(60) { t += 1_000; c.commit(t, 7) }
        c.stop()
        assertEquals(80, c.best)
    }

    @Test
    fun englishLettersDoNotEnterTheBest() {
        val c = TypingSpeedClock()
        var t = 1_000L
        c.touch(t)
        repeat(300) { t += 250; c.commit(t, 1, inBest = false) }
        c.stop()
        assertEquals(0, c.best)
        assertNull(TypingStatsData.speedOf(0, 0))
    }
}
