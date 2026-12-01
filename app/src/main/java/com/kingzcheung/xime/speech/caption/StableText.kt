package com.kingzcheung.xime.speech.caption

/**
 * What the reader sees of a sentence that is still being said (user 2026-12-01: 「一句话被反复修改了11次」).
 *
 * The recognizer re-reads the whole sentence every chunk (streaming) or every 0.6 s (preview), and
 * each new reading may change words it already gave, so the old page rewrote the same line again
 * and again; and every reading ends in 「。」, so each new word was inserted before a mark already on
 * screen and drawn as a correction. Now a word goes on screen only once two readings in a row agree
 * on it (the first reading shows all but its last words), trailing marks wait, and words are only added at the end. Text on screen changes only when
 * two readings agree on a different start (rare), and once more when the final reading arrives
 * ([final]).
 *
 * Agreement ignores punctuation and spaces: the readings move commas around far more than words.
 */
internal class StableText {
    private var previous = ""
    /** On screen now; only ever grows until the final. */
    var shown = ""
        private set

    /** A new reading of the unfinished sentence; returns what to show. */
    fun partial(reading: String): String {
        val words = key(reading)
        // The very first reading has nothing to agree with; waiting for a second one held every sentence
        // back 0.6 s (user 12-01: 「一句话等3秒才出来」). Its last words are the least sure, so they wait.
        val agreed = if (previous.isEmpty()) words.dropLast(FIRST_HOLD) else commonPrefix(key(previous), words)
        previous = reading
        val have = key(shown)
        if (agreed.length <= have.length) return shown
        val cut = endOfKeyPrefix(reading, agreed.length)
        if (agreed.startsWith(have)) {
            // Only words are added at the end; what is on screen stays exactly as it is.
            shown = (shown + reading.substring(endOfKeyPrefix(reading, have.length), cut)).trimStart()
        } else {
            // Two readings in a row now agree on more words, and they differ from the screen (e.g. the
            // first word was missed: 「天呢我就」 → 「今天呢我就先和大家」). Keeping the wrong start until
            // the final would hide the whole sentence, so this is the one rewrite allowed before it.
            shown = reading.substring(0, cut).trimStart()
        }
        return shown
    }

    /** The finished sentence: shown as given, the one correction a reader sees. */
    fun final(text: String): String { shown = text; previous = text; return text }

    private companion object {
        /**
         * Letters of the first reading held back. Replay of 32 sentences (sr-data, 0.6 s SenseVoice
         * re-reads): 0 → first words at reading 1.0 but 25 rewrites; 2 → reading 1.4, 19 rewrites;
         * waiting for agreement → reading 2.5, 11 rewrites. The old page: 144 rewrites, up to 12 in one
         * sentence.
         */
        const val FIRST_HOLD = 2
        fun counts(c: Char) = c.isLetterOrDigit()
        fun key(text: String): String = buildString { for (c in text) if (counts(c)) append(c.lowercaseChar()) }
        fun commonPrefix(a: String, b: String): String {
            var n = 0
            while (n < a.length && n < b.length && a[n] == b[n]) n++
            return a.substring(0, n)
        }
        /** Index in [text] just after its first [count] letters/digits (punctuation after them stays out). */
        fun endOfKeyPrefix(text: String, count: Int): Int {
            if (count == 0) return 0
            var seen = 0
            for (i in text.indices) if (counts(text[i])) { seen++; if (seen == count) return i + 1 }
            return text.length
        }
    }
}
