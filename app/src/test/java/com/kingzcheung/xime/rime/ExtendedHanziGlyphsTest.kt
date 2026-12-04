package com.kingzcheung.xime.rime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtendedHanziGlyphsTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun checkOnlyOptionalSingleGlyphsOnceAndInvalidateOnFontOrListUpdate() {
        val table = dir.newFile("cyime_rare.txt")
        table.writeText("暃\tfei\n𪚥\tzhe\n𪚥\tdie\n𲰹\tnia\n")
        dir.newFile("cyime_japanese.txt").writeText("𠮟\tchi\n𠮟咤\tchi zha\n")
        dir.newFile("cyime_standard_readings.txt").writeText("𬜯\tliang\n")
        val checked = mutableListOf<String>()
        val cache = File(dir.root, ".cyime-missing-glyphs")
        ExtendedHanziGlyphs.prepare(dir.root, "A") { checked.add(it); it == "𪚥" }
        assertEquals(listOf("𪚥", "𲰹", "𠮟"), checked)
        assertEquals("𲰹𠮟", cache.readLines()[1])
        ExtendedHanziGlyphs.prepare(dir.root, "A") { error("Unexpected rescan") }
        ExtendedHanziGlyphs.prepare(dir.root, "B") { true }
        assertEquals("", cache.readLines()[1])
        table.appendText("𠂇\tzuo\n")
        ExtendedHanziGlyphs.prepare(dir.root, "B") { it != "𠂇" }
        assertEquals("𠂇", cache.readLines()[1])
    }
}
