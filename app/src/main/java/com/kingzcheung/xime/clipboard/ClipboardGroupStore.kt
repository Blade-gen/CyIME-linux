package com.kingzcheung.xime.clipboard

import android.content.Context
import com.kingzcheung.xime.clipboard.db.ClipboardDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The user's clipboard groups, kept in the board preferences next to the image pins. Like the
 * clipboard records themselves they stay on this device: not in backups, not sent by clipboard sync
 * (which only ever carries the current copy's text).
 */
class ClipboardGroupStore private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("clipboard_board", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<ClipboardGroupState> = _state.asStateFlow()

    /** Group chosen when 新增固定内容 was pressed on a group's tab; the new record goes into it. */
    @Volatile private var addTarget: Pair<String, Long>? = null
    /** Tab the board was on when it closed for the add / edit form; the board reopens on it. */
    @Volatile private var returnTab: Pair<String, Long>? = null
    /**
     * The keyboard opened the 剪贴板分组 page: "" from 管理分组, or the key of the record whose 分组 menu
     * offered 新建分组 (the group made there takes that record). The page takes it once when it opens.
     */
    @Volatile private var keyboardEntry: Pair<String, Long>? = null

    private fun read(): ClipboardGroupState {
        val groups = ClipboardGroupCodec.decodeGroups(prefs.getString(KEY_GROUPS, null))
        return ClipboardGroupState(groups,
            ClipboardGroupCodec.decodeMembers(prefs.getStringSet(KEY_MEMBERS, null), groups),
            ClipboardGroupCodec.decodeHidden(prefs.getStringSet(KEY_HIDDEN, null)),
            prefs.getString(KEY_TAB_ORDER, null)?.lines().orEmpty(),
            ClipboardGroupCodec.decodeRecordOrder(prefs.getString(KEY_RECORD_ORDER, null), groups))
    }

    /** [logLeft]: false when keys only follow records to new ids (nothing left a group). */
    @Synchronized private fun update(logLeft: Boolean = true, change: (ClipboardGroupState) -> ClipboardGroupState) {
        val previous = _state.value
        val next = change(previous)
        if (next == previous) return
        val editor = prefs.edit()
        if (next.groups != previous.groups) editor.putString(KEY_GROUPS, ClipboardGroupCodec.encodeGroups(next.groups))
        if (next.members != previous.members) {
            editor.putStringSet(KEY_MEMBERS, ClipboardGroupCodec.encodeMembers(next.members))
            // Written with the membership, so the clipboard learns of it even when it was not running (settings page).
            val left = previous.members.keys - next.members.keys
            if (logLeft && left.isNotEmpty()) editor.putStringSet(KEY_LEFT, leftKeys() + left)
        }
        if (next.hidden != previous.hidden) editor.putStringSet(KEY_HIDDEN, next.hidden.mapTo(mutableSetOf()) { it.name })
        if (next.tabOrder != previous.tabOrder) editor.putString(KEY_TAB_ORDER, next.tabOrder.joinToString("\n"))
        if (next.recordOrder != previous.recordOrder) editor.putString(KEY_RECORD_ORDER, ClipboardGroupCodec.encodeRecordOrder(next.recordOrder))
        editor.apply()
        _state.value = next
    }

    /**
     * Null when the group was added; otherwise why the name cannot be used. [records] go into the new
     * group (the record whose 分组 menu led here).
     */
    @Synchronized fun add(name: String, records: Collection<String> = emptyList()): String? {
        val groups = _state.value.groups
        clipboardGroupNameError(name, groups)?.let { return it }
        var id = "g" + System.currentTimeMillis().toString(36)
        while (groups.any { it.id == id }) id += "x"
        update { it.withGroup(ClipboardGroup(id, cleanClipboardGroupName(name))).let { state ->
            if (records.isEmpty()) state else state.assigned(records, id)
        } }
        return null
    }

    /** Null when renamed; otherwise why the name cannot be used. */
    @Synchronized fun rename(id: String, name: String): String? {
        clipboardGroupNameError(name, _state.value.groups, renaming = id)?.let { return it }
        update { it.renamed(id, cleanClipboardGroupName(name)) }
        return null
    }

    fun delete(id: String) = update { it.withoutGroup(id) }

    /** The group called [name], made (last in the tab row) when there is none; null when the name cannot be used. */
    @Synchronized fun idForName(name: String): String? {
        val clean = cleanClipboardGroupName(name)
        _state.value.groups.firstOrNull { it.name == clean }?.let { return it.id }
        if (add(clean) != null) return null
        return _state.value.groups.firstOrNull { it.name == clean }?.id
    }

    /** Null [groupId] takes the records out of their group. */
    fun assign(keys: Collection<String>, groupId: String?) {
        if (keys.isNotEmpty()) update { it.assigned(keys, groupId) }
    }

    /** 只对「新增到收藏」执行固定，不改变手动分组、改名或导入的记录。 */
    internal suspend fun addText(dao: ClipboardDao, groupId: String, text: String, code: String, now: Long, searchKey: String) {
        val group = state.value.groups.firstOrNull { it.id == groupId }
        if (group == null) {
            // The group disappeared while saving. Keep the text in the fixed section.
            dao.addPinned(text, code, now, searchKey)
            return
        }
        val id = dao.addToGroup(text, code, now, searchKey, pin = group.name == "收藏")
        assign(listOf("text:$id"), group.id)
    }

    /**
     * After 收藏 were put back from the saved copy ([ClipboardKeptJournal]): group keys follow records that
     * got a new id, and a record that lost its membership goes back into its group, or into a group of the
     * same name when the group itself is gone (these preferences were lost). [wanted]: record key → (group id, name).
     */
    @Synchronized fun restoreKept(moved: Map<String, String>, wanted: Map<String, Pair<String, String?>>) {
        update(logLeft = false) { it.remapped(moved) }
        for ((key, target) in wanted) {
            val state = _state.value
            if (state.members[key] != null) continue
            val (groupId, name) = target
            val id = groupId.takeIf { id -> state.groups.any { it.id == id } } ?: name?.let { idForName(it) } ?: continue
            update { it.assigned(listOf(key), id) }
        }
    }

    /**
     * Record keys the user took out of a group, or whose group was deleted, not yet handled by the
     * clipboard (it takes their group mark off and lets the saved 收藏 copy drop them, see [forgetLeft]).
     */
    fun leftKeys(): Set<String> = prefs.getStringSet(KEY_LEFT, null).orEmpty().toSet()

    /** [keys] were handled; ones that left again since stay. */
    @Synchronized fun forgetLeft(keys: Set<String>) {
        if (keys.isEmpty()) return
        val rest = leftKeys() - keys
        prefs.edit().apply { if (rest.isEmpty()) remove(KEY_LEFT) else putStringSet(KEY_LEFT, rest) }.commit()
    }

    fun setHidden(filter: ClipboardFilter, hide: Boolean) = update { it.withHidden(filter, hide) }

    fun setTabOrder(keys: List<String>) = update { it.reordered(keys) }

    /** The order the user dragged group [groupId]'s records to on the board. */
    fun setRecordOrder(groupId: String, keys: List<String>) = update { it.withRecordOrder(groupId, keys) }

    fun setAddTarget(groupId: String?) {
        addTarget = groupId?.let { it to System.currentTimeMillis() }
    }

    /** The group for the record just added, once; a target left by an abandoned form expires. */
    fun takeAddTarget(): String? {
        val target = addTarget
        addTarget = null
        return target?.takeIf { (id, at) ->
            System.currentTimeMillis() - at < FORM_LIFETIME_MS && _state.value.groups.any { it.id == id }
        }?.first
    }

    /** The group the add form will put its record into (for the form's title), without taking it. */
    fun addTargetGroup(): ClipboardGroup? = addTarget?.takeIf { System.currentTimeMillis() - it.second < FORM_LIFETIME_MS }
        ?.let { (id, _) -> _state.value.groups.firstOrNull { it.id == id } }

    /** [recordKey]: the record whose 分组 menu opened the page; null from 管理分组. */
    fun setKeyboardEntry(recordKey: String?) {
        keyboardEntry = recordKey.orEmpty() to System.currentTimeMillis()
    }

    /** Null when the page was not opened from the keyboard just now; "" from 管理分组; else the record's key. */
    fun takeKeyboardEntry(): String? {
        val entry = keyboardEntry
        keyboardEntry = null
        return entry?.takeIf { System.currentTimeMillis() - it.second < KEYBOARD_ENTRY_MS }?.first
    }

    /** 工具栏「常用语」：这次打开剪贴板落在排在最前的分组上；没有分组时照常是「全部」。 */
    fun openFirstGroup() {
        clipboardTabs(state.value).firstOrNull { it is ClipboardTab.Group }?.let { setReturnTab(it.key) }
    }

    fun setReturnTab(key: String) {
        returnTab = key to System.currentTimeMillis()
    }

    fun takeReturnTab(): String? {
        val tab = returnTab
        returnTab = null
        return tab?.takeIf { System.currentTimeMillis() - it.second < FORM_LIFETIME_MS }?.first
    }

    companion object {
        private const val KEY_GROUPS = "groups"
        private const val KEY_MEMBERS = "group_members"
        private const val KEY_HIDDEN = "hidden_categories"
        private const val KEY_TAB_ORDER = "tab_order"
        private const val KEY_RECORD_ORDER = "group_record_order"
        /** Record keys that left a group and are not handled yet; see [leftKeys]. */
        private const val KEY_LEFT = "group_left"
        private const val FORM_LIFETIME_MS = 10 * 60_000L
        /** Settings opens at once; an entry the page never took (it failed to open) must not stick. */
        private const val KEYBOARD_ENTRY_MS = 60_000L

        @Volatile private var instance: ClipboardGroupStore? = null

        fun getInstance(context: Context): ClipboardGroupStore = instance ?: synchronized(this) {
            instance ?: ClipboardGroupStore(context.applicationContext).also { instance = it }
        }
    }
}
