package com.kingzcheung.xime.ui.keyboard

import android.content.Context
import com.kingzcheung.xime.data.RecentUsageStore
import com.kingzcheung.xime.keyboard.PressMenuOptions
import com.kingzcheung.xime.keyboard.ToolbarPressMenu
import com.kingzcheung.xime.settings.InputMode
import com.kingzcheung.xime.settings.InputModes
import com.kingzcheung.xime.settings.InputProfileSelection
import com.kingzcheung.xime.settings.LayoutMenuPreferences
import com.kingzcheung.xime.settings.LetterLayouts
import com.kingzcheung.xime.settings.SchemaInfo
import com.kingzcheung.xime.settings.SettingsPreferences

/**
 * 工具栏按钮长按出的快捷选项（12-07，他的目的：长按不冲突地多一层用处）。
 *
 * 和「翻译」一样：按住到长按时间弹出列表，不松手滑到一项再松手就选它，没进列表就松手什么都不选；点按不变。
 * 最后一格都是「设置」，和菜单格子里长按进这一项的设置一样。手指不动按满两秒照旧进拖动排序（见 [toolbarPressMenu]）。
 * 只放不改核心行为的选项：剪贴板（粘贴）不加；语音只有「设置」。
 */
internal object ToolbarQuickMenus {
    /** 「设置」这一格的选项名；不会和布局 id、表情撞上。 */
    const val SETTINGS = "@settings"
    const val SETTINGS_LABEL = "设置"
    /** 表情长按列出最近用过的几个。 */
    const val RECENT_EMOJI_COUNT = 6

    class Entry(val id: String, val label: String, val pick: () -> Unit)

    /**
     * 一组选项（[load] 长按时才取，null 表示没有自己的选项）加上「设置」；
     * 两样都没有时 null（这个按钮照旧只能点）。
     */
    fun menu(title: String, openSettings: (() -> Unit)?, load: (suspend () -> Pair<List<Entry>, String?>)? = null): ToolbarPressMenu? {
        if (openSettings == null && load == null) return null
        var picks: Map<String, () -> Unit> = emptyMap()
        return ToolbarPressMenu(
            load = {
                val (entries, selected) = load?.invoke() ?: (emptyList<Entry>() to null)
                val all = entries + listOfNotNull(openSettings?.let { Entry(SETTINGS, SETTINGS_LABEL, it) })
                picks = all.associate { it.id to it.pick }
                options(title, all, selected)
            },
            onChoose = { _, option -> picks[option]?.invoke() },
        )
    }

    internal fun options(title: String, entries: List<Entry>, selected: String?): PressMenuOptions? =
        entries.takeIf { it.isNotEmpty() }?.let { all ->
            PressMenuOptions("toolbar", title, all.map { it.id }, selected, all.associate { it.id to it.label })
        }

    /**
     * 「输入方式」长按：换布局（26 键、14 键、九键……），和输入方式面板布局一行同一份、同一顺序、同样藏掉隐藏的。
     * 只列换过去还是当前方案的布局（面板里标灰、点了会换方案的不列，免得长按一下方案被换掉）。
     */
    fun layoutEntries(context: Context, schemas: List<SchemaInfo>, currentSchemaId: String, isAsciiMode: Boolean,
        switch: (String) -> Unit): Pair<List<Entry>, String?> {
        val all = InputModes.available(schemas).filter { it.profile.mode == InputMode.KEYBOARD }
        val selectedId = InputModes.selectedId(currentSchemaId, isAsciiMode)
        val current = all.firstOrNull { it.schemaId == selectedId } ?: return emptyList<Entry>() to null
        val pool = InputModes.ordered(context, all)
        val entries = pool.filter { it.profile.mode == InputMode.KEYBOARD && it.profile.language == current.profile.language }
        val menu = LayoutMenuPreferences.read(SettingsPreferences.getPrefsPublic(context), current.profile.language)
        val layouts = menu.shown(menu.ordered(InputProfileSelection.layoutRow(entries, pool)))
        val switchable = schemas.map { it.schemaId }.toSet()
        return layouts.mapNotNull { layout ->
            val target = InputProfileSelection.switchLayout(entries, current, layout.id, pool)
                ?.takeIf { it.keepsScheme && it.entry.schemaId in switchable } ?: return@mapNotNull null
            Entry(layout.id, layout.displayName) {
                LetterLayouts.selectFor(context, target.entry, layout.id)
                switch(target.entry.schemaId)
            }
        } to current.profile.layout.id
    }

    /** 「表情」长按：最近用过的几个，松手就输入，并照样记进「最近使用」。 */
    fun recentEmojiEntries(context: Context, commit: (String) -> Unit): List<Entry> =
        RecentUsageStore.get(context, RecentUsageStore.KEY_RECENT_EMOJIS).take(RECENT_EMOJI_COUNT).map { emoji ->
            Entry(emoji, emoji) {
                commit(emoji)
                RecentUsageStore.record(context, RecentUsageStore.KEY_RECENT_EMOJIS, emoji)
            }
        }
}
