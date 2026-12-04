package com.kingzcheung.xime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Test

/** 「候选栏显示刚复制的内容」：关掉后候选栏不放刚复制的，验证码照旧。 */
class ClipboardBarSuggestionTest {
    private val sms = ClipboardItem(text = "123456", timestamp = 1_000)
    private val copied = listOf(
        ClipboardItem(text = "刚复制的", timestamp = 2_000),
        ClipboardItem(text = "早就复制的", timestamp = 10),
        ClipboardItem(text = "贴过了", timestamp = 2_000, consumed = true),
        ClipboardItem(text = "123456", timestamp = 2_000),
    )

    @Test fun onShowsTheCodeThenFreshUnusedCopies() {
        assertEquals(listOf("123456", "刚复制的"), recentBarItems(sms, copied, cutoff = 500, includeCopied = true).map { it.text })
    }

    @Test fun offKeepsOnlyTheCode() {
        assertEquals(listOf("123456"), recentBarItems(sms, copied, cutoff = 500, includeCopied = false).map { it.text })
        assertEquals(emptyList<String>(), recentBarItems(null, copied, cutoff = 500, includeCopied = false).map { it.text })
    }

    @Test fun newlySavedRecordsCannotOfferTheirTextLinksOrNumbers() {
        val ordinary = ClipboardItem(text = "工作群发来的链接 https://example.com/ok", timestamp = 1_500)
        val masked = ClipboardItem(text = "普通敏感记录", timestamp = 1_400, sensitive = true)
        val items = listOf(
            ClipboardItem(text = "固定项 13800138000", timestamp = 2_000, isPinned = true),
            ClipboardItem(text = "分组 https://example.com/kept", timestamp = 1_900, grouped = true),
            ClipboardItem(text = "旧版快捷发送", timestamp = 1_800, isQuickSend = true),
            ClipboardItem(text = "固定的密码", timestamp = 1_700, sensitive = true, isPinned = true),
            ordinary, masked
        )
        val visible = recentBarItems(sms, items, cutoff = 500, includeCopied = true)
        assertEquals(listOf(sms, ordinary, masked), visible)
        val choices = ClipboardLinkChoices.expandItems(visible)
        assertEquals(listOf("https://example.com/ok", sms.text, ordinary.text, ClipboardLinkChoices.SENSITIVE_MASK),
            choices.map { ClipboardLinkChoices.shownText(visible, it) })
    }
}
