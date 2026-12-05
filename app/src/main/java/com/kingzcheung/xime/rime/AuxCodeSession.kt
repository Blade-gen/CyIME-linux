package com.kingzcheung.xime.rime

/**
 * 统一辅助码（声调 / 笔画 / 形码，用户 11-30、12-01）：打拼音时任何一个字后面按「辅」（实体键盘 `），
 * 补这个字的形码、开头几笔或声调，整句照样出，只把这个字筛成对得上的。
 *
 * 这里只记“第几个输入位置后面补了什么”，不碰拼音：拼音照常进 Rime，辅助码不进编码。
 * 各位置算出“哪些字对得上”（[AuxCodeTables]）后交给引擎（RimeEngine.setAuxCode），引擎在造句、词、单字里只查集合。
 *
 * 每条条件的码记成一串：小写字母 = 形码，H S P N Z = 横竖撇点折，1–5 = 声调（5 轻声）。
 * 退格先退辅助码；删到条件前面（或换了一段输入）条件就没了，和引擎同一条规则（[prune]）。
 */
internal class AuxCodeSession {
    data class Condition(val offset: Int, val codes: String)

    private val conditions = ArrayList<Condition>()
    /** 输入在条件写下时的样子：条件前面的输入改了，这条就不算了。 */
    private var snapshot = ""
    /** 正在补码的那一条（按了「辅」还没完）。 */
    var openOffset: Int? = null
        private set

    val isEmpty: Boolean get() = conditions.isEmpty() && openOffset == null
    val isOpen: Boolean get() = openOffset != null

    fun conditions(): List<Condition> = conditions.toList()

    fun reset() { conditions.clear(); snapshot = ""; openOffset = null }

    /** 输入变了：去掉够不着或前面改过的条件。返回有没有变化。 */
    fun prune(input: String): Boolean {
        if (isEmpty) return false
        if (input.isEmpty()) { reset(); return true }
        val holds = { offset: Int -> offset in 1..input.length && offset <= snapshot.length &&
            input.regionMatches(0, snapshot, 0, offset) }
        val before = conditions.size
        conditions.removeAll { !holds(it.offset) }
        var changed = conditions.size != before
        if (openOffset?.let(holds) == false) { openOffset = null; changed = true }
        if (!isEmpty) snapshot = input
        return changed
    }

    /** 「辅」：在 [input] 结尾这个位置开一条；已经开着就收起。输入为空时什么都不做。 */
    fun toggle(input: String): Boolean {
        if (openOffset != null) { close(); return true }
        if (input.isEmpty()) return false
        prune(input)
        snapshot = input
        openOffset = input.length
        return true
    }

    fun close() {
        val offset = openOffset ?: return
        openOffset = null
        conditions.removeAll { it.offset == offset && it.codes.isEmpty() }
    }

    /** 给开着的那条加一个码。声调只留最后一个，形码最多 [shapeLength] 个。 */
    fun add(code: Char, shapeLength: Int = 2): Boolean {
        val offset = openOffset ?: return false
        val current = codesAt(offset)
        val next = when {
            code in '1'..'5' -> current.filterNot { it in '1'..'5' } + code
            isShape(code) -> if (current.count(::isShape) >= shapeLength) return false else current + code
            code in "HSPNZ" -> current + code
            else -> return false
        }
        put(offset, next)
        return true
    }

    /** 刚收起的那条（就在输入结尾、后面没打别的）补声调：「辅 ky」自动收起后再按 4。 */
    fun addToneAtEnd(input: String, tone: Char): Boolean {
        if (tone !in '1'..'5' || input.isEmpty()) return false
        prune(input)
        val offset = input.length
        val current = conditions.firstOrNull { it.offset == offset }?.codes ?: ""
        snapshot = input
        put(offset, current.filterNot { it in '1'..'5' } + tone)
        return true
    }

    fun shapeCount(): Int = openOffset?.let { o -> codesAt(o).count(::isShape) } ?: 0

    /** 退格：开着的那条先退一个码，退空就收起；没开着时只退正好在输入结尾的那条。没东西可退返回 false，退格照常删拼音。 */
    fun backspace(input: String): Boolean {
        prune(input)
        val offset = openOffset ?: input.length.takeIf { end -> conditions.any { it.offset == end } } ?: return false
        val current = codesAt(offset)
        if (current.isEmpty()) {
            if (openOffset == offset) { close(); return true }
            return false
        }
        put(offset, current.dropLast(1))
        if (openOffset != offset && codesAt(offset).isEmpty()) conditions.removeAll { it.offset == offset }
        return true
    }

    private fun codesAt(offset: Int): String = conditions.firstOrNull { it.offset == offset }?.codes ?: ""

    private fun put(offset: Int, codes: String) {
        val index = conditions.indexOfFirst { it.offset == offset }
        if (index >= 0) conditions[index] = Condition(offset, codes)
        else { conditions.add(Condition(offset, codes)); conditions.sortBy { it.offset } }
    }

    /** 交给引擎的条件（每行“位置\t对得上的字”）；码还没打、或一个字都对不上的条不写。 */
    fun spec(allowed: (String) -> String?): String = buildString {
        for (c in conditions) {
            if (c.codes.isEmpty()) continue
            val chars = allowed(c.codes) ?: continue
            if (isNotEmpty()) append('\n')
            append(c.offset).append('\t').append(chars)
        }
    }

    /** 候选栏拼音后面显示的：辅 ky·丶ˋ，开着的那条后面加 _。 */
    fun label(): String {
        if (isEmpty) return ""
        val parts = conditions.filter { it.codes.isNotEmpty() || it.offset == openOffset }.map { c ->
            c.codes.map(::glyph).joinToString("") + if (c.offset == openOffset) "_" else ""
        }.toMutableList()
        if (openOffset != null && conditions.none { it.offset == openOffset }) parts += "_"
        return if (parts.isEmpty()) "" else "辅 " + parts.joinToString("·")
    }

    companion object {
        // 只在会话中用全角标记合并键点按，不能与精确左滑、笔画大写码混淆。
        fun isShape(code: Char) = code in 'a'..'z' || code in 'ａ'..'ｚ'
        fun mergedShape(letter: Char) = 'ａ' + (letter - 'a')
        fun glyph(code: Char): String = when (code) {
            in 'ａ'..'ｚ' -> ('a' + (code - 'ａ')).toString()
            'H' -> "一"; 'S' -> "丨"; 'P' -> "丿"; 'N' -> "丶"; 'Z' -> "乛"
            '1' -> "ˉ"; '2' -> "ˊ"; '3' -> "ˇ"; '4' -> "ˋ"; '5' -> "·"
            else -> code.toString()
        }
    }
}
