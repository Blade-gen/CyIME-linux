package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 中文 26 键长按字母的气泡（角标选「滑动＋字母气泡」时）：大小写加拼音四声（用户 11-08：长按字母要能出带调拼音）。
 * 西文变音（â ö ß ç…）不放在中文键盘上，中文只多留一个 ø（用户 11-24「中文去掉 仅英文支持 最多留一个 ø」「英语 西欧对应的键盘才需要」）；
 * 英文键盘长按要能打出这些西文变音（用户 12-01「你英文键盘上反而打不出来了」：11-25 曾把 ø 挪到英文、其余全删，做反了）。
 */
class PinyinToneLongPressTest {
    private fun repoFile(rel: String): File {
        for (base in listOf(File("."), File("app"), File(".."))) {
            val f = File(base, rel)
            if (f.exists()) return f
        }
        error("file not found: $rel")
    }

    /** 中文 26 键（keyboard.qwerty）或英文（qwerty_en）里某个字母的长按列表。 */
    private fun longPress(key: String, english: Boolean): List<String> {
        val text = repoFile("src/main/assets/xime.yaml").readText()
        val section = if (english) text.substringAfter("\n  qwerty_en:\n").substringBefore("\n  qwerty_")
            else text.substringAfter("\n  qwerty:\n").substringBefore("\n  qwerty_en:\n")
        val line = section.lines().first { it.trimStart().startsWith("$key: { tap: \"$key\"") }
        val values = line.substringAfter("long_press:").substringAfter("values: [").substringBefore("]")
        return Regex("\"([^\"]*)\"").findAll(values).map { it.groupValues[1] }.toList()
    }

    @Test fun chineseVowelsOfferOnlyCaseAndPinyinTones() {
        val expected = mapOf(
            "a" to listOf("a", "A", "ā", "á", "ǎ", "à"),
            "e" to listOf("e", "E", "ē", "é", "ě", "è"),
            "i" to listOf("i", "I", "ī", "í", "ǐ", "ì"),
            "o" to listOf("o", "O", "ō", "ó", "ǒ", "ò", "ø"),
            "u" to listOf("u", "U", "ū", "ú", "ǔ", "ù", "ü"),
            "v" to listOf("v", "V", "ü", "ǖ", "ǘ", "ǚ", "ǜ"),
        )
        for ((key, list) in expected) assertEquals(key, list, longPress(key, english = false))
    }

    @Test fun chineseConsonantsHaveNoWesternAccents() {
        for (key in "bcdfghjklmnpqrstwxyz".map { it.toString() })
            assertEquals(key, listOf(key, key.uppercase()), longPress(key, english = false))
    }

    @Test fun chineseHasNoWesternAccentsBesidesOSlash() {
        val western = "âãäåæêëîïôõöûÿçñß".map { it.toString() }
        for (key in "aeiouvycns".map { it.toString() })
            assertTrue("$key 中文键盘不该有西文变音", longPress(key, english = false).none { it in western })
        assertTrue(longPress("o", english = false).contains("ø"))
    }

    @Test fun englishOffersWesternAccents() {
        val expected = mapOf(
            "a" to listOf("a", "A", "à", "á", "â", "ã", "ä", "å", "æ"),
            "e" to listOf("e", "E", "è", "é", "ê", "ë"),
            "i" to listOf("i", "I", "ì", "í", "î", "ï"),
            "o" to listOf("o", "O", "ò", "ó", "ô", "õ", "ö", "ø"),
            "u" to listOf("u", "U", "ù", "ú", "û", "ü"),
            "y" to listOf("y", "Y", "ÿ"),
            "c" to listOf("c", "C", "ç"),
            "n" to listOf("n", "N", "ñ"),
            "s" to listOf("s", "S", "ß"),
        )
        for ((key, list) in expected) assertEquals(key, list, longPress(key, english = true))
        // 英文键盘不放拼音四声。
        val tones = "āǎēěīǐōǒūǔǖǘǚǜ".map { it.toString() }
        for (key in "aeiouv".map { it.toString() })
            assertTrue("$key 英文键盘不该有拼音声调", longPress(key, english = true).none { it in tones })
    }
}
