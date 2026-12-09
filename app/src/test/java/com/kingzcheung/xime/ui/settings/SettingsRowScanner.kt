package com.kingzcheung.xime.ui.settings

/**
 * 从设置页源码里找出每一个会被搜索定位的行（12-08：搜「笔画筛选」找不到，设置项其实在，只是没进索引）。
 *
 * 认的行：[SettingsToggleItem]、[SettingsItem]、[SettingsChoiceRow] 的标题（有 searchKey 用 searchKey），
 * 和直接写的 `.settingsSearchAnchor("…")`。页面里自己包一层的写法（如 `HardwareOption(title, …)` 里面把 title
 * 交给 settingsSearchAnchor）自动认出来：凡是把自己的某个参数原样交给上面这些的函数，也算一种行，调它时那个参数就是行名。
 * 分组标题（SettingsSection）不算行：组里的行都能搜到，组自然能定位到。
 *
 * 只看源码文字，不编译、不跑界面，所以新加的设置页、新写的包装函数不用登记就会被扫到。
 * 标题不是写死的字（拼出来的、从数据里来的）记成 [Row.key] 为 null，由测试要求它在 [SettingsSearchExempt] 里写明理由。
 */
internal object SettingsRowScanner {
    data class Row(val file: String, val line: Int, val call: String, val key: String?, val expr: String) {
        /** 动态标题在例外表里的写法：文件名 + 源码里的表达式。 */
        val dynamicId get() = "$file: $expr"
        override fun toString() = "$file:$line $call ${key ?: expr}"
    }

    private data class RowFn(val index: Int, val param: String, val hasSearchKey: Boolean)
    private data class Fn(val file: String, val name: String, val params: List<String?>, val bodyStart: Int, val bodyEnd: Int)
    private data class Call(val start: Int, val named: Map<String, String>, val positional: List<String>)

    private val BASE = mapOf(
        "SettingsToggleItem" to RowFn(1, "title", true),
        "SettingsItem" to RowFn(1, "title", true),
        "SettingsChoiceRow" to RowFn(0, "title", true),
        "settingsSearchAnchor" to RowFn(0, "key", false),
    )
    /** 这几个文件定义组件本身，不是页面。 */
    private val COMPONENT_FILES = setOf("SettingsComponents.kt", "SettingsChoiceControls.kt", "SettingsSearch.kt")

    fun scan(files: Map<String, String>): List<Row> {
        val pages = files.filterKeys { it !in COMPONENT_FILES }
        val fns = pages.flatMap { (f, s) -> functions(f, s) }
        val rowFns = BASE.toMutableMap()
        // 同名的私有函数（如关于页自己的 SettingsItem）在那个文件里不是带定位的那个。
        val shadowed = fns.filter { it.name in BASE }.map { it.file to it.name }.toSet()
        val helperOf = mutableMapOf<String, Fn>()
        var changed = true
        while (changed) {
            changed = false
            for (fn in fns) {
                if (fn.name in rowFns) continue
                val body = files.getValue(fn.file).substring(fn.bodyStart, fn.bodyEnd)
                for ((name, rf) in rowFns.toList()) {
                    if ((fn.file to name) in shadowed) continue
                    val hit = calls(body, name).firstNotNullOfOrNull { c ->
                        keyExpr(rf, c)?.takeIf { it in fn.params }
                    } ?: continue
                    rowFns[fn.name] = RowFn(fn.params.indexOf(hit), hit, false)
                    helperOf[fn.name] = fn
                    changed = true
                    break
                }
            }
        }
        val rows = mutableListOf<Row>()
        for ((f, s) in pages) for ((name, rf) in rowFns) {
            if ((f to name) in shadowed) continue
            for (c in calls(s, name)) {
                val expr = keyExpr(rf, c) ?: continue
                // 包装函数里把参数原样往下传的那一处不是一行，调包装函数的地方才是。
                val inside = rowFns.keys.mapNotNull { helperOf[it] }.any { h ->
                    h.file == f && c.start in h.bodyStart until h.bodyEnd && expr == rowFns.getValue(h.name).param
                }
                if (inside) continue
                val line = s.substring(0, c.start).count { it == '\n' } + 1
                val keys = literalKeys(expr) ?: localValue(s, c.start, expr)?.let(::literalKeys)
                if (keys == null) rows += Row(f, line, name, null, expr)
                else keys.forEach { rows += Row(f, line, name, it, expr) }
            }
        }
        return rows
    }

    /** 标题是同一函数里前面 `val title = …` 定下的（如 `val title = if (dark) "深色遮罩" else "浅色遮罩"`）：取那一行的右边。 */
    private fun localValue(s: String, at: Int, expr: String): String? {
        if (!IDENT.matches(expr)) return null
        val decl = Regex("\\bval\\s+$expr\\s*=\\s*([^\\n]+)").findAll(s.substring(0, at)).lastOrNull() ?: return null
        return decl.groupValues[1].trim()
    }
    private val IDENT = Regex("^[A-Za-z_]\\w*$")

    /** 写死的字：一个字符串，或 `if (…) "甲" else "乙"` 两个都算；拼出来的返回 null。 */
    private fun literalKeys(expr: String): List<String>? {
        LITERAL.matchEntire(expr)?.let { return listOf(unescape(it.groupValues[1])) }
        IF_LITERALS.matchEntire(expr)?.let { return listOf(unescape(it.groupValues[1]), unescape(it.groupValues[2])) }
        return null
    }
    private val LITERAL = Regex("^\"((?:[^\"\\\\$]|\\\\.)*)\"$")
    private val IF_LITERALS = Regex("^if\\s*\\(.*\\)\\s*\"((?:[^\"\\\\$]|\\\\.)*)\"\\s*else\\s*\"((?:[^\"\\\\$]|\\\\.)*)\"$", RegexOption.DOT_MATCHES_ALL)
    private fun unescape(s: String) = s.replace("\\\"", "\"").replace("\\\\", "\\")

    private fun keyExpr(rf: RowFn, c: Call): String? =
        (if (rf.hasSearchKey) c.named["searchKey"] else null) ?: c.named[rf.param] ?: c.positional.getOrNull(rf.index)

    private fun calls(s: String, name: String): List<Call> {
        val pattern = if (name == "settingsSearchAnchor") Regex("\\.$name\\s*\\(") else Regex("(?<![A-Za-z0-9_.])$name\\s*\\(")
        val out = mutableListOf<Call>()
        for (m in pattern.findAll(s)) {
            if (DECL_BEFORE.containsMatchIn(s.substring(maxOf(0, m.range.first - 40), m.range.first))) continue
            if (inCommentOrString(s, m.range.first)) continue
            val open = m.range.last
            val close = findClose(s, open)
            if (close < 0) continue
            val named = mutableMapOf<String, String>()
            val positional = mutableListOf<String>()
            for (a in splitArgs(s.substring(open + 1, close))) {
                val nm = NAMED_ARG.matchEntire(a)
                if (nm != null) named[nm.groupValues[1]] = nm.groupValues[2].trim() else positional += a
            }
            out += Call(m.range.first, named, positional)
        }
        return out
    }
    private val DECL_BEFORE = Regex("fun\\s+(?:[\\w.<>]+\\.)?$")
    private val NAMED_ARG = Regex("^([a-zA-Z]\\w*)\\s*=(?!=)\\s*(.*)$", RegexOption.DOT_MATCHES_ALL)

    private fun functions(file: String, s: String): List<Fn> {
        val out = mutableListOf<Fn>()
        for (m in FUN.findAll(s)) {
            if (inCommentOrString(s, m.range.first)) continue
            val open = m.range.last
            val close = findClose(s, open)
            if (close < 0) continue
            val params = splitArgs(s.substring(open + 1, close)).map { a ->
                PARAM.find(a.replace(ANNOTATION, "").trim())?.groupValues?.get(1)
            }
            val head = BODY.find(s, close + 1)?.takeIf { it.range.first == close + 1 } ?: continue
            val (start, end) = if (head.groupValues[2] == "{") {
                val b = head.range.last
                b to findClose(s, b).let { if (it < 0) s.length else it }
            } else {
                val b = head.range.last + 1
                b to (NEXT_DECL.find(s, b)?.range?.first ?: s.length)
            }
            out += Fn(file, m.groupValues[1], params, start, end)
        }
        return out
    }
    private val FUN = Regex("\\bfun\\s+(?:[\\w.<>]+\\.)?(\\w+)\\s*\\(")
    private val PARAM = Regex("^(?:vararg\\s+)?(\\w+)\\s*:")
    private val ANNOTATION = Regex("@\\w+(\\([^)]*\\))?\\s*")
    private val BODY = Regex("\\s*(:\\s*[^{=]+)?\\s*([{=])")
    private val NEXT_DECL = Regex("\\n\\s*(?:@|internal |private |fun |val |class |object )")

    /** 粗看位置是否在注释或字符串里：只看这一行前面有没有 `//`，以及引号数是否成对。 */
    private fun inCommentOrString(s: String, at: Int): Boolean {
        val lineStart = s.lastIndexOf('\n', at - 1) + 1
        val before = s.substring(lineStart, at)
        if (before.trimStart().startsWith("*") || before.trimStart().startsWith("/*")) return true
        var quotes = 0
        var i = 0
        while (i < before.length) {
            if (before[i] == '\\') { i += 2; continue }
            if (before[i] == '"') quotes++
            if (quotes % 2 == 0 && before.startsWith("//", i)) return true
            i++
        }
        return quotes % 2 == 1
    }

    /** [open] 处是 `(` `[` `{`，返回配对的右括号位置；跳过字符串（含 `${…}`）、字符和注释。 */
    fun findClose(s: String, open: Int): Int {
        var depth = 0
        var j = open
        while (j < s.length) {
            val c = s[j]
            when {
                c == '"' -> { j = skipString(s, j); continue }
                c == '\'' -> { j = skipChar(s, j); continue }
                s.startsWith("//", j) -> { j = s.indexOf('\n', j).let { if (it < 0) s.length else it }; continue }
                s.startsWith("/*", j) -> { j = s.indexOf("*/", j).let { if (it < 0) s.length else it + 2 }; continue }
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> { depth--; if (depth == 0) return j }
            }
            j++
        }
        return -1
    }

    /** 返回字符串结束后的位置。 */
    private fun skipString(s: String, at: Int): Int {
        if (s.startsWith("\"\"\"", at)) {
            val end = s.indexOf("\"\"\"", at + 3)
            return if (end < 0) s.length else end + 3
        }
        var j = at + 1
        while (j < s.length && s[j] != '"') {
            when {
                s[j] == '\\' -> j += 2
                s.startsWith("\${", j) -> j = findClose(s, j + 1).let { if (it < 0) s.length else it + 1 }
                else -> j++
            }
        }
        return j + 1
    }

    private fun skipChar(s: String, at: Int): Int {
        var j = at + 1
        while (j < s.length && s[j] != '\'') j += if (s[j] == '\\') 2 else 1
        return j + 1
    }

    /** 按最外层逗号切开参数，字符串、括号里的逗号不算。 */
    fun splitArgs(a: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var depth = 0
        var j = 0
        while (j < a.length) {
            val c = a[j]
            when {
                c == '"' -> { val e = skipString(a, j).coerceAtMost(a.length); cur.append(a, j, e); j = e; continue }
                c == '\'' -> { val e = skipChar(a, j).coerceAtMost(a.length); cur.append(a, j, e); j = e; continue }
                a.startsWith("//", j) -> { j = a.indexOf('\n', j).let { if (it < 0) a.length else it }; continue }
                a.startsWith("/*", j) -> { j = a.indexOf("*/", j).let { if (it < 0) a.length else it + 2 }; continue }
                c == '(' || c == '[' || c == '{' -> depth++
                c == ')' || c == ']' || c == '}' -> depth--
            }
            if (c == ',' && depth == 0) { out += cur.toString().trim(); cur.clear() } else cur.append(c)
            j++
        }
        if (cur.isNotBlank()) out += cur.toString().trim()
        return out
    }
}
