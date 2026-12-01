package com.kingzcheung.xime.ui.keyboard

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import com.kingzcheung.xime.keyboard.LetterKeyRect
import com.kingzcheung.xime.keyboard.SpellingKeyGeometry
import com.kingzcheung.xime.keyboard.encodeLetterNeighbors

/** Main-thread layout collector. Only immutable encoded maps cross into the input queue. */
class LetterGeometry(private val publish: (String) -> Unit, private val spelling: SpellingKeyGeometry? = null) {
    private val keys = mutableMapOf<Char, LetterKeyRect>()
    private val spellingKeys = mutableMapOf<Char, LetterKeyRect>()
    fun place(text: String, rect: Rect) {
        if (spelling != null) {
            val code = spelling.code(text) ?: return
            val measured = LetterKeyRect(rect.left, rect.top, rect.width, rect.height)
            if (spellingKeys.put(code, measured) != measured) publish(spelling.encode(spellingKeys))
            return
        }
        val key = text.lowercase().singleOrNull()?.takeIf { it in 'a'..'z' } ?: return
        val measured = LetterKeyRect(rect.left, rect.top, rect.width, rect.height)
        if (keys.put(key, measured) != measured) publish(encodeLetterNeighbors(keys))
    }

    /** 当前各字母键的根坐标矩形（滑行识别用）。 */
    fun snapshot(): Map<Char, LetterKeyRect> = keys.toMap()
}

val LocalLetterGeometry = staticCompositionLocalOf<LetterGeometry?> { null }
