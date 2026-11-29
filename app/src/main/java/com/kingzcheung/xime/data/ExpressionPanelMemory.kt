package com.kingzcheung.xime.data

import android.content.Context

/**
 * 表情面板上次看到哪：Emoji 还是颜文字，各自停在哪个分类。下次打开回到那里（11-29：默认页改成上一次浏览，
 * 不用再纠结停在常用还是默认）。存分类的名字而不是序号，插件装上、卸掉后序号会变；找不到那个分类时照旧
 * （有最近记录停「最近」，没有就第一个分类）。只是界面位置，无痕时也记。
 */
object ExpressionPanelMemory {
    internal const val PREFS_NAME = "recent_usage"
    internal const val KEY_MODE = "expression_last_mode"
    internal const val KEY_EMOJI_PAGE = "emoji_last_page"
    internal const val KEY_KAOMOJI_PAGE = "kaomoji_last_page"
    private const val MODE_KAOMOJI = "kaomoji"

    /** 颜文字的「最近」页。 */
    const val KAOMOJI_RECENT = "最近"

    /** 表情面板一页的名字：内置分类用名字，插件分类带上插件 id（两个插件可能有同名分类）。 */
    fun emojiPageKey(category: EmojiCategory): String =
        if (category.isPlugin) "plugin:${category.pluginId}:${category.name}" else category.name

    /** [keys] 里上次那一页的位置；没记过或那一页已经没有时为 null。 */
    fun indexOf(keys: List<String>, saved: String?): Int? =
        saved?.let { keys.indexOf(it) }?.takeIf { it >= 0 }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun kaomojiMode(context: Context): Boolean = prefs(context).getString(KEY_MODE, null) == MODE_KAOMOJI

    fun setKaomojiMode(context: Context, kaomoji: Boolean) {
        prefs(context).edit().putString(KEY_MODE, if (kaomoji) MODE_KAOMOJI else "emoji").apply()
    }

    fun emojiPage(context: Context): String? = prefs(context).getString(KEY_EMOJI_PAGE, null)

    fun setEmojiPage(context: Context, key: String) {
        if (emojiPage(context) != key) prefs(context).edit().putString(KEY_EMOJI_PAGE, key).apply()
    }

    fun kaomojiPage(context: Context): String? = prefs(context).getString(KEY_KAOMOJI_PAGE, null)

    fun setKaomojiPage(context: Context, key: String) {
        if (kaomojiPage(context) != key) prefs(context).edit().putString(KEY_KAOMOJI_PAGE, key).apply()
    }
}
