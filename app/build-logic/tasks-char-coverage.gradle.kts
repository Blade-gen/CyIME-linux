import groovy.json.JsonSlurper

// 缺字门禁（他 12-01：「手写缺字、打字缺字，补了之后还是缺」）：每次构建都按《通用规范汉字表》8105 字
// （data/cyime_standard_chars.tsv，tools/dictionaries/standard_chars/build_standard_chars.py 生成）查一遍每种输入方式，
// 缺一个字、缺一个规范读音就构建失败，不再一个字一个字等人报。
// - 拼音（26 键、九键、14 键、双拼、注音共用 rime_ice 词库）：每个规范读音在 8105 字表里，或在一直开着的
//   cyime_standard_readings.txt 里（lua/cyime_rare_chars.lua 补单字，不进整句）。
// - 笔画、仓颉、速成：码表里有这个字。
// - 手写：内置模型的类别里有，或者有生僻字模板（hanzi_rare_och.json）。模板只说明「能出」，认得准不准另看
//   tools/handwriting_training/rare_recognition_check.py。
// 报告写在 build/reports/char-coverage.txt。表外的字（炤 这类 GBK 字）按他 11-20 的规矩跟「生僻字」开关，
// 不算缺字，只在报告里列个数。
val charCoverageReport = layout.buildDirectory.file("reports/char-coverage.txt")
val checkCharacterCoverage by tasks.registering {
    dependsOn("prepareChineseDictionaries", "prepareStrokeDictionary", "prepareCangjieDictionary")
    val standardFile = file("data/cyime_standard_chars.tsv")
    val chineseRoot = layout.buildDirectory.dir("generated/chinese-assets/rime_ice")
    val strokeRoot = layout.buildDirectory.dir("generated/stroke-assets/rime_chinese")
    val cangjieRoot = layout.buildDirectory.dir("generated/cangjie-assets/rime_chinese")
    val rareTemplates = file("src/main/assets/handwriting/hanzi_rare_och.json")
    // 内置手写模型的字表：scripts/prepare-bundled-models.py 下载到这里（打包时也从这里拿）。
    val modelIndex = rootProject.file(".gradle/bundled-model-cache/ochwpro/char_index.json")
    inputs.file(standardFile)
    inputs.dir(chineseRoot)
    inputs.dir(strokeRoot)
    inputs.dir(cangjieRoot)
    inputs.file(rareTemplates)
    inputs.file(modelIndex).optional()
    outputs.file(charCoverageReport)
    doLast {
        val standard = LinkedHashMap<String, List<String>>()
        standardFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.forEach { line ->
            val fields = line.split('\t')
            standard[fields[0]] = fields[1].split(' ')
        }
        check(standard.size == 8105) { "${standardFile.name}: ${standard.size} characters, not 8105" }

        // 码表正文（... 之后）里单个字的 字 → 编码集合。
        fun singles(file: File): Map<String, Set<String>> {
            val out = HashMap<String, MutableSet<String>>()
            var body = false
            file.forEachLine { line ->
                if (!body) { body = line.trimEnd() == "..."; return@forEachLine }
                if (line.startsWith("#")) return@forEachLine
                val fields = line.split('\t')
                if (fields.size >= 2 && fields[0].codePointCount(0, fields[0].length) == 1) out.getOrPut(fields[0]) { HashSet() } += fields[1]
            }
            return out
        }
        val chinese = chineseRoot.get().asFile
        val pinyin = HashMap<String, MutableSet<String>>()
        singles(File(chinese, "cn_dicts/8105.dict.yaml")).forEach { (k, v) -> pinyin.getOrPut(k) { HashSet() } += v }
        File(chinese, "cyime_standard_readings.txt").readLines().filter { it.isNotEmpty() }.forEach { line ->
            val (text, code) = line.split('\t')
            pinyin.getOrPut(text) { HashSet() } += code
        }
        val lua = File(chinese, "lua/cyime_rare_chars.lua").readText()
        val luaAlwaysOn = lua.contains("readings = \"/cyime_standard_readings.txt\"") && lua.contains("if list.always or ctx:get_option(list.option) then")

        val gaps = LinkedHashMap<String, List<String>>()
        gaps["拼音（26 键、九键、14 键、双拼、注音）缺规范读音"] = standard.flatMap { (text, codes) ->
            codes.filter { it !in pinyin[text].orEmpty() }.map { "$text $it" }
        } + (if (luaAlwaysOn) emptyList() else listOf("cyime_rare_chars.lua 没有一直读 cyime_standard_readings.txt"))
        gaps["笔画缺字"] = (standard.keys - singles(File(strokeRoot.get().asFile, "stroke.dict.yaml")).keys).toList()
        gaps["仓颉缺字"] = (standard.keys - singles(File(cangjieRoot.get().asFile, "cyime_cangjie.dict.yaml")).keys).toList()
        gaps["速成缺字"] = (standard.keys - singles(File(cangjieRoot.get().asFile, "cyime_quick.dict.yaml")).keys).toList()

        @Suppress("UNCHECKED_CAST")
        val templateMeta = JsonSlurper().parse(rareTemplates) as Map<String, Any>
        val templateChars = (templateMeta["labels"] as String).codePoints().toArray().map { String(Character.toChars(it)) }.toSet()
        val handwritingNote: String
        if (modelIndex.isFile) {
            @Suppress("UNCHECKED_CAST")
            val modelChars = ((JsonSlurper().parse(modelIndex) as Map<String, Any>)["chars"] as List<String>).toSet()
            gaps["手写缺字（模型类别和生僻字模板都没有）"] = standard.keys.filter { it !in modelChars && it !in templateChars }
            val templateOnly = standard.keys.count { it !in modelChars }
            handwritingNote = "手写：模型类别里有 ${8105 - templateOnly} 字，只靠模板 $templateOnly 字"
        } else {
            gaps["手写没查：没有 ${modelIndex.path}（先跑 scripts/prepare-bundled-models.py）"] = listOf("ochwpro/char_index.json")
            handwritingNote = "手写：没查"
        }

        val failed = gaps.filterValues { it.isNotEmpty() }
        val report = buildString {
            appendLine("缺字门禁：通用规范汉字表 8105 字（${standardFile.name}）")
            gaps.forEach { (what, missing) -> appendLine("$what：${missing.size}" + if (missing.isEmpty()) "" else "  " + missing.take(200).joinToString(" ")) }
            appendLine(handwritingNote)
            appendLine(if (failed.isEmpty()) "通过" else "不通过")
        }
        charCoverageReport.get().asFile.apply { parentFile.mkdirs() }.writeText(report)
        if (failed.isNotEmpty()) throw GradleException(report)
        logger.lifecycle(report.trimEnd())
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(checkCharacterCoverage) }
