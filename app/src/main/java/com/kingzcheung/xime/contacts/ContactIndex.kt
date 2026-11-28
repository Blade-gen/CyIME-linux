package com.kingzcheung.xime.contacts

/**
 * 通讯录插件的姓名查找表（只在内存里，不写文件，不进备份和同步；进程没了就没了）。
 *
 * 只有名字：不读、不存电话号码。
 * 人名按拼音找：全拼（zhangsan）、三个字以上的名字还能用首字母（ouyangxiaoming 或 oyxm）；英文名按字母找。
 * 别的键盘（九键、14 键、双拼、自建合并键布局）先把拼音换成那个键盘实际打出的编码再查，见 [Keys] 和 [keyed]。
 * 一次最多给 [MAX_HITS] 个人。
 */
class ContactIndex private constructor(
    private val spellings: List<Pair<Entry, List<Spelling>>>,
    private val byLetters: Map<String, List<Entry>>,
    private val names: Set<String>,
    private val latinWords: Set<String>,
) {
    /** 一个联系人：上屏的名字。 */
    data class Entry(val name: String)

    /** 名字的一种读法：汉字名是每个字的拼音（不带声调，ü 写 v），英文名是一整串小写字母。 */
    internal data class Spelling(val parts: List<String>, val latin: Boolean)

    val size: Int get() = names.size

    /** 全拼（去掉分隔符的小写字母）对得上的人；对不上返回空表。 */
    fun lookup(letters: String?): List<Entry> = letters?.let { byLetters[it] }.orEmpty().take(MAX_HITS)

    /**
     * 一个键盘上打名字实际送出的编码怎么算：[double] 把一个音节换成双拼两键（全拼为 null），
     * [layout] 把字母换成键盘上的键（九键数字、14 键合并码；26 键为 null）。打进来的编码也过一遍 [layout]，
     * 长按选的精确字母和点按的合并键就对得上。
     */
    class Keys(
        val double: ((String) -> String?)? = null,
        val layout: ((String) -> String?)? = null,
    ) {
        /** 打进来的编码 → 查表用的键：去掉分隔符，再换成键盘上的键。 */
        fun typed(text: String): String? {
            if (text.isEmpty()) return null
            val sb = StringBuilder(text.length)
            for (c in text) {
                when (c) {
                    in 'a'..'z', in 'A'..'Z', in '0'..'9', ';' -> sb.append(c)
                    '\'', ' ' -> Unit
                    else -> return null
                }
            }
            if (sb.isEmpty()) return null
            val raw = sb.toString()
            return layout?.invoke(raw) ?: raw.lowercase()
        }

        internal fun codes(spelling: Spelling): List<String> {
            val out = ArrayList<String>(2)
            fun add(letters: String?) {
                if (letters.isNullOrEmpty()) return
                (layout?.invoke(letters) ?: letters).takeIf { it.isNotEmpty() }?.let(out::add)
            }
            if (spelling.latin) {
                add(spelling.parts.single())
                return out
            }
            val codes = spelling.parts.map { syllable -> double?.let { it(syllable) ?: return out } ?: syllable }
            add(codes.joinToString(""))
            // 双拼的首字母是每个字的第一键（zh 在小鹤是 v），全拼是拼音的第一个字母。
            if (codes.size >= MIN_INITIALS) add(codes.joinToString("") { it.first().toString() })
            return out
        }
    }

    /** 按 [keys] 重新编一份查找表（几千人几十毫秒，后台线程调用）。 */
    fun keyed(keys: Keys): Keyed {
        val map = HashMap<String, MutableList<Entry>>()
        for ((entry, list) in spellings) {
            for (spelling in list) for (code in keys.codes(spelling)) {
                val hits = map.getOrPut(code) { ArrayList(1) }
                if (entry !in hits) hits += entry
            }
        }
        return Keyed(keys, map)
    }

    /** 某个键盘的查找表。 */
    class Keyed internal constructor(val keys: Keys, private val map: Map<String, List<Entry>>) {
        /** [typed]：打进来的原样编码（引擎的 input）。 */
        fun lookup(typed: String): List<Entry> = keys.typed(typed)?.let { map[it] }.orEmpty().take(MAX_HITS)
    }

    /** 这段字就是某个联系人的名字（剪贴板历史和同步用它把联系人挡在外面）。 */
    fun containsText(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 40 && trimmed in names
    }

    /** [word] 是某个英文联系人名字里的一个词（英文记忆不记它）。 */
    fun hasLatinWord(word: String): Boolean = word in latinWords

    companion object {
        const val MAX_HITS = 3
        private const val MAX_READINGS_PER_CHAR = 3
        private const val MAX_COMBOS = 16
        private const val MIN_HAN = 2
        private const val MAX_HAN = 6
        /** 首字母要三个字以上才用：两个字母（zs、ww）太常见，会挤掉平时打的词。 */
        private const val MIN_INITIALS = 3
        private const val MIN_LATIN = 3

        /** 多音字作姓时的读法。 */
        private val SURNAME_READINGS = mapOf(
            '曾' to "zeng", '单' to "shan", '解' to "xie", '区' to "ou", '仇' to "qiu", '朴' to "piao",
            '查' to "zha", '盖' to "ge", '华' to "hua", '秘' to "bi", '召' to "shao", '种' to "chong",
            '缪' to "miao", '覃' to "qin", '翟' to "zhai", '乐' to "yue", '繁' to "po", '能' to "nai",
            '句' to "gou", '员' to "yun", '黑' to "he", '隗' to "wei", '尉' to "yu", '万' to "wan",
            '长' to "chang", '重' to "chong", '沈' to "shen", '藏' to "zang", '宁' to "ning", '纪' to "ji",
            '那' to "na", '燕' to "yan", '应' to "ying", '石' to "shi", '强' to "qiang", '薄' to "bo",
            '柏' to "bai", '贾' to "jia", '任' to "ren", '过' to "guo", '叶' to "ye", '车' to "che",
            '冯' to "feng", '和' to "he", '朝' to "chao", '阚' to "kan", '晟' to "sheng", '洗' to "xian",
        )
        private const val T9_DIGITS = "22233344455566677778889999"
        /** 14 键：qw→Q、er→E …，l、m 单独一键（同 xime.yaml qwerty_14 和短语副本 PhraseKeys.MERGED14）。 */
        private const val MERGED14_KEYS = "ABCDEDGGUJJlmBOOQEATUCQZTZ"
        private val BRACKETS = Regex("[(（\\[【<《].*?[)）\\]】>》]")
        private val SPACES = Regex("\\s+")

        /** 九键：字母换成数字；打进来的本来就是数字，原样。带 ; 的（ing 在分号上的双拼）九键打不出，不算。 */
        val T9: (String) -> String? = { text ->
            if (text.all { it in '2'..'9' }) text
            else if (text.all { it in 'a'..'z' || it in 'A'..'Z' }) text.lowercase().map { T9_DIGITS[it - 'a'] }.joinToString("")
            else null
        }

        /** 14 键：点按送的大写代表字母原样，小写（长按选的精确字母、拼音）换成所在的合并键。 */
        val MERGED14: (String) -> String? = { text ->
            if (text.any { it !in 'a'..'z' && it !in 'A'..'Z' }) null
            else text.map { if (it in 'a'..'z') MERGED14_KEYS[it - 'a'] else it }.joinToString("")
        }

        fun build(names: List<String>, readings: (Int) -> String?): ContactIndex {
            val byLetters = HashMap<String, MutableList<Entry>>()
            val kept = HashSet<String>()
            val latinWords = HashSet<String>()
            val spellings = ArrayList<Pair<Entry, List<Spelling>>>()
            val pinyin = Keys()
            for (raw in names) {
                val name = cleanName(raw) ?: continue
                if (!kept.add(name)) continue
                val entry = Entry(name)
                val list = spellingsOf(name, readings)
                if (list.isEmpty()) continue
                if (list.first().latin) name.split(' ', '-', '.', '·').filterTo(latinWords) { it.length >= 2 }
                spellings += entry to list
                for (spelling in list) for (code in pinyin.codes(spelling)) {
                    val hits = byLetters.getOrPut(code) { ArrayList(1) }
                    if (entry !in hits) hits += entry
                }
            }
            return ContactIndex(spellings, byLetters, kept, latinWords)
        }

        /** 去掉括号里的备注（「张三(公司)」→「张三」）和多余空格；剩下空的返回 null。 */
        internal fun cleanName(raw: String): String? =
            raw.replace(BRACKETS, "").replace(SPACES, " ").trim().takeIf { it.isNotEmpty() }

        internal fun spellingsOf(name: String, readings: (Int) -> String?): List<Spelling> {
            val compact = name.filterNot { it == ' ' || it == '·' || it == '•' || it == '・' }
            if (compact.isEmpty()) return emptyList()
            if (compact.all { it in 'a'..'z' || it in 'A'..'Z' || it == '-' || it == '.' || it == '\'' }) {
                val letters = compact.lowercase().filter { it in 'a'..'z' }
                return if (letters.length >= MIN_LATIN) listOf(Spelling(listOf(letters), latin = true)) else emptyList()
            }
            val codePoints = compact.codePoints().toArray()
            if (codePoints.size !in MIN_HAN..MAX_HAN || !codePoints.all(::isHan)) return emptyList()
            val perChar = codePoints.mapIndexed { i, cp ->
                // 名字的头一个字多半是姓：姓的读法排在前面，字典里的读法照样留着（「乐乐」还是 lele）。
                val surname = if (i == 0 && Character.charCount(cp) == 1) SURNAME_READINGS[cp.toChar()] else null
                val table = readings(cp)?.split('/')?.map(::plainPinyin)?.filter { it.isNotEmpty() }.orEmpty()
                (listOfNotNull(surname) + table).distinct().take(MAX_READINGS_PER_CHAR + 1)
                    .takeIf { it.isNotEmpty() } ?: return emptyList()
            }
            var combos = listOf(emptyList<String>())
            for (options in perChar) {
                combos = combos.flatMap { prefix -> options.map { prefix + it } }.take(MAX_COMBOS)
            }
            return combos.map { Spelling(it, latin = false) }
        }

        private fun isHan(cp: Int): Boolean =
            Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

        /** 带声调的拼音 → 不带声调的小写字母，ü 写成 v。 */
        internal fun plainPinyin(toned: String): String {
            val sb = StringBuilder(toned.length)
            for (c in toned.trim()) {
                sb.append(when (c) {
                    'ā', 'á', 'ǎ', 'à' -> 'a'
                    'ē', 'é', 'ě', 'è', 'ê' -> 'e'
                    'ī', 'í', 'ǐ', 'ì' -> 'i'
                    'ō', 'ó', 'ǒ', 'ò' -> 'o'
                    'ū', 'ú', 'ǔ', 'ù' -> 'u'
                    'ǖ', 'ǘ', 'ǚ', 'ǜ', 'ü' -> 'v'
                    'ń', 'ň', 'ǹ' -> 'n'
                    'ḿ' -> 'm'
                    else -> if (c in 'a'..'z') c else if (c in 'A'..'Z') c.lowercaseChar() else return ""
                })
            }
            return sb.toString()
        }

        /** 组字区显示的编码 → 查全拼表用的字母：去掉音节分隔符；带汉字、数字等别的东西的返回 null。 */
        fun lettersOf(text: String): String? {
            if (text.isEmpty()) return null
            val sb = StringBuilder(text.length)
            for (c in text) {
                when (c) {
                    in 'a'..'z' -> sb.append(c)
                    in 'A'..'Z' -> sb.append(c.lowercaseChar())
                    '\'', ' ' -> Unit
                    else -> return null
                }
            }
            return sb.toString().takeIf { it.isNotEmpty() }
        }
    }
}
