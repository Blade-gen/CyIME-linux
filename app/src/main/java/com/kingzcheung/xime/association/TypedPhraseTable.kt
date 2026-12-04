package com.kingzcheung.xime.association

/**
 * 打字学到的词组接续：一个词上屏后，紧接着又上屏了哪个词（「明天」→「开会」），各记几次。
 * 联想时按上文结尾去找学过的词（先找最长的），给出它后面接过的整词，而不是只给下一个字。
 *
 * 只记两段都是汉字、后一段至少两个字的接续：后一段只有一个字时，字和字的接续已经由 [UserNgramCache] 的二元、三元组记了，
 * 再记一遍等于同一个字加两次分。调用方负责加锁（[UserNgramCache] 的 stateLock）。
 */
class TypedPhraseTable {
    data class Prediction(val words: List<Pair<String, Float>>, val observations: Long) {
        companion object { val EMPTY = Prediction(emptyList(), 0L) }
    }

    private val rows = HashMap<String, HashMap<String, Int>>()
    var size = 0
        private set

    fun record(previous: String, text: String, count: Int = 1) {
        require(count > 0)
        val group = rows.getOrPut(previous) { HashMap() }
        val before = group[text]
        if (before == null) size++
        group[text] = if (before == null) count else Math.addExact(before, count)
    }

    /**
     * 上文结尾最长的、学过的词后面接过的词，按次数占比排；[Prediction.observations] 是那个词后面一共接过几次，
     * 融合时按它慢慢加权（和打字学到的字一样，见 NgramFusionEngine.USER_CONFIDENCE_EVENTS），打过一次不会直接排第一。
     */
    fun predict(context: String, topK: Int = 10): Prediction {
        if (topK <= 0 || rows.isEmpty()) return Prediction.EMPTY
        for (length in minOf(context.length, MAX_LENGTH) downTo 1) {
            val group = rows[context.takeLast(length)] ?: continue
            val total = group.values.sumOf { it.toLong() }
            if (total == 0L) continue
            val words = group.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(topK).map { it.key to (it.value / total.toFloat()) }
            return Prediction(words, total)
        }
        return Prediction.EMPTY
    }

    fun entries(): List<PersonalContinuation> =
        rows.flatMap { (previous, group) -> group.map { (text, count) -> PersonalContinuation(previous, text, count) } }

    fun replaceWith(entries: List<PersonalContinuation>) {
        rows.clear()
        size = 0
        entries.forEach { record(it.context, it.text, it.count) }
    }

    companion object {
        /** 两次分别上屏的词各自最多几个字。整句内的切词另受联想词表长度限制。 */
        const val MAX_LENGTH = 8

        /**
         * 一次上屏也可能包含多个词。复用导入语料的切词规则，只收相邻的两个已知词。
         * 单字边界没有明确的选词动作，避免把「联想」错误拆成「联」和另一个词。
         * 上屏运行在主线程，长文本保留原先的字级学习，不在此处切整篇文章。
         */
        internal fun withinCommit(
            text: String,
            isWord: (String) -> Boolean,
            inDictionary: (String) -> Boolean = { false },
        ): List<Pair<String, String>> {
            if (text.length !in 4..96) return emptyList()
            val pairs = mutableListOf<Pair<String, String>>()
            for (run in PersonalLearningData.hanRuns(text)) {
                if (run.length < 4) continue
                val words = PersonalLearningData.segmentWords(run, WordContinuationTable.MAX_CONTEXT_LENGTH, isWord)
                // 整词已收录时，分词器不会再拆它。仅当两半各自是打字词库里的词时，
                // 才同时学习词内接续，外面的词仍然和完整词相连。单凭聊天相邻两字不拆词。
                for (word in words) {
                    if (word.length != 4) continue
                    val left = word.take(2)
                    val right = word.drop(2)
                    if (inDictionary(left) && inDictionary(right)) pairs += left to right
                }
                for (i in 1 until words.size) {
                    val left = words[i - 1]
                    val right = words[i]
                    if (left.codePointCount(0, left.length) >= 2 && learns(left, right)) pairs += left to right
                }
            }
            return pairs
        }

        fun learns(previous: String, text: String): Boolean =
            isHanWord(previous, 1) && isHanWord(text, 2)

        private fun isHanWord(text: String, minLength: Int): Boolean {
            val length = text.codePointCount(0, text.length)
            return length in minLength..MAX_LENGTH &&
                text.codePoints().allMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }
        }
    }
}
