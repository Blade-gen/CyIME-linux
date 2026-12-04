package com.kingzcheung.xime.clipboard

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.clipboard.db.ClipboardDatabase
import com.kingzcheung.xime.clipboard.db.ClipboardEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 放进自定义分组的记录（用户 11-02「他们说不想固定，因为固定就会排到最前面」）：不固定，但和固定的一样
 * 不会被清空、挤掉或过期删除，面板总能读到。分组标记只增不减，只有用户移出分组才去掉（12-01）。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class ClipboardGroupKeepTest {
    private val database = Room.inMemoryDatabaseBuilder<ClipboardDatabase>(
        ApplicationProvider.getApplicationContext<Context>(),
    ).setDriver(AndroidSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO).build()
    private val dao = database.clipboardDao()

    @After fun close() = database.close()

    private suspend fun all() = dao.observeAll().first()
    private suspend fun byText(text: String) = all().single { it.text == text }

    @Test fun groupedRecordsSurviveClearingAndAreNotCountedAsHistory() = runBlocking {
        dao.upsert("常用的", 100)
        dao.upsert("随手复制", 200)
        dao.markGrouped(listOf(byText("常用的").id))
        assertEquals(1, dao.countUnpinned())
        dao.clearUnpinned()
        assertEquals(listOf("常用的"), all().map { it.text })
        assertFalse(all().single().isPinned)
        dao.clearAllClipboard()
        assertEquals(1, all().size)
    }

    @Test fun clearingRightAfterGroupingKeepsTheRecordWhoseMarkIsNotWrittenYet() = runBlocking {
        dao.upsert("刚放进分组的", 100)
        dao.upsert("早就在分组里的", 150)
        dao.upsert("随手复制", 200)
        dao.markGrouped(listOf(byText("早就在分组里的").id))
        // The group preference already holds the new member; its database mark has not been written.
        dao.clearHistoryKeeping(listOf(byText("刚放进分组的").id, byText("早就在分组里的").id))
        assertEquals(setOf("刚放进分组的", "早就在分组里的"), all().mapTo(mutableSetOf()) { it.text })
        assertTrue(all().all { it.grouped && !it.isPinned })
    }

    @Test fun groupedRecordsAreAlwaysLoadedBeyondTheHistoryPage() = runBlocking {
        dao.upsert("很早放进分组的", 1)
        (2L..10L).forEach { dao.upsert("历史 $it", it) }
        dao.markGrouped(listOf(byText("很早放进分组的").id))
        val window = dao.observeWindow(3).first().map { it.text }
        assertEquals(listOf("历史 10", "历史 9", "历史 8", "很早放进分组的"), window)
    }

    /** Marks are only added; one goes only when the user takes the record out (12-01: 收藏 must never be lost). */
    @Test fun marksAreOnlyAddedAndTakenOffOneByOne() = runBlocking {
        dao.upsert("甲", 100); dao.upsert("乙", 200)
        val a = byText("甲").id; val b = byText("乙").id
        dao.markGrouped(listOf(a, b))
        assertTrue(all().all { it.grouped })
        // An empty or partial member list (lost group preferences) takes no mark off.
        dao.markGrouped(listOf(b))
        dao.markGrouped(emptyList())
        assertTrue(byText("甲").grouped)
        dao.unmarkGrouped(listOf(a))
        assertFalse(byText("甲").grouped)
        assertTrue(byText("乙").grouped)
        assertEquals(listOf(b), dao.existingIds(listOf(b, 999)))
    }

    @Test fun groupedPasswordsAndReceivedCopiesAreKept() = runBlocking {
        dao.upsert("密码", 100, sensitive = true)
        dao.addReceived("别的设备的", 100, "", maxCount = 100, maxBytes = 1_000_000)
        dao.markGrouped(all().map { it.id })
        assertEquals(0, dao.deleteSensitiveBefore(Long.MAX_VALUE))
        assertEquals(0, dao.countReceived())
        dao.addReceived("新的", 200, "", maxCount = 0, maxBytes = 1_000_000)
        assertEquals(setOf("密码", "别的设备的"), all().mapTo(mutableSetOf()) { it.text })
    }

    @Test fun addFromFavoritesPinsInPlaceAndReopensInTheSameGroup() = runBlocking {
        val store = ClipboardGroupStore.getInstance(ApplicationProvider.getApplicationContext<Context>())
        val favorites = requireNotNull(store.idForName("收藏"))
        val other = requireNotNull(store.idForName("工作收藏"))
        try {
            val tab = ClipboardTab.Group(store.state.value.groups.single { it.id == favorites })
            store.setReturnTab(tab.key)
            store.setAddTarget(favorites)
            dao.upsert("历史内容", 100)
            val original = byText("历史内容").id
            store.addText(dao, requireNotNull(store.takeAddTarget()), "历史内容", "ls", 200, "")
            store.addText(dao, favorites, "历史内容", "ls", 300, "")
            store.addText(dao, favorites, "新收藏", "", 400, "")
            store.addText(dao, other, "其他分组", "", 500, "")
            dao.clearUnpinned()
            val rows = dao.observeWindow(0).first()
            assertEquals(3, rows.size)
            assertEquals(original, byText("历史内容").id)
            assertEquals("ls", byText("历史内容").code)
            assertTrue(rows.all { it.grouped })
            assertFalse(byText("其他分组").isPinned)
            val returnTab = store.takeReturnTab()
            val reopened = clipboardTabs(store.state.value).single { it.key == returnTab }
            assertEquals(tab, reopened)
            val items = rows.map { ClipboardItem(it.id, it.text, timestamp = it.timestamp, isPinned = it.isPinned, grouped = it.grouped) }
            val pins = clipboardPinnedKeys(items, emptySet())
            val shown = clipboardCards(items, emptyList(), ClipboardFilter.ALL, pins).filter {
                clipboardMatches(it, reopened, store.state.value)
            }
            val content = clipboardBoardContent(shown, pins, columns = 1, pinsExpanded = false)
            assertEquals(listOf("新收藏", "历史内容"), content.pinned.map { (it as ClipboardCard.Text).item.text })
            assertTrue(content.recent.isEmpty())
        } finally {
            store.delete(favorites)
            store.delete(other)
            store.takeReturnTab()
            store.takeAddTarget()
        }
    }

    @Test fun addingToAGroupDoesNotFixTheRecord() = runBlocking {
        val id = dao.addToGroup("新加的常用语", "", 100)
        val added = all().single()
        assertEquals(id, added.id)
        assertTrue(added.grouped)
        assertFalse(added.isPinned)
        // Text already in history is used in place, not added twice.
        dao.upsert("复制过的", 200)
        assertEquals(byText("复制过的").id, dao.addToGroup("复制过的\n", "", 300))
        assertEquals(2, all().size)
    }

    /** A fixed record put into a group stays fixed (the one-time 11-02 unfixing could unfix 收藏 again if its flag was lost). */
    @Test fun fixedRecordsInAGroupStayFixed() = runBlocking {
        dao.insert(ClipboardEntry(text = "固定又分组的", timestamp = 100, isPinned = true))
        dao.markGrouped(listOf(byText("固定又分组的").id))
        dao.clearHistoryKeeping(emptyList())
        assertTrue(byText("固定又分组的").isPinned)
        assertTrue(byText("固定又分组的").grouped)
    }

    @Test fun duplicateCleanupKeepsGroupedRecords() = runBlocking {
        dao.insert(ClipboardEntry(text = "地址", timestamp = 100))
        dao.insert(ClipboardEntry(text = "地址 ", timestamp = 200))
        dao.markGrouped(listOf(all().minBy { it.timestamp }.id))
        dao.deleteDuplicateHistory()
        val left = all().single()
        assertEquals(100L, left.timestamp)
        assertTrue(left.grouped)
    }
}
