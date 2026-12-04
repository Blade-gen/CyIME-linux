package com.kingzcheung.xime.clipboard

/**
 * How a clipboard record reaches the app being typed in. Fixed records hold accounts, passwords
 * and addresses, records in a group are the user's 收藏 like fixed ones (user 12-01: nothing else may
 * read them), and passwords kept by 「记录密码等敏感内容」 are passwords: all are committed as
 * sensitive text, so no plugin commit event, no prediction context and no input learning ever sees
 * them. Everything else is an ordinary paste.
 */
internal enum class ClipboardPasteMode { PRIVATE, PASTE }

internal val ClipboardItem.isKept: Boolean get() = isPinned || grouped || isQuickSend

internal fun clipboardPasteMode(text: String, pinned: List<ClipboardItem>,
    history: List<ClipboardItem> = emptyList()): ClipboardPasteMode {
    // 两个 Room 订阅可能先后更新，其中任何一个已标为收藏就按隐私粘贴。
    val privatePaste = pinned.any { it.text == text } ||
        history.any { (it.isKept || it.sensitive) && it.text == text }
    return if (privatePaste) ClipboardPasteMode.PRIVATE else ClipboardPasteMode.PASTE
}
