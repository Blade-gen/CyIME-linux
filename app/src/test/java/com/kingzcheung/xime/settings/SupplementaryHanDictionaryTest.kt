package com.kingzcheung.xime.settings

import org.junit.Assert.*
import org.junit.Test

class SupplementaryHanDictionaryTest {
    @get:org.junit.Rule val temp = org.junit.rules.TemporaryFolder()

    @Test fun bareWordsUseUnambiguousRareReadingsWithoutSwallowingExplicitSingleCharacters() {
        temp.newFile("rime_ice.dict.yaml").writeText("---\nname: rime_ice\n...\n村\tcun\t1\n")
        temp.newFile("cyime_rare.txt").writeText("暃\tfei\n𪚥\tzhe\n𲰹\tnia\n𲰹\tya\n")
        val input = "暃村\n𪚥村\n𲰹村\n𪚥 zhe\n𲰹村 ya cun\n"
        val words = mutableListOf<String>()
        val result = TxtCellDictionary.read({ input.byteInputStream() }, annotator = PinyinAnnotation.fromRimeDir(temp.root)) {
            words += it.word + "|" + it.code
        }
        assertEquals(setOf("暃村|fei cun", "𪚥村|zhe cun", "𪚥|zhe", "𲰹村|ya cun"), words.toSet())
        assertEquals(2, result.annotated)
    }

    @Test fun explicitAndAutomaticPinyinKeepWholeCharacters() {
        val table = "...\n𬜯\tliang\t20\n𬜯\tli ang\t80\n村\tcun\t5\n"
        val annotator = TxtCellDictionary.Annotator { wanted ->
            PinyinAnnotation.readings(listOf({ table.byteInputStream() }), wanted)
        }
        val lines = "𬜯村\n𬜯 liang\n𠮷 ji\n村𬜯 cun liang\n"
        val entries = mutableMapOf<String, String>()
        val summary = TxtCellDictionary.read({ lines.byteInputStream() }, annotator = annotator) {
            entries[it.word] = it.code
        }
        assertEquals(mapOf("𬜯村" to "liang cun", "𠮷" to "ji", "村𬜯" to "cun liang"), entries)
        assertEquals(1, summary.known)
        assertEquals(1, summary.annotated)
        assertEquals(0, summary.skipped)
    }

    @Test fun segmentationNeverSplitsSurrogatesAndCanUseSixCharacterTerms() {
        assertEquals(setOf("𬜯", "村", "𬜯村"), PinyinAnnotation.wanted(listOf("𬜯村")))
        val term = "𬜯村村民小组"
        assertTrue(term in PinyinAnnotation.wanted(listOf(term)))
        assertEquals("liang cun cun min xiao zu", PinyinAnnotation.annotate(term, mapOf(term to "liang cun cun min xiao zu")))
    }

    @Test fun unicodeFormatsRoundTripButGbkStillSkipsUnrepresentableWords() {
        val words = listOf(DictEntry("𬜯村", "liang cun", 100))
        fun export(format: DictionaryExport.Format) = DictionaryExport.write(format, "地名", words)
        assertEquals(words, JsonCellDictionary.parse(export(DictionaryExport.Format.CYIME).bytes).entries)
        for (format in listOf(DictionaryExport.Format.TEXT, DictionaryExport.Format.RIME, DictionaryExport.Format.QQ)) {
            assertEquals(words, TxtCellDictionary.parse(export(format).bytes).entries)
        }
        assertEquals(1, export(DictionaryExport.Format.SOGOU).skipped)
    }

    @Test fun mainAndCellUpdatesKeepTheirDistinctLengthAndSyllablePolicies() {
        val update = CellWordUpdates.parse("""{"format":"cyime.cell-words.v1","revision":1,
            "dictionaries":{"builtin_towns":[{"word":"𬜯村","code":"liang cun"}]},
            "main":[{"word":"𬜯","code":"liang","weight":10}]}""".toByteArray())
        assertEquals("𬜯", update.main.single().word)
        assertEquals("𬜯村", update.dictionaries.getValue("builtin_towns").single().word)
        assertThrows(IllegalArgumentException::class.java) { CellPinyinWord("𬜯", "liang").validate() }
        assertThrows(IllegalArgumentException::class.java) { CellMainWord("𬜯", "li ang", 10).validate() }
        assertThrows(IllegalArgumentException::class.java) { CellPinyinWord("𬜯🌚", "liang yue").validate() }
        CellPinyinWord("𬜯".repeat(32), "liang ".repeat(32).trim()).validate()
        assertThrows(IllegalArgumentException::class.java) {
            CellPinyinWord("𬜯".repeat(33), "liang ".repeat(33).trim()).validate()
        }
    }

    @Test fun strokeAndScelRecognizeSupplementaryHan() {
        assertEquals("𬜯村", TxtCellDictionary.strokeWord("𬜯村 hh"))
        val parsed = ScelDictionary.parse(scelFixture(variant = 0x45, syllables = listOf("liang", "cun"),
            words = listOf("𬜯村"), phrases = listOf(listOf(0) to "𬜯", listOf(0) to "🌚")))
        assertEquals(listOf("𬜯村", "𬜯"), parsed.entries.map { it.word })
        assertEquals(1, parsed.skipped)
    }
}
