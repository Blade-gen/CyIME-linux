package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「化学式」（默认关）：打化学物质名时在词后面多出对应化学式（如 硫酸亚铁 → FeSO₄）。
 * 独立于表情和符号名表；九键、14 键、注音方案直接带 simplifier@cyime_chemistry，
 * 26 键雾凇和双拼由 tasks-chinese.gradle.kts 插入；共用 opencc/cyime_chemistry.json。
 */
class ChemicalFormulaSchemaTest {
    private val chinese = File("src/main/assets/rime_chinese")
    private val table = File(chinese, "opencc/cyime_chemistry.txt")
    private val symbolsTable = File(chinese, "opencc/cyime_symbols.txt")

    @Test fun allChineseSchemasCarryTheChemistryFilter() {
        for (name in listOf("t9_pinyin", "pinyin_14jian", "double_pinyin_flypy_14jian")) {
            val text = File(chinese, "$name.schema.yaml").readText()
            assertTrue(name, text.contains("    - simplifier@cyime_symbols\n") && text.contains("    - simplifier@cyime_chemistry\n"))
            assertTrue(name, text.indexOf("    - simplifier@cyime_symbols\n") < text.indexOf("    - simplifier@cyime_chemistry\n"))
            assertTrue(name, text.indexOf("    - simplifier@cyime_chemistry\n") < text.indexOf("    - simplifier@traditionalize\n"))
            assertTrue(name, text.contains("\ncyime_chemistry:\n  option_name: cyime_chemical_formulas\n  opencc_config: cyime_chemistry.json\n"))
            assertTrue(name, !text.contains("- name: cyime_chemical_formulas"))
        }
        val gradle = File("build-logic/tasks-chinese.gradle.kts").readText()
        assertTrue(gradle.contains("withChemicalFormulas(withSymbolNames(withDatetimeHints(it)))"))
    }

    @Test fun fullPinyinAndDoublePinyinGetTheChemistryFilterAtBuild() {
        val generated = File("build/generated/chinese-assets/rime_ice")
        for (name in listOf("rime_ice", "double_pinyin_flypy")) {
            val text = File(generated, "$name.schema.yaml").readText()
            assertTrue(name, text.contains("    - simplifier@cyime_chemistry\n"))
            assertTrue(name, text.indexOf("    - simplifier@cyime_symbols\n") < text.indexOf("    - simplifier@cyime_chemistry\n"))
            assertTrue(name, text.indexOf("    - simplifier@cyime_chemistry\n") < text.indexOf("    - simplifier@traditionalize"))
            assertTrue(name, text.contains("\ncyime_chemistry:\n  option_name: cyime_chemical_formulas\n  opencc_config: cyime_chemistry.json\n"))
            assertTrue(name, !text.contains("- name: cyime_chemical_formulas"))
        }
    }

    @Test fun tableKeepsTheWordFirstHasNoDuplicatesAndDoesNotOverlapSymbols() {
        val rows = table.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }
        val names = rows.map { it.substringBefore('\t') }
        assertEquals("同一个物质名只能有一行，OpenCC 文本表遇到重复键会加载失败", names.size, names.toSet().size)
        val byName = rows.associate { row ->
            val (name, values) = row.split('\t').also { assertEquals(row, 2, it.size) }
            val forms = values.split(' ')
            assertEquals(row, name, forms.first())
            assertTrue(row, forms.size >= 2 && forms.none { it.isEmpty() })
            name to forms.drop(1)
        }
        assertEquals(listOf("FeSO₄"), byName["硫酸亚铁"])
        assertEquals(listOf("Fe₂(SO₄)₃"), byName["硫酸铁"])
        assertEquals(listOf("CuSO₄"), byName["硫酸铜"])
        assertEquals(listOf("KMnO₄"), byName["高锰酸钾"])
        assertEquals(listOf("Ca(OH)₂"), byName["氢氧化钙"])
        assertEquals(listOf("Cu₂(OH)₂CO₃"), byName["碱式碳酸铜"])
        // 修正上游 others.txt 的两处笔误，以及去掉「水」里的 emoji 避免与表情表耦合。
        assertEquals(listOf("Na₂SO₃"), byName["亚硫酸钠"])
        assertEquals(listOf("CuSO₄·5H₂O"), byName["蓝矾"])
        assertEquals(listOf("H₂O"), byName["水"])
        assertTrue(byName.values.flatten().all { form -> form.codePoints().allMatch { it < 0x10000 } })

        val symbolNames = symbolsTable.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }.map { it.substringBefore('\t') }.toSet()
        val overlap = names.toSet().intersect(symbolNames)
        assertTrue("化学式表与符号名表不应有重叠键: $overlap", overlap.isEmpty())
    }
}
