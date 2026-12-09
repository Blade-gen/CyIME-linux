package com.kingzcheung.xime.settings

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 功能不许按布局名单开关（12-07 他：自定义布局一个一个地补，受不了了）。
 *
 * 直接判断布局种类（LayoutKind.T9、InputLayout.MERGED14……）、布局 id（"qwerty_14"）的地方，每个文件有几处登记在
 * src/test/resources/layout-checks-baseline.tsv，只许画键盘形状、编码换算这类本来就按布局不同的。
 * 多一处就失败：新功能要开关，去 [LayoutFeatures] 登记（默认所有布局都开，做不了的写例外和原因），
 * 别在调用处写「这几种布局才有」。真是画键盘或编码换算，把那个文件的数字加一，并在说明里写清楚是什么。
 */
class LayoutCheckGuardTest {
    private val root = File("src/main/java/com/kingzcheung/xime")
    /** 定义布局和功能表的地方本来就要按布局写。 */
    private val owners = setOf("settings/InputProfile.kt", "settings/LayoutFeatures.kt")
    private val pattern = Regex(
        """LayoutKind\.(ALPHABETIC|T9|MERGED|KANA_KEYPAD|STROKE_KEYPAD|HANDWRITING|NUMBER|ZHUYIN)\b""" +
            """|InputLayout\.(MERGED14|T9|QWERTY|KANA|STROKE|HANDWRITING|NUMBER|ZHUYIN)\b""" +
            """|"qwerty_(14|17|18|lxsq17)"""" +
            """|\b(isSingleLetterSection|tapsSingleLetters|hasMergedKeys)\(""" +
            """|DoublePinyinSchemes\.(isT9|isK14)\(""" +
            """|KeyboardLayoutState\.T9Pinyin\b""" +
            """|nativeKeyboardLayout\(\)""")

    private fun baseline(): Map<String, Int> = File("src/test/resources/layout-checks-baseline.tsv").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .associate { line -> line.split('\t').let { it[0] to it[1].toInt() } }

    private fun counts(): Map<String, List<String>> = root.walkTopDown()
        .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
        .map { it.relativeTo(root).invariantSeparatorsPath to it }
        .filter { (path, _) -> path !in owners }
        .associate { (path, file) ->
            path to file.readLines().mapIndexedNotNull { index, line ->
                val hits = pattern.findAll(line.substringBefore("//")).count()
                if (hits > 0) List(hits) { "$path:${index + 1}: ${line.trim()}" } else null
            }.flatten()
        }.filterValues { it.isNotEmpty() }

    @Test fun noNewLayoutChecksOutsideTheFeatureTable() {
        val allowed = baseline()
        val over = counts().filter { (path, hits) -> hits.size > (allowed[path] ?: 0) }
        assertTrue(
            "这些地方新加了按布局的判断。功能开关改用 LayoutFeatures.supports(LayoutFeature.X, profile)，" +
                "默认所有布局都开，做不了的在 LayoutFeatures.exceptions 写原因；只有画键盘、编码换算才在 " +
                "layout-checks-baseline.tsv 里给这个文件加数并写明用途：\n" +
                over.entries.joinToString("\n") { (path, hits) ->
                    "$path：${hits.size} 处，登记 ${allowed[path] ?: 0} 处\n  " + hits.joinToString("\n  ")
                },
            over.isEmpty())
    }

    /** 基线里的文件都还在；删掉或挪走的文件把那一行也删掉，免得以后别的代码借它的名额。 */
    @Test fun baselineOnlyNamesExistingFiles() {
        val gone = baseline().keys.filterNot { File(root, it).isFile }
        assertTrue("layout-checks-baseline.tsv 里这些文件不在了，删掉那几行：$gone", gone.isEmpty())
    }
}
