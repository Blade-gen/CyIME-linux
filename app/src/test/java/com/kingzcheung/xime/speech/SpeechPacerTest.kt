package com.kingzcheung.xime.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future

/** 逐字打出（[SpeechPacer]）：用假时钟一步步走。 */
class SpeechPacerTest {
    private class Clock {
        var now = 0L
        val tasks = mutableListOf<Pair<Long, Runnable>>()
        val futures = mutableListOf<CompletableFuture<Unit>>()
        fun schedule(delay: Long, task: Runnable): Future<*> {
            val f = CompletableFuture<Unit>()
            tasks.add(now + delay to Runnable { if (!f.isCancelled) { f.complete(Unit); task.run() } }); futures.add(f)
            return f
        }
        /** 走到 [until] 为止，到点的任务按时间顺序跑。 */
        fun advance(until: Long) {
            while (true) {
                val next = tasks.minByOrNull { it.first } ?: break
                if (next.first > until) break
                tasks.remove(next); now = next.first; next.second.run()
            }
            now = until
        }
    }

    private fun pacer(clock: Clock, shown: MutableList<String>) =
        SpeechPacer({ d, t -> clock.schedule(d, t) }, { shown.add(it) })

    @Test fun `three new characters come out one at a time and catch up within the chunk`() {
        val c = Clock(); val shown = mutableListOf<String>(); val p = pacer(c, shown)
        p.offer("今天下")
        assertEquals(listOf("今"), shown)
        c.advance(600)
        assertEquals(listOf("今", "今天", "今天下"), shown)
        c.now = 600; p.offer("今天下午三点")
        c.advance(1200)
        assertEquals(listOf("今", "今天", "今天下", "今天下午", "今天下午三", "今天下午三点"), shown)
    }

    @Test fun `every shown text is a prefix of the target it was heading to and ends on the target`() {
        val r = java.util.Random(7)
        val pool = "今天下午三点开会别迟到我们在二楼会议室见hello world 123，。"
        repeat(2000) {
            val c = Clock(); val shown = mutableListOf<String>(); val p = pacer(c, shown)
            var target = ""; val targets = mutableListOf<String>()
            repeat(1 + r.nextInt(8)) {
                // 多数往后接，少数改前面的字（停顿校正）。
                target = if (target.isNotEmpty() && r.nextInt(4) == 0) {
                    val cut = r.nextInt(target.length)
                    target.substring(0, cut) + pool[r.nextInt(pool.length)] + target.substring(cut)
                } else target + (1..1 + r.nextInt(5)).map { pool[r.nextInt(pool.length)] }.joinToString("")
                targets.add(target)
                p.offer(target)
                c.advance(c.now + r.nextInt(900).toLong())
            }
            c.advance(c.now + 60_000)
            assertEquals(target, shown.lastOrNull() ?: "")
            shown.forEach { s -> assertTrue("$s not a prefix of any target", targets.any { it.startsWith(s) }) }
        }
    }

    @Test fun `the first character is immediate and the last waits at most 200 ms`() {
        for (k in 1..30) {
            val c = Clock(); val shown = mutableListOf<String>(); val p = pacer(c, shown)
            val text = "今天下午三点开会别迟到我们在二楼会议室见面吧好的明天见再说吧".take(k)
            p.offer(text)
            assertEquals(1, shown.size)
            c.advance(200)
            assertEquals(text, shown.last())
        }
    }

    @Test fun `numbers with a decimal point come out whole`() {
        assertEquals(3, SpeechPacer.nextUnitEnd("3.5元", 0))
        assertEquals(5, SpeechPacer.nextUnitEnd("1,200个", 0))
        assertEquals(2, SpeechPacer.nextUnitEnd("好.", 0))
    }

    @Test fun `nothing is shown after cancel`() {
        val c = Clock(); val shown = mutableListOf<String>(); val p = pacer(c, shown)
        p.offer("今天下午三点")
        assertEquals("今天下午三点", p.cancel())
        val before = shown.toList()
        c.advance(10_000)
        p.offer("今天下午三点开会")
        assertEquals(before, shown)
    }

    @Test fun `a rewrite replaces from the common prefix without flashing an empty line`() {
        val c = Clock(); val shown = mutableListOf<String>(); val p = pacer(c, shown)
        p.offer("浅绿米灰"); c.advance(2000)
        shown.clear(); p.offer("嵌绿米灰。")
        c.advance(4000)
        assertEquals("嵌", shown.first())
        assertEquals("嵌绿米灰。", shown.last())
    }

    @Test fun `an English word and trailing punctuation come out together`() {
        assertEquals(5, SpeechPacer.nextUnitEnd("hello world", 0))
        assertEquals(11, SpeechPacer.nextUnitEnd("hello world", 5))
        assertEquals(2, SpeechPacer.nextUnitEnd("好，的", 0))
        assertEquals(4, SpeechPacer.units("我用Android吧", 0))
        assertEquals(0, SpeechPacer.units("我，", 2))
    }
}
