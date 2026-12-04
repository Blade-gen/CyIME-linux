package com.kingzcheung.xime.association

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NgramFusionEngine(private val context: Context, private val userNgramCache: UserNgramCache = UserNgramCache(context)) {
    companion object {
        private const val TAG = "NgramFusionEngine"
        private const val DEFAULT_LAMBDA = 0.7f
        /** Mixture weights over probabilities: bundled n-gram table, personal data. */
        const val BASE_WEIGHT = 0.7f
        const val USER_WEIGHT = 0.15f
        /** Typed observations reach full weight after this many events on the same context. */
        const val USER_CONFIDENCE_EVENTS = 8f

        /**
         * 打包时 .gz 资源会被解压、去掉 .gz 后缀放进安装包（AssetManager 只认去掉后缀的名字），
         * 所以先按去掉后缀的名字读纯文本，找不到再按原名读 gzip。
         */
        internal fun openTextAsset(context: Context, name: String): java.io.Reader {
            val plain = name.removeSuffix(".gz")
            if (plain != name) {
                try {
                    return context.assets.open(plain).reader(Charsets.UTF_8)
                } catch (_: java.io.FileNotFoundException) {
                }
            }
            return java.util.zip.GZIPInputStream(context.assets.open(name)).reader(Charsets.UTF_8)
        }
    }
    
    private var lambda = DEFAULT_LAMBDA
    private var isInitialized = false
    private var baseModel: BaseAssociationModel? = null
    /** 整词后面常接什么（从内置词库生成）；安装包里没有这个文件时为 null，联想照旧只用联想表。 */
    private var wordTable: WordContinuationTable? = null
    // A word boundary and the middle of a word have different next-token
    // distributions. This table counts only adjacent, complete corpus tokens.
    private var nextWordTable: WordContinuationTable? = null
    private var domain: DomainContinuations? = null
    private var twoCharWords = IntArray(0)

    private fun inDictionary(word: String): Boolean {
        if (word.length != 2 || word[0] !in '一'..'鿿' || word[1] !in '一'..'鿿') return false
        return twoCharWords.binarySearch(((word[0] - '一') shl 16) or word[1].code) >= 0
    }
    
    suspend fun initialize(): Boolean {
        if (isInitialized) return true
        
        val result = userNgramCache.initialize()
        baseModel = withContext(Dispatchers.IO) {
            // Without the marks the table still works; after a whole word it then behaves as before.
            val wordCompletions = try {
                openTextAsset(BaseAssociationModel.WORD_COMPLETIONS_ASSET).use(BaseAssociationModel::readWordCompletions)
            } catch (error: Exception) {
                Log.e(TAG, "Association word completion marks failed to load", error)
                emptyMap()
            }
            try {
                context.assets.open(BaseAssociationModel.ASSET).use { input ->
                    java.util.zip.GZIPInputStream(input).reader(Charsets.UTF_8).use {
                        BaseAssociationModel.readWithWordCompletions(it, wordCompletions)
                    }
                }
            } catch (error: Exception) {
                Log.e(TAG, "Bundled association model failed to load", error)
                null
            }
        }
        wordTable = withContext(Dispatchers.IO) {
            try {
                openTextAsset(WordContinuationTable.ASSET).use(WordContinuationTable::read)
            } catch (error: Exception) {
                Log.e(TAG, "Word continuation table failed to load", error)
                null
            }
        }
        nextWordTable = withContext(Dispatchers.IO) {
            try {
                openTextAsset(WordContinuationTable.NEXT_WORD_ASSET).use(WordContinuationTable::read)
            } catch (error: Exception) {
                Log.e(TAG, "Whole-word transitions failed to load", error)
                null
            }
        }
        twoCharWords = withContext(Dispatchers.IO) {
            try {
                java.io.DataInputStream(context.assets.open("association/han-words-2-v1.bin").buffered()).use { input ->
                    val size = input.readInt()
                    require(size in 1 until 1_000_000)
                    IntArray(size) { input.readInt() }
                }
            } catch (error: Exception) {
                Log.e(TAG, "Learning dictionary failed to load", error)
                IntArray(0)
            }
        }
        domain = withContext(Dispatchers.IO) {
            try {
                context.assets.open(DomainContinuations.ASSET).reader(Charsets.UTF_8).use(DomainContinuations::read)
            } catch (error: Exception) {
                Log.e(TAG, "Domain continuations failed to load", error)
                null
            }
        }
        isInitialized = result || baseModel != null
        return isInitialized
    }

    private fun openTextAsset(name: String): java.io.Reader = openTextAsset(context, name)

    private val typedWordLookup = ::knownWord
    private val lexicalPair = ::inDictionary

    fun recordUserInput(text: String, preceding: String = "", previousCommit: String = "") {
        userNgramCache.recordInput(text, preceding, previousCommit, TypedPhraseTable.withinCommit(text, typedWordLookup, lexicalPair))
    }

    private fun knownWord(word: String): Boolean = word.length in 2..4 &&
        (inDictionary(word) || baseModel?.hasTwoCharacterContext(word) == true || wordTable?.hasContext(word) == true || domain?.knows(word) == true)
    
    /** [afterWholeWord]: see [BaseAssociationModel.predict]; only the corpus table depends on it. */
    fun fuseCandidates(
        context: String,
        afterWholeWord: Boolean = false,
    ): List<AssociationCandidate> {
        if (!isInitialized) return emptyList()
        
        // One scale: every source contributes a probability of the continuation given the
        // context, mixed with fixed weights. The corpus table leads; personal observations only
        // add a bounded share, so a rare long phrase cannot outrank 个/是/些 after 这 on its own.
        val allCandidates = mutableMapOf<String, Float>()
        baseModel?.predict(context, BaseAssociationModel.MAX_PER_CONTEXT, afterWholeWord)?.forEach {
            allCandidates[it.text] = BASE_WEIGHT * it.score
        }
        // The corpus table knows the last one or two characters only. When the context ends with a longer
        // dictionary word (厄尔尼诺), what follows that whole word (现象) joins on the same scale.
        val baseLength = baseModel?.contextLength(context) ?: 0
        val whole = wordTable?.lookup(context)
        mergeWordContinuations(allCandidates, baseLength, whole, BASE_WEIGHT)
        val matched = maxOf(baseLength, whole?.contextLength ?: 0)
        val phrases = userNgramCache.phraseCandidates(context)
        val phraseConfidence = minOf(1f, phrases.observations / USER_CONFIDENCE_EVENTS)
        if (afterWholeWord) {
            // The same chat can occur in both tables. Use the stronger estimate,
            // never sum it twice. Preserve the existing personalized distribution.
            val next = nextWordTable?.lookup(context)
            if (next != null && next.contextLength >= matched) {
                for (candidate in next.candidates) {
                    val score = BASE_WEIGHT * candidate.score * (1f - phraseConfidence)
                    if (score > (allCandidates[candidate.text] ?: 0f)) allCandidates[candidate.text] = score
                }
            }
        }
        domain?.merge(allCandidates, context, matched)
        // Imported personal corpora carry their own counts (0.4·share); typed observations are
        // shares over few events, so they earn weight gradually (n/USER_CONFIDENCE_EVENTS).
        userNgramCache.profileCandidates(context).forEach { candidate ->
            allCandidates[candidate.text] = (allCandidates[candidate.text] ?: 0f) + USER_WEIGHT * candidate.score / 0.4f
        }
        // 打字学到的词组接续（上文最后一个词后面接过的整词）：和学到的字同一个份额、同样按次数慢慢加权。
        // 打完「明天」接「开会」，字的接续里也记了一次「天→开」：同一次打字，整词已经算了，这一份不再给单个「开」，
        // 否则单字「开」总排在「开会」前面。字自己多出来的（单独打过「开」）照常算。
        val explainedByWords = HashMap<String, Float>()
        phrases.words.forEach { (word, share) ->
            val score = USER_WEIGHT * phraseConfidence * share
            allCandidates[word] = (allCandidates[word] ?: 0f) + score
            val first = word.substring(0, word.offsetByCodePoints(0, 1))
            explainedByWords[first] = (explainedByWords[first] ?: 0f) + score
        }
        val userCandidates = userNgramCache.getUserCandidates(context, 10)
        val confidence = minOf(1f, userNgramCache.observationCount(context) / USER_CONFIDENCE_EVENTS)
        val previous = context.takeLast(2).takeIf { userCandidates.isNotEmpty() && knownWord(it) }
        userCandidates.forEach { (word, userScore) ->
            var score = USER_WEIGHT * confidence * userScore - (explainedByWords[word] ?: 0f)
            // 旧版整句只学到字。不能拿猜出来的词覆盖已经真实选过的词对，也不能给同一份观察算两次分。
            if (score > 0f && previous != null && word !in explainedByWords) {
                userNgramCache.likelySecond(previous, word)?.let { (second, share) ->
                    val pair = word + second
                    if (knownWord(pair)) {
                        // 两步计数可能来自不同句子。保留至少四分之三给首字，推断最多抵半次真实选词。
                        val inferred = minOf(score * share * .25f, USER_WEIGHT / USER_CONFIDENCE_EVENTS * .5f)
                        allCandidates[pair] = (allCandidates[pair] ?: 0f) + inferred
                        score -= inferred
                    }
                }
            }
            if (score > 0f) allCandidates[word] = (allCandidates[word] ?: 0f) + score
        }

        return allCandidates.map { (word, score) ->
            AssociationCandidate(word, score)
        }.sortedByDescending { it.score }
    }
    
    suspend fun saveCache() {
        userNgramCache.save()
    }
    
    fun clearCache() {
        userNgramCache.clear()
    }
    
    fun getCacheSize(): Int = userNgramCache.getCacheSize()
    fun learningData(): PersonalLearningData = userNgramCache.snapshot()
    suspend fun importLearningData(data: PersonalLearningData, merge: Boolean = false) = userNgramCache.importData(data, merge)
    
    fun isInitialized(): Boolean = isInitialized

    /** 已经读进来的整词接续表（导入文字切词也用它，不再读一遍）。 */
    internal fun wordTable(): WordContinuationTable? = wordTable
    internal fun baseWordLookup(): ((String) -> Boolean)? = baseModel?.let { it::hasTwoCharacterContext }
}
