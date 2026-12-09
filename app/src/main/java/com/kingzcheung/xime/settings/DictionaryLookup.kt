package com.kingzcheung.xime.settings

import android.content.Context
import java.io.File

/** Where a word is found and with which codes: built-in dictionary, an imported one, or the user's phrases. */
data class DictionaryHit(val source: String, val word: String, val codes: List<String>)

/** Looks a word up by streaming the dictionary files line by line; nothing is loaded whole into memory. */
object DictionaryLookup {
    fun find(context: Context, word: String): List<DictionaryHit> {
        val target = word.trim()
        if (target.isEmpty()) return emptyList()
        val rimeDir = SchemaManager.getRimeDir(context)
        val hits = mutableListOf<DictionaryHit>()
        builtInTables(rimeDir).forEach { file ->
            codes(file, target).takeIf { it.isNotEmpty() }?.let { hits += DictionaryHit("内置词库", target, it) }
        }
        val store = CellDictionaryManager.store(context)
        val state = store.read()
        state.installed.forEach { entry ->
            val file = runCatching { store.dictionaryFile(entry.id) }.getOrNull() ?: return@forEach
            codes(file, target).takeIf { it.isNotEmpty() }?.let {
                hits += DictionaryHit("导入的词库「${entry.name}」" + if (entry.id in state.applied) "" else "（未开启）", target, it)
            }
        }
        PersonalDictManager.loadCustomPhrases(context, null).filter { it.word == target }
            .takeIf { it.isNotEmpty() }?.let { phrases -> hits += DictionaryHit("我的短语", target, phrases.map { it.code }) }
        // Several built-in tables may hold the same word: one row with all its codes.
        return hits.groupBy { it.source }.map { (source, rows) ->
            DictionaryHit(source, target, rows.flatMap { it.codes }.distinct())
        }
    }

    /** rime_ice.dict.yaml and the tables it imports (cn_dicts/base …), as listed in its import_tables. */
    internal fun builtInTables(rimeDir: File, main: String = "rime_ice"): List<File> {
        val seen = LinkedHashSet<File>()
        fun visit(name: String) {
            val file = File(rimeDir, "$name.dict.yaml")
            if (!file.isFile || !seen.add(file)) return
            importTables(file).forEach(::visit)
        }
        visit(main)
        return seen.toList()
    }

    internal fun importTables(file: File): List<String> {
        val names = mutableListOf<String>()
        var inList = false
        file.useLines { lines ->
            for (line in lines) {
                if (line.trim() == "...") break
                if (line.startsWith("import_tables:")) { inList = true; continue }
                if (inList) {
                    val item = line.trim()
                    when {
                        item.startsWith("- ") -> names += item.removePrefix("- ").substringBefore('#').trim()
                        item.isEmpty() || item.startsWith("#") -> Unit
                        else -> inList = false
                    }
                }
            }
        }
        return names
    }

    /** The codes the word has in a .dict.yaml (text<TAB>code[<TAB>weight] after the `...` header end). */
    internal fun codes(file: File, word: String): List<String> = scan(listOf(file), setOf(word))[word]?.codes.orEmpty()

    /** 一个词在词库文件里的读音（按权重从高到低）和最高权重；没写权重是 null。 */
    internal data class TableEntry(val codes: List<String>, val weight: Long?)

    /**
     * 逐行扫 [files]（Rime .dict.yaml），只收 [wanted] 里的词。按文件头 `columns:` 认列（腾讯词表只有 text、weight 两列，
     * 没写 columns 是 text、code、weight），一个词多个文件、多个读音合在一起。
     */
    internal fun scan(files: List<File>, wanted: Set<String>): Map<String, TableEntry> {
        if (wanted.isEmpty()) return emptyMap()
        val found = HashMap<String, MutableList<Pair<String?, Long?>>>()
        for (file in files) {
            if (!file.isFile) continue
            var body = false
            var inColumns = false
            val columns = mutableListOf<String>()
            var codeAt = 1
            var weightAt = 2
            file.useLines { lines ->
                for (line in lines) {
                    if (!body) {
                        val trimmed = line.trim()
                        when {
                            trimmed == "..." -> {
                                body = true
                                if (columns.isNotEmpty()) { codeAt = columns.indexOf("code"); weightAt = columns.indexOf("weight") }
                            }
                            line.startsWith("columns:") -> {
                                inColumns = true
                                line.substringAfter(':').trim().removePrefix("[").removeSuffix("]").split(',')
                                    .map { it.trim() }.filter { it.isNotEmpty() }.let(columns::addAll)
                            }
                            inColumns && trimmed.startsWith("- ") -> columns += trimmed.removePrefix("- ").substringBefore('#').trim()
                            inColumns && trimmed.isNotEmpty() && !trimmed.startsWith("#") -> inColumns = false
                        }
                        continue
                    }
                    val tab = line.indexOf('\t')
                    if (tab <= 0 || line[0] == '#') continue
                    val text = line.substring(0, tab)
                    if (text !in wanted) continue
                    val parts = line.split('\t')
                    val code = parts.getOrNull(codeAt)?.trim()?.takeIf { codeAt >= 0 && it.isNotEmpty() }
                    val weight = parts.getOrNull(weightAt)?.trim()?.takeIf { weightAt >= 0 }?.toLongOrNull()
                    found.getOrPut(text) { mutableListOf() } += code to weight
                }
            }
        }
        return found.mapValues { (_, rows) ->
            TableEntry(rows.sortedByDescending { it.second ?: Long.MIN_VALUE }.mapNotNull { it.first }.distinct(),
                rows.mapNotNull { it.second }.maxOrNull())
        }
    }
}
