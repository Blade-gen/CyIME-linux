package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 用户 12-01 选「再加万象式短码 /tm /oc」：英文缩写和希腊字母英文名的符号短码。 */
class SymbolShortcodesTest {
    private val rimeIceLike = """
        schema:
          schema_id: rime_ice
        punctuator:
          import_preset: symbols_v
        recognizer:
          patterns:
            punct: '^v([0-9]|10|[A-Za-z]+)$'
    """.trimIndent()

    @Test fun rimeIceGetsTheCodesWithItsOwnVPrefix() {
        val lines = SymbolShortcodes.lines(rimeIceLike)
        assertEquals("\"punctuator/symbols/+\":", lines.first())
        assertTrue(lines.contains("  \"vtm\": [\"™\"]"))
        assertTrue(lines.contains("  \"voc\": [\"©\"]"))
        assertTrue(lines.contains("  \"vdelta\": [\"δ\", \"Δ\"]"))
        // 写进 custom.yaml 后是合法 YAML（patch 写不出合法 YAML 时返回 null）。
        assertNotNull(SpellingPatches.patch("", lines))
        val punct = Regex("^v([0-9]|10|[A-Za-z]+)$")
        for ((code, _) in SymbolShortcodes.CODES) assertTrue(code, punct.matches("v$code"))
    }

    @Test fun slashSchemasAndSchemasWithTheBundledTableGetNothing() {
        assertEquals(emptyList<String>(), SymbolShortcodes.lines(File("src/main/assets/rime_chinese/pinyin_14jian.schema.yaml").readText()))
        assertEquals(emptyList<String>(), SymbolShortcodes.lines(File("src/main/assets/rime_chinese/t9_pinyin.schema.yaml").readText()))
        assertEquals(emptyList<String>(), SymbolShortcodes.lines("schema:\n  schema_id: x\n"))
    }

    @Test fun bundledPunctuatorHasTheSameTableOnceEach() {
        val text = File("src/main/assets/rime_chinese/cyime_punctuator.yaml").readText()
        for (line in SymbolShortcodes.punctuatorLines()) assertTrue(line, text.lines().contains(line))
        for ((code, _) in SymbolShortcodes.CODES)
            assertEquals("/$code 只能有一条", 1, Regex("(?m)^    '/$code':").findAll(text).count())
        val punct = Regex("^/([0-9]+[a-z]*|[a-z]+)$")
        for ((code, _) in SymbolShortcodes.CODES) assertTrue(code, punct.matches("/$code"))
    }

    @Test fun greekNamesAreTheEnglishNamesTheGreekSwitchUses() {
        val lua = File("data/cyime_greek_letters.lua").readText()
        val greek = SymbolShortcodes.CODES.filter { (_, values) -> values.first().first() in 'α'..'ω' }
        assertEquals(24, greek.size)
        for ((code, values) in greek) {
            val row = lua.lines().firstOrNull { it.contains("\"${values.first()}\"") } ?: error("lua 里没有 ${values.first()}")
            assertTrue("$code 不是 lua 里 ${values.first()} 的名字", Regex("[\" ]$code[\" ]").containsMatchIn(row))
        }
    }
}
