package com.kingzcheung.xime.service

/**
 * 编码显示在输入框时，有的宿主在输入框从空变成有字的那一下换了输入框（把字交给另一个框，或换了框属性重启），
 * 框架把我们写的编码定格成普通字母留在框里，CyIME 当成换了输入框把拼音清空。
 * 12-07 群友录屏（红米 K70 Pro，澎湃 OS 4.0.2，小鹤双拼，编码显示在输入框）：桌面「添加小部件」搜索框打第一个键后
 * 候选栏马上回到工具栏，框里留下没下划线的 k，接着打的键从头另起一段编码，打 kd 成了「kkai」。系统设置的搜索框不会。
 * 旧框结束前记下编码和按过的键；同一个应用、一秒内、新框光标前正好是这段编码（后面没字）时，把它重新标成组合区，
 * 按过的键重新送进引擎，接着打。
 */
internal data class InlineHandoff(
    val packageName: String,
    /** 写在输入框里的编码（拼音显示）。 */
    val code: String,
    /** 引擎收到的按键（小鹤双拼 kd，不是显示的 kuai'di）。 */
    val keys: String,
    val schemaId: String,
    val at: Long,
)

internal const val INLINE_HANDOFF_WINDOW_MS = 1000L

/** 只接字母键打出来的编码：数字、符号、日语读音、已选了词的半截都不接，免得重送按键时打出别的东西。 */
internal fun inlineHandoffKeys(keys: String, code: String): String? =
    keys.takeIf {
        it.isNotEmpty() && it.all { c -> c in 'a'..'z' || c == '\'' } &&
            code.isNotEmpty() && code.all { c -> c in 'a'..'z' || c == '\'' || c == ' ' }
    }

/**
 * 新输入框里宿主带过来的编码在哪。同一个应用、[INLINE_HANDOFF_WINDOW_MS] 内、光标折叠、光标前以编码结尾、光标后没有字才算；
 * 否则返回 null，不碰任何文字。
 */
internal fun inlineHandoffRegion(
    handoff: InlineHandoff?, packageName: String?, schemaId: String, now: Long,
    selStart: Int, selEnd: Int, before: CharSequence?, after: CharSequence?,
): DetachedComposition? {
    if (handoff == null || packageName.isNullOrEmpty() || packageName != handoff.packageName || schemaId != handoff.schemaId) return null
    if (now - handoff.at !in 0..INLINE_HANDOFF_WINDOW_MS) return null
    val code = handoff.code
    if (selStart < code.length || selStart != selEnd || before == null || after == null || after.isNotEmpty()) return null
    if (!before.endsWith(code)) return null
    return DetachedComposition(selStart - code.length, selStart)
}
