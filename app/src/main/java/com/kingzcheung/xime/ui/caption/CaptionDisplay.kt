package com.kingzcheung.xime.ui.caption

/**
 * How the caption page lays out the words, chosen in 「更多 → 显示」 and remembered (user 2026-11-30:
 * the layout must not follow the screen turning; landscape lanes left a tablet nearly empty).
 * Turning the screen only reflows the chosen layout.
 */
enum class CaptionDisplay(val key: String, val label: String, val hint: String) {
    /** Full-width running text; a name appears only when the speaker changes. */
    CONTINUOUS("continuous", "连续字幕", "整屏大字，换人时标名字"),
    /** One bubble per message, like a chat. */
    CHAT("chat", "分人对话", "像聊天记录，一人一条"),
    /** One single-line lane per speaker on a time axis (who talked over whom). */
    TIMELINE("timeline", "时间轴", "每人一行，看谁同时说话");

    companion object {
        val DEFAULT = CONTINUOUS
        fun fromKey(key: String?): CaptionDisplay = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
