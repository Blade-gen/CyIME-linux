package com.kingzcheung.xime.clipboard.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 剪贴板库换文件名：旧版装回来时不再碰到它打不开的 v8 库（11-03 降级后输入法打不开）。 */
class ClipboardDatabaseFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun dir() = temp.newFolder("databases")

    @Test
    fun `moves the old database with its log files`() {
        val dir = dir()
        File(dir, "clipboard.db").writeText("main")
        File(dir, "clipboard.db-wal").writeText("wal")
        File(dir, "clipboard.db-shm").writeText("shm")
        val name = ClipboardDatabase.moveLegacyDatabase(File(dir, "clipboard.db"), File(dir, "clipboard_history.db"))
        assertEquals("clipboard_history.db", name)
        assertFalse(File(dir, "clipboard.db").exists())
        assertFalse(File(dir, "clipboard.db-wal").exists())
        assertEquals("main", File(dir, "clipboard_history.db").readText())
        assertEquals("wal", File(dir, "clipboard_history.db-wal").readText())
        assertEquals("shm", File(dir, "clipboard_history.db-shm").readText())
    }

    @Test
    fun `keeps a database an older build made after the move`() {
        val dir = dir()
        File(dir, "clipboard_history.db").writeText("records")
        File(dir, "clipboard.db").writeText("older build")
        val name = ClipboardDatabase.moveLegacyDatabase(File(dir, "clipboard.db"), File(dir, "clipboard_history.db"))
        assertEquals("clipboard_history.db", name)
        assertEquals("records", File(dir, "clipboard_history.db").readText())
        assertEquals("older build", File(dir, "clipboard.db").readText())
    }

    @Test
    fun `fresh install opens the new name`() {
        val dir = dir()
        val name = ClipboardDatabase.moveLegacyDatabase(File(dir, "clipboard.db"), File(dir, "clipboard_history.db"))
        assertEquals("clipboard_history.db", name)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `finishes a move that was cut off after the log file`() {
        val dir = dir()
        File(dir, "clipboard_history.db-wal").writeText("wal")
        File(dir, "clipboard.db").writeText("main")
        val name = ClipboardDatabase.moveLegacyDatabase(File(dir, "clipboard.db"), File(dir, "clipboard_history.db"))
        assertEquals("clipboard_history.db", name)
        assertEquals("main", File(dir, "clipboard_history.db").readText())
        assertEquals("wal", File(dir, "clipboard_history.db-wal").readText())
    }

    /** 装回旧版（库是更新的版本建的）：以前整个库清空重建，收藏一起没了（12-01）；现在原样挪到一边。 */
    @Test
    fun `a newer database is set aside with its log, never emptied`() {
        val dir = dir()
        val db = File(dir, "clipboard_history.db").apply { writeText("v9 records") }
        File(dir, "clipboard_history.db-wal").writeText("wal")
        val aside = ClipboardDatabase.setAsideNewerDatabase(db, supported = 8, now = 5, readVersion = { 9 })
        assertEquals("clipboard_history.db.v9-5.kept", aside!!.name)
        assertFalse(db.exists())
        assertFalse(File(dir, "clipboard_history.db-wal").exists())
        assertEquals("v9 records", aside.readText())
        assertEquals("wal", File(aside.path + "-wal").readText())
    }

    @Test
    fun `the database of 1_15_108 and 1_15_109 is opened as it is`() {
        val dir = dir()
        val db = File(dir, "clipboard_history.db").apply { writeText("v8 records") }
        assertEquals(null, ClipboardDatabase.setAsideNewerDatabase(db, supported = 8, readVersion = { 8 }))
        assertEquals("v8 records", db.readText())
        assertEquals(listOf("clipboard_history.db"), dir.list()!!.toList())
    }

    @Test
    fun `an unreadable database is copied once before Room sees it`() {
        val dir = dir()
        val db = File(dir, "clipboard_history.db").apply { writeText("damaged") }
        val copy = ClipboardDatabase.setAsideNewerDatabase(db, supported = 8, now = 1, readVersion = { null })
        assertEquals("damaged", db.readText())
        assertEquals("damaged", copy!!.readText())
        assertEquals(null, ClipboardDatabase.setAsideNewerDatabase(db, supported = 8, now = 2, readVersion = { null }))
        assertEquals(2, dir.list()!!.size)
    }
}
