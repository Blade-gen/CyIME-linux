package com.kingzcheung.xime.clipboard

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.clipboard.db.ClipboardDao
import com.kingzcheung.xime.clipboard.db.ClipboardDatabase
import com.kingzcheung.xime.clipboard.db.ClipboardEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * 收藏永久保存（用户 12-01：剪贴板里的收藏被一次更新清空）：固定和分组的文字记录另存一份，
 * 数据库被清空、重建、降级或标记丢了，下次启动都放回去；只有用户自己删、取消固定、移出分组才拿掉。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class ClipboardKeptJournalTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val opened = mutableListOf<ClipboardDatabase>()

    private fun memoryDatabase(): ClipboardDao = Room.inMemoryDatabaseBuilder<ClipboardDatabase>(context)
        .setDriver(AndroidSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build().also { opened += it }.clipboardDao()

    private fun fileDatabase(name: String): ClipboardDao = Room.databaseBuilder<ClipboardDatabase>(context, name)
        .setDriver(AndroidSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build().also { opened += it }.clipboardDao()

    @After fun close() = opened.forEach { it.close() }

    private val journalDir get() = File(context.filesDir, ClipboardKeptJournal.DIRECTORY)
    private suspend fun ClipboardDao.all() = observeAll().first()
    private suspend fun ClipboardDao.byText(text: String) = all().single { it.text == text }

    /** What 1.15.108 / 1.15.109 leave behind: a fixed record with a code, a grouped one, a fixed password, history. */
    private suspend fun ClipboardDao.fill109(): Map<String, Long> {
        addPinned("家里地址 某某路 1 号", "dz", 1_000)
        addPinned("示例账号 abc", "", 2_000)
        val grouped = addToGroup("常用回复：收到", "", 3_000)
        upsert("示例密码 Abc-123", 4_000, sensitive = true)
        setClipboardPinned(findSameText("示例密码 Abc-123")!!.id, true)
        (1L..20L).forEach { upsert("历史 $it", 10_000 + it) }
        return mapOf("group" to grouped)
    }

    private val groups = ClipboardGroupState(listOf(ClipboardGroup("g1", "收藏")))

    private suspend fun ClipboardDao.saveTo(journal: ClipboardKeptJournal, state: ClipboardGroupState) =
        journal.write(keptEntries().map { KeptRecords.of(it, state) })

    @Test fun everyKeptRecordComesBackAfterTheDatabaseIsWiped() = runBlocking {
        val old = fileDatabase("clipboard_history_109.db")
        val grouped = old.fill109().getValue("group")
        val state = groups.assigned(listOf("text:$grouped"), "g1")
        val journal = ClipboardKeptJournal(journalDir)
        old.saveTo(journal, state)
        val before = old.keptEntries().map { listOf(it.text, it.code, it.timestamp, it.isPinned, it.grouped, it.sensitive) }.toSet()

        // A downgrade rebuild, a damaged file or a destructive migration: an empty database.
        val wiped = memoryDatabase()
        val result = restoreKept(wiped, journal.read()!!)
        assertEquals(4, result.repaired)
        val after = wiped.keptEntries().map { listOf(it.text, it.code, it.timestamp, it.isPinned, it.grouped, it.sensitive) }.toSet()
        assertEquals(before, after)
        // History is not part of the copy: only 收藏 come back.
        assertEquals(4, wiped.all().size)
        // The grouped record's key follows its new id, so it is back in 「收藏」.
        val newId = wiped.byText("常用回复：收到").id
        val moved = result.moved["text:$grouped"] ?: "text:$grouped"
        assertEquals("text:$newId", moved)
        assertEquals("g1", state.remapped(result.moved).members["text:$newId"])
    }

    @Test fun recordsUnmarkedByABugAndThenTrimmedComeBack() = runBlocking {
        val dao = memoryDatabase()
        val grouped = dao.fill109().getValue("group")
        val journal = ClipboardKeptJournal(journalDir)
        dao.saveTo(journal, groups.assigned(listOf("text:$grouped"), "g1"))
        // A bug unfixes one record and drops a group mark (the old group sync did that with empty preferences);
        // the history limit then deletes both as ordinary history.
        dao.setClipboardPinned(dao.byText("示例账号 abc").id, false)
        dao.unmarkGrouped(listOf(grouped))
        assertEquals(2, dao.trimHistory(maxCount = 20, cutoff = Long.MIN_VALUE))
        assertFalse(dao.all().any { it.text == "示例账号 abc" || it.text == "常用回复：收到" })
        val result = restoreKept(dao, journal.read()!!)
        assertEquals(2, result.repaired)
        assertTrue(dao.byText("示例账号 abc").isPinned)
        assertTrue(dao.byText("常用回复：收到").grouped)
        assertEquals("text:${dao.byText("常用回复：收到").id}", result.moved["text:$grouped"])
        // Kept again, so trimming history cannot reach them.
        dao.trimHistory(maxCount = 0, cutoff = Long.MAX_VALUE)
        assertEquals(setOf("家里地址 某某路 1 号", "示例账号 abc", "常用回复：收到", "示例密码 Abc-123"),
            dao.all().mapTo(mutableSetOf()) { it.text })
    }

    @Test fun aLostMarkIsRepairedInPlace() = runBlocking {
        val dao = memoryDatabase()
        dao.fill109()
        val journal = ClipboardKeptJournal(journalDir)
        dao.saveTo(journal, groups)
        val id = dao.byText("家里地址 某某路 1 号").id
        dao.setClipboardPinned(id, false)
        val result = restoreKept(dao, journal.read()!!)
        assertEquals(1, result.repaired)
        assertTrue(result.moved.isEmpty())
        assertTrue(dao.findById(id)!!.isPinned)
        assertEquals("dz", dao.findById(id)!!.code)
    }

    @Test fun aRecordStillInHistoryIsFixedInPlaceNotCopied() = runBlocking {
        val dao = memoryDatabase()
        dao.upsert("示例账号 abc", 50)
        val restored = restoreKept(dao, listOf(KeptRecord(99, "示例账号 abc", "zh", 2_000, pinned = true)))
        assertEquals(1, dao.all().size)
        assertTrue(dao.byText("示例账号 abc").isPinned)
        assertEquals("zh", dao.byText("示例账号 abc").code)
        assertEquals(mapOf("text:99" to "text:${dao.byText("示例账号 abc").id}"), restored.moved)
    }

    @Test fun equalTextWithAnotherCodeStaysApart() = runBlocking {
        val dao = memoryDatabase()
        dao.addPinned("同一句", "a", 10)
        restoreKept(dao, listOf(KeptRecord(7, "同一句", "b", 20, pinned = true)))
        assertEquals(setOf("a", "b"), dao.all().mapTo(mutableSetOf()) { it.code })
    }

    @Test fun onlyTheUsersOwnRemovalsLeaveTheCopy() {
        val old = listOf(KeptRecord(1, "删掉的", pinned = true), KeptRecord(2, "被误删的", pinned = true),
            KeptRecord(3, "改过的", pinned = true), KeptRecord(4, "取消固定但还在分组", pinned = true, groupId = "g1"))
        val current = listOf(KeptRecord(3, "改过了", pinned = true), KeptRecord(4, "取消固定但还在分组", groupId = "g1"))
        val next = KeptRecords.merge(old, current, released = setOf(1, 4))
        assertEquals(listOf("被误删的", "改过了", "取消固定但还在分组"), next.map { it.text })
        assertFalse(next.single { it.id == 4L }.pinned)
        // Nothing released and nothing in the database: the copy keeps everything.
        assertEquals(old, KeptRecords.merge(old, emptyList(), emptySet()))
    }

    @Test fun aGroupedRowWhoseGroupPreferenceIsLostKeepsItsSavedGroup() {
        val row = ClipboardEntry(id = 5, text = "常用回复：收到", timestamp = 1, grouped = true)
        val saved = KeptRecord(5, "常用回复：收到", groupId = "g1", groupName = "收藏")
        val record = KeptRecords.of(row, ClipboardGroupState(), saved)
        assertEquals("g1", record.groupId)
        assertEquals("收藏", record.groupName)
    }

    @Test fun theCopySurvivesAHalfWrittenFile() {
        val journal = ClipboardKeptJournal(journalDir)
        assertNull(journal.read())
        journal.write(listOf(KeptRecord(1, "第一版", pinned = true)))
        journal.write(listOf(KeptRecord(1, "第一版", pinned = true), KeptRecord(2, "第二版", groupId = "g1", groupName = "收藏")))
        File(journalDir, ClipboardKeptJournal.FILE_NAME).writeText("[{\"id\":1,\"te")
        assertEquals(listOf("第一版"), journal.read()!!.map { it.text })
        // Writing over the damaged file keeps the last good copy as the fallback.
        val text = "带\"引号\"、换行\n和 emoji 😀 的记录"
        journal.write(listOf(KeptRecord(3, text, "q1", 9, pinned = true, sensitive = true)))
        assertEquals(KeptRecord(3, text, "q1", 9, pinned = true, sensitive = true), journal.read()!!.single())
        File(journalDir, ClipboardKeptJournal.FILE_NAME).delete()
        assertEquals(listOf("第一版"), journal.read()!!.map { it.text })
    }

    @Test fun aGroupLostFromThePreferencesIsMadeAgainByName() {
        context.getSharedPreferences("clipboard_board", Context.MODE_PRIVATE).edit().clear().commit()
        val store = ClipboardGroupStore.getInstance(context)
        store.restoreKept(emptyMap(), mapOf("text:42" to ("g-old" to "收藏找回测试")))
        val state = store.state.value
        val group = state.groups.single { it.name == "收藏找回测试" }
        assertEquals(group.id, state.members["text:42"])
    }

    /** 设置页删分组、移出分组时剪贴板可能没在运行：记下来，下次启动不把它们放回分组。 */
    @Test fun leavingAGroupIsRememberedUntilHandled() {
        val store = ClipboardGroupStore.getInstance(context)
        store.forgetLeft(store.leftKeys())
        assertEquals(null, store.add("离开测试组"))
        val id = store.state.value.groups.single { it.name == "离开测试组" }.id
        store.assign(listOf("text:801", "text:802", "text:803"), id)
        assertTrue(store.leftKeys().isEmpty())
        store.assign(listOf("text:801"), null)
        assertEquals(setOf("text:801"), store.leftKeys())
        // Following a record to its new id is not leaving.
        store.restoreKept(mapOf("text:802" to "text:902"), emptyMap())
        assertEquals(setOf("text:801"), store.leftKeys())
        store.delete(id)
        assertEquals(setOf("text:801", "text:902", "text:803"), store.leftKeys())
        store.forgetLeft(setOf("text:801", "text:902", "text:803"))
        assertTrue(store.leftKeys().isEmpty())
    }
}
