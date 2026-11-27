package com.kingzcheung.xime.speech

import java.io.File

/**
 * 语音识别参考的用户词：用户自己的词（主进程写的 [USER_FILE]：我的短语、个人词库、用户词库里常选的词，近的在前）和
 * 已启用的细胞词库。识别时给这些词加分（X-ASR 用 sherpa-onnx 原生热词）。
 *
 * 只留 2～[MAX_CHARS] 个汉字的词。九键词组模型里常见的词（单词概率高于 e^[COMMON]）去掉：模型本来就认得，
 * 加分只会把同音的常用词改错。没装九键词组模型时不按常见程度筛，只靠上限。
 * 2026-11-15 合成语音测评（asr-lexicon-1115）：词表 300 词召回 35%→82%，对照句不变；5000 词时开始有少量误加，
 * 所以用户自己的词在前、加分高，细胞词库的词在后、加分低，各自封顶。
 */
internal object VoiceWords {
    const val USER_FILE = "voice/user_words.txt"
    const val MAX_CHARS = 6
    const val MAX_USER = 1000
    const val MAX_CELL = 3000
    /** ln P 高于这个（约百万分之六）的词算常见。输入法 −12.0、豆包 −12.9、原神 −13.2、其中 −10.4、我们 −5.6。 */
    const val COMMON = -12.0
    /** X-ASR 原生热词每字加分：用户词 2.0、细胞词库 1.5（测评 300 词 2.0 召回 137→197，2000 词 1.5 为 185，对照句无误加）。 */
    const val USER_SCORE = 2.0f
    const val CELL_SCORE = 1.5f
    /** SenseVoice 解码时每个 token 的加分（[CtcHotwordSearch]）：300 词 λ3 召回 106→247、无误加；5000 词 λ3 有误加、λ2 无。 */
    const val SV_USER_LAMBDA = 3.0f
    const val SV_CELL_LAMBDA = 2.0f

    data class Word(val text: String, val user: Boolean)

    private fun isHan(c: Char) = c in '㐀'..'鿿'
    fun eligible(text: String) = text.length in 2..MAX_CHARS && text.all(::isHan)

    /**
     * [user]：用户词，重要的在前。[cell]：细胞词库的词，重要的在前。[model] 为 null 时不按常见程度筛。
     * 同一个词只留一次（用户词优先）。
     */
    fun select(user: Sequence<String>, cell: Sequence<String>, model: WordLanguageModel?): List<Word> {
        val seen = HashSet<String>()
        fun common(w: String): Boolean {
            val m = model ?: return false
            val id = m.id(w)
            return id >= 0 && m.unigram(id) > COMMON
        }
        fun take(words: Sequence<String>, limit: Int, isUser: Boolean): List<Word> =
            words.map { it.trim() }.filter { eligible(it) && it !in seen && !common(it) }
                .onEach { seen.add(it) }.take(limit).map { Word(it, isUser) }.toList()
        val own = take(user, MAX_USER, true)
        return own + take(cell, MAX_CELL, false)
    }

    /** sherpa-onnx 离线 transducer 的热词串（modelingUnit = "bpe"）：每行一个词，字之间空格，行尾 `:分数`。 */
    fun transducerHotwords(words: List<Word>): String = words.joinToString("\n") { w ->
        w.text.toCharArray().joinToString(" ") + " :" + (if (w.user) USER_SCORE else CELL_SCORE)
    }

    /** 用户词库学到的词最多取这么多（写进 [USER_FILE] 前）；至少选过 [MIN_COMMITS] 次。 */
    const val MAX_LEARNED = 3000
    const val MIN_COMMITS = 2

    /**
     * Rime 用户词库快照（`编码<TAB>文字<TAB>c=次数 d=权重 t=时间`）里的词：2～[MAX_CHARS] 个汉字、选过至少
     * [MIN_COMMITS] 次，最近用过的在前，同时间次数多的在前。
     */
    fun learnedWords(userdbRows: Sequence<String>): List<String> {
        val best = HashMap<String, Pair<Long, Int>>()
        for (line in userdbRows) {
            if (line.isBlank() || line.startsWith("#")) continue
            val cols = line.split('\t')
            if (cols.size < 3 || !eligible(cols[1])) continue
            var commits = 0; var tick = 0L
            for (f in cols[2].split(' ')) when {
                f.startsWith("c=") -> commits = f.substring(2).toIntOrNull() ?: 0
                f.startsWith("t=") -> tick = f.substring(2).toLongOrNull() ?: 0L
            }
            if (commits < MIN_COMMITS) continue
            val old = best[cols[1]]
            if (old == null || tick > old.first) best[cols[1]] = tick to maxOf(commits, old?.second ?: 0)
        }
        return best.entries.sortedWith(compareByDescending<Map.Entry<String, Pair<Long, Int>>> { it.value.first }
            .thenByDescending { it.value.second }.thenBy { it.key }).take(MAX_LEARNED).map { it.key }
    }

    /** Rime 词库行（`词<TAB>编码<TAB>权重`），按权重从高到低。 */
    internal fun cellWords(lines: Sequence<String>): List<String> {
        val all = lines.toList()
        val start = all.indexOfFirst { it.trimEnd() == "..." } + 1   // 没有 YAML 头时从第一行起
        val rows = ArrayList<Pair<String, Double>>()
        for (line in all.subList(start, all.size)) {
            if (line.isBlank() || line.startsWith("#")) continue
            val cols = line.split('\t')
            val weight = cols.getOrNull(2)?.trim()?.toDoubleOrNull() ?: 0.0
            if (eligible(cols[0])) rows.add(cols[0] to weight)
        }
        return rows.sortedByDescending { it.second }.map { it.first }
    }

    @Volatile private var cached: Pair<String, List<Word>>? = null

    /** 当前的词（按文件修改时间缓存）。读不到就是空表，识别照旧。 */
    fun forFiles(filesDir: File): List<Word> = runCatching {
        val userFile = File(filesDir, USER_FILE)
        val store = com.kingzcheung.xime.settings.CellDictionaryStore(File(filesDir, "cell-dictionaries"))
        val cellFiles = store.read().applied.sorted().map { store.dictionaryFile(it) }.filter { it.isFile }
        val lm = File(filesDir, "rime/t9_ngram.lm")
        val key = (listOf(userFile, lm) + cellFiles).joinToString("|") { "${it.name}:${it.isFile}:${it.length()}:${it.lastModified()}" }
        cached?.let { if (it.first == key) return@runCatching it.second }
        val user = if (userFile.isFile) userFile.readLines(Charsets.UTF_8).map { it.substringBefore('\t') } else emptyList()
        // 细胞词库各自按权重排好后轮流取，一本大词库（如方舟 5000 多条）不会把别的挤掉。
        val perDict = cellFiles.map { f -> f.useLines(Charsets.UTF_8) { cellWords(it) } }
        val cell = sequence {
            val longest = perDict.maxOfOrNull { it.size } ?: 0
            for (i in 0 until longest) for (d in perDict) if (i < d.size) yield(d[i])
        }
        val model = if (lm.isFile) runCatching { WordNgram.open(lm) }.getOrNull() else null
        select(user.asSequence(), cell, model).also { cached = key to it }
    }.getOrDefault(emptyList())
}
