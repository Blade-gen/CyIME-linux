package com.kingzcheung.xime.association

import android.content.Context
import android.util.Log
import java.io.DataInputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException

/** 打字和导入共用独立词的判定。联想表的接续可能只是长词的后半截，如「动中心」。 */
internal class LearningLexicon(
    private val table: WordContinuationTable? = null,
    private val basePair: ((String) -> Boolean)? = null,
    private val dictionary: IntArray = IntArray(0),
    val domain: DomainContinuations? = null,
) {
    fun inDictionary(word: String): Boolean {
        if (word.length != 2 || word[0] !in '一'..'鿿' || word[1] !in '一'..'鿿') return false
        return dictionary.binarySearch(((word[0] - '一') shl 16) or word[1].code) >= 0
    }

    fun knows(word: String): Boolean = word.length in 2..WordContinuationTable.MAX_CONTEXT_LENGTH &&
        (inDictionary(word) || (word.length == 2 && basePair?.invoke(word) == true) ||
            table?.hasContext(word) == true || domain?.knows(word) == true)

    companion object {
        const val DICTIONARY = "association/han-words-2-v1.bin"

        fun readDictionary(stream: InputStream): IntArray = DataInputStream(stream.buffered()).use { input ->
            val size = input.readInt()
            require(size in 1 until 1_000_000)
            IntArray(size) { input.readInt() }
        }

        fun load(context: Context, table: WordContinuationTable?, basePair: ((String) -> Boolean)?): LearningLexicon {
            val dictionary = try {
                readDictionary(context.assets.open(DICTIONARY))
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                Log.e("LearningLexicon", "Learning dictionary failed to load", error)
                IntArray(0)
            }
            val domain = try {
                context.assets.open(DomainContinuations.ASSET).reader(Charsets.UTF_8).use(DomainContinuations::read)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                Log.e("LearningLexicon", "Domain continuations failed to load", error)
                null
            }
            return LearningLexicon(table, basePair, dictionary, domain)
        }
    }
}
