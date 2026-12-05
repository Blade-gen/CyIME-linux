package com.kingzcheung.xime.rime

/** Only consecutive background refinements may bridge the gap before a new menu is displayed. */
internal class CandidateRefinements {
    // Written under the engine lock. Publish both endpoints together for UI readers.
    @Volatile private var chain = LongRange.EMPTY

    fun record(before: Long, after: Long) {
        val previous = chain
        chain = when {
            before <= 0 || after != before + 1 -> LongRange.EMPTY
            previous.last == before -> previous.first..after
            else -> before..after
        }
    }

    fun resolve(displayed: Long, current: Long): Long? {
        val recent = chain
        return current.takeIf { it == recent.last && displayed >= recent.first && displayed < it }
    }
}
