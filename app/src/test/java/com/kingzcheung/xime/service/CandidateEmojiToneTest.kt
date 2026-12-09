package com.kingzcheung.xime.service

import com.kingzcheung.xime.data.EmojiSkinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 候选里的表情长按换肤色（12-07）：卡片列出的肤色，和上屏时把原表情换成选的那个。 */
class CandidateEmojiToneTest {
    @Test fun handEmojiOffersItsFiveTonesAfterTheYellowOne() {
        val tones = EmojiSkinTone.variants("👍")
        assertEquals(listOf("👍", "👍🏻", "👍🏼", "👍🏽", "👍🏾", "👍🏿"), tones)
        // 文字样式的基字符：去掉 FE0F 换成肤色（✌️ → ✌🏽）。
        assertEquals("✌🏽", EmojiSkinTone.variants("✌️")[3])
    }

    @Test fun facesAndObjectsHaveNoTones() {
        for (emoji in listOf("😄", "❤️", "⭐", "🌞", "👨‍👩‍👧")) assertTrue(emoji, EmojiSkinTone.variants(emoji).isEmpty())
    }

    @Test fun theCommittedEmojiBecomesThePickedTone() {
        assertEquals("👍🏽", emojiToned("👍", "👍", "👍🏽"))
        // 表情只占前一段编码：后面接着选的字一起上屏，换的是那个表情。
        assertEquals("👍🏽好的", emojiToned("👍好的", "👍", "👍🏽"))
        assertEquals("👍👍🏿", emojiToned("👍👍", "👍", "👍🏿"))
        assertNull(emojiToned("好的", "👍", "👍🏽"))
        assertNull(emojiToned("👍", "", "👍🏽"))
    }
}
