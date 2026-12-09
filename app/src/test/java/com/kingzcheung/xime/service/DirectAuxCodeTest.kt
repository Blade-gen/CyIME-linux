package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.AuxCodeSession
import com.kingzcheung.xime.rime.AuxCodeTables
import com.kingzcheung.xime.rime.merged14Groups
import com.kingzcheung.xime.settings.CustomKeyboardLayout
import com.kingzcheung.xime.settings.DoublePinyinScheme
import com.kingzcheung.xime.settings.EngineProfile
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputLayout
import com.kingzcheung.xime.settings.InputMode
import com.kingzcheung.xime.settings.InputProfile
import com.kingzcheung.xime.settings.InputScheme
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DirectAuxCodeTest {
    private val flypy = "cyime_aux_flypy"
    private val profile = InputProfile(InputLanguage.CHINESE, InputScheme.DOUBLE_PINYIN, InputLayout.QWERTY,
        EngineProfile.Rime(DoublePinyinScheme.FLYPY.id))

    @Test fun directCodesBelongOnlyToNativeDoublePinyinWithAShapeTable() {
        assertEquals(DirectAuxLayout(flypy, emptyList(), false), DirectAuxLayout.resolve(profile, flypy))
        assertNull(DirectAuxLayout.resolve(profile, null))
        assertNull(DirectAuxLayout.resolve(profile.copy(scheme = InputScheme.PINYIN), flypy))
        assertNull(DirectAuxLayout.resolve(profile.copy(layout = InputLayout.T9), flypy))
        assertNull(DirectAuxLayout.resolve(profile.copy(mode = InputMode.HANDWRITING), flypy))
        assertNull(DirectAuxLayout.resolve(profile.copy(language = InputLanguage.ENGLISH), flypy))
        val imported = profile.copy(engineProfile = EngineProfile.Rime("wanxiang_pro"))
        assertNull(DirectAuxLayout.resolve(imported, flypy))
        assertNull(DirectAuxLayout.resolve(imported.copy(scheme = InputScheme.EXTERNAL), flypy))
        assertTrue(DirectAuxLayout.resolve(profile.copy(layout = InputLayout.MERGED14,
            engineProfile = EngineProfile.Rime(DoublePinyinScheme.k14Id(DoublePinyinScheme.FLYPY.id))), flypy)!!.fourteen)
    }

    private fun rows(table: String): Map<String, String> = table.lineSequence().filter { '\t' in it }
        .associate { it.substringBefore('\t') to it.substringAfter('\t') }

    @Test fun realFlypyShapeTableSuppliesDvyAndDvycWithoutLoadingStrokesOrTones() {
        assertEquals("dv", DoublePinyinScheme.FLYPY.code("dui"))
        val data = AuxCodeTables.directTable({ path ->
            assertEquals("rime_chinese/cyime_aux_flypy.dict.yaml", path)
            File("src/main/assets", path).inputStream()
        }, flypy, emptyList(), false)
        val map = rows(data.toString(Charsets.UTF_8))
        assertTrue('对' in map.getValue("y"))
        assertTrue('对' in map.getValue("yc"))
        assertFalse('对' in map.getValue("t"))
        assertFalse(map.containsKey("T"))
    }

    @Test fun strokeDirectTableSuppliesDepAndDepsForDeWhenNoSeparateShapeTableIsChosen() {
        assertEquals("de", DoublePinyinScheme.SHOUDAO.code("de"))
        val strokeFile = File("build/generated/stroke-assets/rime_chinese/stroke.dict.yaml")
            .takeIf { it.isFile } ?: File(".gradle/stroke-data").listFiles()?.firstOrNull { it.name.endsWith(".stroke.dict.yaml") }
        if (strokeFile != null) {
            val data = AuxCodeTables.directTable({ strokeFile.inputStream() },
                AuxCodeController.STROKE_DIRECT_SCHEMA, emptyList(), false)
            val map = rows(data.toString(Charsets.UTF_8))
            assertTrue('的' in map.getValue("p"))
            assertTrue('的' in map.getValue("ps"))
        }
    }

    private val tiny = AuxCodeTables(mapOf("对" to 16, "台" to 4, "云" to 4), emptyMap(),
        mapOf("对" to listOf("yc"), "台" to listOf("tc"), "云" to listOf("yv", "yc")))

    @Test fun merged19And18AcceptBothSidesOnTapAndOneSideOnSwipe() {
        val nineteen = listOf("q", "e", "t", "a", "g", "c", "b").fold(CustomKeyboardLayout.fresh()) { l, k -> l.merge(k) }
        for ((size, layout) in listOf(19 to nineteen, 18 to nineteen.merge("u"))) {
            assertEquals(size, layout.rows.flatten().size)
            assertEquals("dct", layout.encode("dvy"))
            val map = rows(tiny.autoTable(layout.mergedGroups))
            assertEquals("对台云", map["t"])
            assertEquals("台", map["T"])
            assertEquals("对云", map["y"])
            assertEquals("对台云", map["tc"])
            assertEquals("云", map["tv"])
            assertEquals("对云", map["yC"])
            assertNull(map["Tv"])
        }
    }

    @Test fun fourteenUsesCapitalTForThePairAndLowercaseForExactLetters() {
        val text = tiny.autoTable(merged14Groups, fourteen = true)
        assertTrue(text.startsWith("#14\n"))
        val map = rows(text)
        assertEquals("对台云", map["T"])
        assertEquals("台", map["t"])
        assertEquals("对云", map["y"])
        assertEquals("对台云", map["TC"])
    }

    @Test fun indirectMergedCodeKeepsTheSelectedPositionAndCanBeDeletedSeparately() {
        val session = AuxCodeSession()
        val pairs = listOf("ty", "cv")
        session.toggle("dv")
        assertTrue(session.add(AuxCodeSession.mergedShape('t')))
        assertEquals("辅 t_", session.label())
        assertEquals("2\t对台云", session.spec { tiny.allowed(it, pairs) })
        assertTrue(session.add('v'))
        assertEquals(2, session.shapeCount())
        assertEquals("2\t云", session.spec { tiny.allowed(it, pairs) })
        assertTrue(session.backspace("dv"))
        assertEquals("2\t对台云", session.spec { tiny.allowed(it, pairs) })
        assertTrue(session.backspace("dv"))
        assertTrue(session.add('t'))
        assertEquals("2\t台", session.spec { tiny.allowed(it, pairs) })
        session.close()
        session.prune("dvyi")
        assertEquals("2\t台", session.spec { tiny.allowed(it, pairs) })
        session.prune("d")
        assertTrue(session.isEmpty)
    }
}
