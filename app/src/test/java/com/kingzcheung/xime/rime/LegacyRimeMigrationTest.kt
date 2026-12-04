package com.kingzcheung.xime.rime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LegacyRimeMigrationTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun conflictingUserDatabaseIsPreservedAsAUnit() {
        val active = temp.newFolder("rime")
        val old = File(active, "user").apply { mkdir() }
        val archive = File(temp.root, "backup")
        File(active, "pinyin.userdb").apply { mkdir() }.resolve("CURRENT").writeText("new")
        File(old, "pinyin.userdb").apply { mkdir() }.resolve("CURRENT").writeText("old")
        File(old, "custom_phrase.txt").writeText("项目A2\tok2")

        assertTrue(RimeConfigHelper.migrateLegacyEntries(old, active, archive))
        assertEquals("new", active.resolve("pinyin.userdb/CURRENT").readText())
        assertEquals("old", archive.resolve("pinyin.userdb/CURRENT").readText())
        assertEquals("项目A2\tok2", active.resolve("custom_phrase.txt").readText())
        assertTrue(RimeConfigHelper.migrateLegacyEntries(old, active, archive))
    }

    @Test fun nameAlreadyInTheArchiveGetsANewNameInsteadOfStayingBehind() {
        val active = temp.newFolder("active")
        val old = temp.newFolder("old")
        val archive = temp.newFolder("archive")
        File(active, "dict").writeText("installed")
        File(archive, "dict").writeText("archived before")
        File(old, "dict").writeText("legacy")
        assertTrue(RimeConfigHelper.migrateLegacyEntries(old, active, archive))
        assertFalse(old.exists())
        assertEquals("installed", File(active, "dict").readText())
        assertEquals("archived before", File(archive, "dict").readText())
        assertEquals("legacy", File(archive, "dict.1").readText())
    }

    @Test fun failedArchiveKeepsTheOriginalAndCanBeRetried() {
        val active = temp.newFolder("market")
        val old = temp.newFolder("old-market")
        val archive = temp.newFile("blocked")
        File(active, "dict").writeText("installed")
        File(old, "dict").writeText("legacy")
        assertFalse(RimeConfigHelper.migrateLegacyEntries(old, active, archive))
        assertEquals("legacy", File(old, "dict").readText())
        assertTrue(archive.delete())
        assertTrue(RimeConfigHelper.migrateLegacyEntries(old, active, archive))
        assertEquals("legacy", File(archive, "dict").readText())
        assertEquals("installed", File(active, "dict").readText())
    }
}
