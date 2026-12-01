package com.kingzcheung.xime.data

import com.kingzcheung.xime.clipboard.ClipboardLiveQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 表情缺失门禁（12-01：「🌚 找不到」「表情也有缺失」）：Unicode 最新一版（tools/emoji/emoji-test-18.0.txt）的表情，
 * 原色的都在面板里，单一肤色的都能长按选到，每个面板表情都能用中文词搜到。
 * 两个人不同肤色的组合（🧑🏻‍🤝‍🧑🏿，380 个）面板只给同一肤色，不在这里查。
 */
class EmojiCoverageTest {
    private fun plain(text: String) = EmojiSearchIndex.normalize(text)
    private fun toned(text: String) = text.codePoints().anyMatch { it in 0x1F3FB..0x1F3FF }
    private val unicode = File("../tools/emoji/emoji-test-18.0.txt").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line -> line.substringBefore('\t').split(' ').joinToString("") { String(Character.toChars(it.toInt(16))) } }
    private val panel = EmojiData.categories.flatMap { it.emojis }

    @Test fun everyEmojiIsInThePanel() {
        val have = panel.map(::plain).toSet()
        val missing = unicode.filterNot(::toned).filter { plain(it) !in have }
        assertEquals("面板缺：$missing", emptyList<String>(), missing)
        listOf("🌚", "⚾", "➕", "🫫", "🫹").forEach { assertTrue(it, plain(it) in have) }
    }

    @Test fun everySingleSkinToneIsOnLongPress() {
        val reachable = panel.flatMap { EmojiSkinTone.variants(it) }.map(::plain).toSet()
        val missing = unicode.filter { toned(it) }
            .filter { emoji -> emoji.codePoints().filter { it in 0x1F3FB..0x1F3FF }.distinct().count() == 1L }
            .filter { plain(it) !in reachable }
        assertEquals("长按选不到：$missing", emptyList<String>(), missing)
    }

    @Test fun everyPanelEmojiHasAChineseSearchWord() {
        val lines = File("build/generated/chinese-assets/rime_ice/opencc/emoji.txt").readLines() +
            File("src/main/assets/${EmojiSearch.CLDR_ASSET}").readLines()
        val index = EmojiSearchIndex.build(lines.asSequence(), panel, { null }) { null }
        // 🌚：雾凇表只有「新月」「朔月」；CLDR 给「月亮」，常用叫法「黑脸」。
        assertTrue(index.search(ClipboardLiveQuery("黑脸", "", false)).contains("🌚"))
        assertTrue(index.search(ClipboardLiveQuery("月亮", "", false)).contains("🌚"))
        val words = HashSet<String>()
        lines.forEach { line -> if ('\t' in line) line.substringAfter('\t').split(' ').drop(1).forEach { words += plain(it) } }
        val missing = panel.filter { plain(it) !in words }.distinct()
        assertEquals("搜不到中文词：$missing", emptyList<String>(), missing)
    }
}
