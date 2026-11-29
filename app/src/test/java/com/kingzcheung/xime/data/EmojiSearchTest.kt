package com.kingzcheung.xime.data

import com.kingzcheung.xime.clipboard.ClipboardLiveQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiSearchTest {
    // A stand-in for ICU pinyin, enough for these characters.
    private val initials = mapOf('开' to 'k', '心' to 'x', '可' to 'k', '惜' to 'x', '猫' to 'm', '咪' to 'm',
        '爱' to 'a', '笑' to 'x', '哭' to 'k', '国' to 'g', '中' to 'z')
    private val names = mapOf(0x1F604 to "SMILING FACE WITH OPEN MOUTH AND SMILING EYES", 0x1F60A to "SMILING FACE WITH SMILING EYES",
        0x1F431 to "CAT FACE", 0x1F408 to "CAT", 0x2764 to "HEAVY BLACK HEART", 0x1F602 to "FACE WITH TEARS OF JOY",
        0x1F469 to "WOMAN", 0x1F4BB to "PERSONAL COMPUTER")
    private val panel = listOf("😄", "😊", "😂", "🐱", "🐈", "❤️", "👩‍💻", "🇨🇳")
    private val table = sequenceOf(
        "开心\t开心 😄 😊",
        "可惜\t可惜 😔",          // not drawn by the panel: left out, and the line with it
        "猫\t猫 🐈 🐱",
        "猫咪\t猫咪 🐱",
        "爱心\t爱心 ❤",          // the table has no variation selector, the panel has
        "笑哭\t笑哭 😂",
        "中国\t中国 🇨🇳",
        "坏行",
    )
    private val index = EmojiSearchIndex.build(table, panel, initials::get) { names[it] }

    private fun find(text: String, composing: String = "", t9: Boolean = false) =
        index.search(ClipboardLiveQuery(text, composing, t9))

    @Test fun chineseWordFindsItsEmojiInPanelOrder() {
        assertEquals(listOf("😄", "😊"), find("开心"))
        assertEquals(listOf("🐱", "🐈"), find("猫"))
    }

    @Test fun variationSelectorDoesNotSplitAnEmoji() {
        assertEquals(listOf("❤️"), find("爱心"))
    }

    @Test fun lettersMatchPinyinInitialsAndEnglishNames() {
        assertEquals("😄", find("kx").first())
        assertEquals(listOf("🐈", "🐱"), find("cat"))
        assertTrue(find("heart").contains("❤️"))
        assertTrue(find("computer").contains("👩‍💻"))
    }

    @Test fun compositionIsMatchedByItsInitialsLikeClipboardSearch() {
        assertEquals(listOf("😄", "😊"), find("", "kai'xin"))
        assertEquals("🐱", find("", "mao'mi").first())
        assertEquals("😂", find("笑", "ku").first())
    }

    @Test fun theCompositionsFirstCandidateLeadsItsInitials() {
        // 笑哭 shares no initials with mao, but its candidate word is found first, then the initials.
        val found = index.search(ClipboardLiveQuery("", "xiao'ku"), candidate = "笑哭")
        assertEquals("😂", found.first())
        // A candidate with no emoji of its own: the initials still find what they find.
        assertEquals(listOf("😄", "😊"), index.search(ClipboardLiveQuery("", "kai'xin"), candidate = "凯欣"))
    }

    @Test fun nineKeyCompositionIsMatchedByItsKeys() {
        // 开心 = k x = 5 9; 笑哭 = x k = 9 5.
        assertEquals(listOf("😄", "😊"), find("", "kx", t9 = true).take(2))
        assertTrue(find("", "xk", t9 = true).contains("😂"))
    }

    @Test fun wholeWordRanksBeforeLongerWords() {
        assertEquals(listOf("🐱", "🐈"), find("猫").take(2))
        assertEquals(listOf("🐱"), find("猫咪"))
    }

    @Test fun blankQueryAndUnknownWordFindNothing() {
        assertTrue(find("  ").isEmpty())
        assertTrue(find("可惜").isEmpty())
        assertTrue(find("zzzz").isEmpty())
    }

    @Test fun flagsAndJoinersHaveNoEnglishNoise() {
        assertNull(EmojiSearchIndex.englishName("🇨🇳") { names[it] })
        assertEquals("woman personal computer", EmojiSearchIndex.englishName("👩‍💻") { names[it] })
        assertEquals(listOf("🇨🇳"), find("中国"))
    }
}
