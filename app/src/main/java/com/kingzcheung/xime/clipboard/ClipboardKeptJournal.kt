package com.kingzcheung.xime.clipboard

import com.kingzcheung.xime.clipboard.db.ClipboardDao
import com.kingzcheung.xime.clipboard.db.ClipboardEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 一条收藏：固定的文字记录，或放进分组的文字记录（用户 12-01：「收藏永久保存」，更新后被清空过一次）。
 * [groupId] / [groupName]：所在分组；分组设置文件丢了时按名字放回同名分组。
 */
internal data class KeptRecord(
    val id: Long,
    val text: String,
    val code: String = "",
    val timestamp: Long = 0,
    val pinned: Boolean = false,
    val groupId: String? = null,
    val groupName: String? = null,
    val sensitive: Boolean = false,
)

/**
 * 收藏的第二份：数据库之外，在 filesDir/clipboard_kept 里另存一份所有固定和分组的文字记录。
 * 数据库被清空、重建、降级、损坏，或者哪段代码把收藏误删、误取消固定，下次启动都按这份放回去。
 *
 * 规则只有一条：这份里的记录只因为用户自己的操作才拿掉（删除、取消固定、移出分组、删分组）。
 * 数据库里少了、标记没了都不算，照样留着，启动时补回。所以它只会比数据库多，不会比数据库少。
 * 和剪贴板数据库一样只在本机：不进系统云备份、不进换机迁移（backup_rules / data_extraction_rules）。
 */
internal class ClipboardKeptJournal(private val dir: File) {
    private val file = File(dir, FILE_NAME)
    private val previous = File(dir, "$FILE_NAME.bak")
    private val pending = File(dir, "$FILE_NAME.tmp")

    /** Null when there is no saved copy at all (first run); a damaged file falls back to the previous one. */
    fun read(): List<KeptRecord>? {
        for (candidate in listOf(file, previous)) {
            if (!candidate.isFile) continue
            runCatching { return KeptRecords.decode(candidate.readText(Charsets.UTF_8)) }
        }
        return null
    }

    /** Written whole to a side file, synced, then swapped in; the last good copy stays as .bak. */
    fun write(records: List<KeptRecord>) {
        check(dir.isDirectory || dir.mkdirs()) { "cannot create ${dir.name}" }
        FileOutputStream(pending).use { out ->
            out.write(KeptRecords.encode(records).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (file.isFile) {
            // Only a readable copy replaces the fallback; a damaged one (cut off mid-write) is dropped.
            if (runCatching { KeptRecords.decode(file.readText(Charsets.UTF_8)) }.isSuccess) {
                previous.delete()
                check(file.renameTo(previous)) { "cannot keep the previous copy" }
            } else file.delete()
        }
        check(pending.renameTo(file)) { "cannot save the kept records" }
    }

    companion object {
        const val DIRECTORY = "clipboard_kept"
        const val FILE_NAME = "kept.json"
    }
}

internal object KeptRecords {
    fun encode(records: List<KeptRecord>): String = JSONArray().apply {
        records.forEach { record ->
            put(JSONObject().apply {
                put("id", record.id)
                put("text", record.text)
                if (record.code.isNotEmpty()) put("code", record.code)
                put("time", record.timestamp)
                if (record.pinned) put("pinned", true)
                record.groupId?.let { put("group", it) }
                record.groupName?.let { put("groupName", it) }
                if (record.sensitive) put("sensitive", true)
            })
        }
    }.toString()

    fun decode(json: String): List<KeptRecord> {
        val array = JSONArray(json)
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            KeptRecord(
                id = item.getLong("id"),
                text = item.getString("text"),
                code = item.optString("code", ""),
                timestamp = item.optLong("time", 0),
                pinned = item.optBoolean("pinned", false),
                groupId = item.optString("group", "").ifEmpty { null },
                groupName = item.optString("groupName", "").ifEmpty { null },
                sensitive = item.optBoolean("sensitive", false),
            )
        }
    }

    /**
     * The saved copy after a sync: what it held, minus records the user [released] (deleted, unfixed,
     * took out of their group), with every record [current]ly kept in the database laid over it (the
     * database wins for the same id: edits, a new code, another group). Never drops anything else.
     */
    fun merge(old: List<KeptRecord>, current: List<KeptRecord>, released: Set<Long>): List<KeptRecord> {
        val currentIds = current.mapTo(HashSet()) { it.id }
        return old.filter { it.id !in released && it.id !in currentIds } + current
    }

    /**
     * A kept database row as saved. A row marked as grouped whose group is not in the group
     * preferences (they were lost) keeps the group it had in the saved copy, so a restore can put
     * it back into a group of that name.
     */
    fun of(entry: ClipboardEntry, groups: ClipboardGroupState, saved: KeptRecord? = null): KeptRecord {
        val group = groups.groupOf("text:${entry.id}")
        val lostGroup = saved?.takeIf { group == null && entry.grouped && it.text == entry.text && it.groupId != null }
        return KeptRecord(entry.id, entry.text, entry.code, entry.timestamp, entry.isPinned,
            group?.id ?: lostGroup?.groupId, group?.name ?: lostGroup?.groupName, entry.sensitive)
    }
}

/** What a restore did: the saved records with the ids they have now, group keys that moved, records put back. */
internal data class KeptRestore(val records: List<KeptRecord>, val moved: Map<String, String>, val repaired: Int)

/**
 * Puts every saved record back where it belongs: a record still in the database gets back a lost fixed
 * mark or group mark; one that is gone is found by its text (ends' whitespace ignored), or written again
 * with its own time and code. Different codes on equal text stay apart, as when fixing.
 */
internal suspend fun restoreKept(dao: ClipboardDao, saved: List<KeptRecord>): KeptRestore {
    val moved = LinkedHashMap<String, String>()
    var repaired = 0
    val records = saved.map { kept ->
        val sameId = dao.findById(kept.id)?.takeIf { it.text == kept.text && !it.isQuickSend }
        val row = sameId
            ?: (if (kept.pinned) dao.findPinnedSameText(kept.text, kept.code) else null)
            ?: dao.findSameText(kept.text)?.takeIf { !(kept.pinned && it.isPinned && it.code != kept.code) }
        val id = if (row == null) {
            repaired++
            dao.insert(ClipboardEntry(text = kept.text, code = kept.code, timestamp = kept.timestamp,
                isPinned = kept.pinned, sensitive = kept.sensitive, grouped = kept.groupId != null))
        } else {
            if (kept.pinned && !row.isPinned) {
                dao.pinWithCode(row.id, kept.code.ifEmpty { row.code })
                repaired++
            }
            if (kept.groupId != null && !row.grouped) {
                dao.markGrouped(listOf(row.id))
                repaired++
            }
            row.id
        }
        if (id != kept.id) moved["text:${kept.id}"] = "text:$id"
        kept.copy(id = id)
    }
    // Two saved records that found the same row are one record now.
    return KeptRestore(records.distinctBy { it.id }, moved, repaired)
}
