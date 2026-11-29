package com.kingzcheung.xime.settings

/**
 * 「我的短语」在注音（大千）里的编码（注音用户 11-29：注音不支持自定义短语）。
 *
 * 注音方案的编码是大千键码（ㄅ=1 ㄆ=q ㄉ=2 ㄓ=5 …，见 cyime_zhuyin.schema.yaml），短语表里写的拼音字母
 * 直接挂上去会变成另一串注音（dz 是 ㄎㄈ），以前就干脆不挂。现在换成注音里实际打出的键码另存一份：
 * - 编码写的是注音符号（ㄉㄓ、ㄉㄧˋㄓˇ）：逐个换成大千键码；写了声调的再给一份去掉声调的，打不打声调都能出。
 * - 编码写的是拼音（dz、dizhi、di'zhi）：按音节拆开，每个音节照方案的拼写规则换成注音再落到大千键位，不带声调；
 *   单个声母（d、zh）只换声母，和方案里「只打声母」一样。拆法不唯一时几种都给。
 * 别的写法（带数字、符号的拼音编码）在注音里打不出来，不给。
 */
internal object ZhuyinPhraseCodes {
    /** 注音符号 → 大千键码；ˉ（第一声）是空格。与 ZhuyinKeys、方案 preedit_format 同一张表。 */
    private const val SYMBOLS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˉˊˇˋ˙"
    private const val KEYS = "1qaz2wsxedcrfv5tgbyhnujm8ik,9ol.0p;/- 6347"
    private const val TONE_KEYS = " 6347"

    /** 方案拼写规则（拼音 → 注音字母）的最后一步：注音字母 → 大千键码。 */
    private const val ZHUYIN_LETTERS = "bpmfdtnlgkhjqxZCSrzcsiuvaoeEAIOUMNKGR"
    private const val ZHUYIN_KEYS = "1qaz2wsxedcrfv5tgbyhnujm8ik,9ol.0p;/-"

    /** cyime_zhuyin.schema.yaml 的 speller/algebra 里拼音 → 注音那几条 xform，照原顺序。 */
    private val XFORMS = listOf(
        "iu" to "iou", "ui" to "uei", "ong" to "ung", "^yi?" to "i", "^wu?" to "u", "iu" to "v",
        "^([jqx])u" to "$1v", "([iuv])n" to "$1en", "^zhi?" to "Z", "^chi?" to "C", "^shi?" to "S",
        "^([zcsr])i" to "$1", "ai" to "A", "ei" to "I", "ao" to "O", "ou" to "U", "ang" to "K", "eng" to "G",
        "an" to "M", "en" to "N", "er" to "R", "eh" to "E", "([iv])e" to "$1E",
    ).map { (pattern, replacement) -> Regex(pattern) to replacement }

    /**
     * 只打声母时的键（方案的 abbrev）；y、w 单打是 ㄧ、ㄨ 本身。拼音简拼里 z、c、s 也代 zh、ch、sh
     * （dz 是 地址），所以两个都给：ㄗ/ㄓ、ㄘ/ㄔ、ㄙ/ㄕ。
     */
    private val INITIAL_KEYS = mapOf(
        "zh" to listOf("5"), "ch" to listOf("t"), "sh" to listOf("g"), "b" to listOf("1"), "p" to listOf("q"),
        "m" to listOf("a"), "f" to listOf("z"), "d" to listOf("2"), "t" to listOf("w"), "n" to listOf("s"),
        "l" to listOf("x"), "g" to listOf("e"), "k" to listOf("d"), "h" to listOf("c"), "j" to listOf("r"),
        "q" to listOf("f"), "x" to listOf("v"), "r" to listOf("b"), "z" to listOf("y", "5"), "c" to listOf("h", "t"),
        "s" to listOf("n", "g"), "y" to listOf("u"), "w" to listOf("j"),
    )

    private const val MAX_READINGS = 4
    private val SYLLABLES by lazy { DoublePinyinScheme.SYLLABLES.toSet() }

    /** 一条短语编码在注音里实际打出的键码；打不出来时为空。 */
    fun codes(code: String): List<String> {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.any { it in SYMBOLS }) symbolCodes(trimmed) else pinyinCodes(trimmed)
    }

    private fun symbolCodes(code: String): List<String> {
        val keys = StringBuilder()
        for (c in code) {
            if (c == ' ' || c == '\'') continue
            val index = SYMBOLS.indexOf(c)
            if (index < 0) return emptyList()
            keys.append(KEYS[index])
        }
        val typed = keys.toString().trim()
        val toneless = typed.filterNot { it in TONE_KEYS }
        // 第一声是空格：码表里空格是音节分隔，带第一声的那份不收，只给去掉声调的。
        return listOfNotNull(typed.takeIf { ' ' !in it }, toneless).filter { it.isNotEmpty() }.distinct()
    }

    private fun pinyinCodes(code: String): List<String> {
        val parts = code.lowercase().replace("ü", "v").replace("u:", "v").split('\'', ' ').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { part -> part.any { it !in 'a'..'z' } }) return emptyList()
        return parts.fold(listOf("")) { heads, part ->
            val tails = pinyinPart(part)
            if (tails.isEmpty()) return emptyList()
            heads.flatMap { head -> tails.map { head + it } }.distinct().take(MAX_READINGS)
        }
    }

    /** 一段连续字母：音节越少越好，整音节优先于单个声母（和双拼短语的拆法一样）。 */
    private fun pinyinPart(letters: String): List<String> {
        val best = arrayOfNulls<Pair<Int, List<String>>>(letters.length + 1).also { it[0] = 0 to listOf("") }
        for (start in letters.indices) {
            val (cost, heads) = best[start] ?: continue
            for (end in start + 1..minOf(letters.length, start + 6)) {
                val piece = letters.substring(start, end)
                val (step, keys) = when {
                    piece in SYLLABLES || piece == "lue" || piece == "nue" ->
                        2 to listOf(syllableKeys(piece.replace("ue", "ve").takeIf { it in SYLLABLES } ?: piece) ?: continue)
                    else -> 3 to (INITIAL_KEYS[piece] ?: continue)
                }
                val total = cost + step
                val codes = heads.flatMap { head -> keys.map { head + it } }.distinct().take(MAX_READINGS)
                val current = best[end]
                best[end] = when {
                    current == null || total < current.first -> total to codes
                    total == current.first -> total to (current.second + codes).distinct().take(MAX_READINGS)
                    else -> current
                }
            }
        }
        return best[letters.length]?.second.orEmpty()
    }

    /** 一个拼音音节照方案的拼写规则换成大千键码（不带声调）。 */
    internal fun syllableKeys(syllable: String): String? {
        val zhuyin = XFORMS.fold(syllable) { text, (pattern, replacement) -> pattern.replace(text, replacement) }
        return zhuyin.map { letter -> ZHUYIN_LETTERS.indexOf(letter).takeIf { it >= 0 }?.let(ZHUYIN_KEYS::get) ?: return null }
            .joinToString("")
    }

    /** 短语候选在拼音条上、候选旁的注释也显示成注音（同方案的 preedit_format）；注释原本是打的键码（ㄉㄓ 显示成 25）。 */
    const val PREEDIT_FORMAT =
        "xlit|1qaz2wsxedcrfv5tgbyhnujm8ik,9ol.0p;/- 6347'|ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˉˊˇˋ˙ |"

    /** 注音的短语副本表名。 */
    const val DICT = "custom_phrase_zhuyin"

    /**
     * 注音方案的短语副本（[PersonalDictManager.keyedPhrases] 唯一的注音挂钩）；别的方案为 null，照旧。
     * 数字行是注音键，键码本来就进编码，不加「带数字短语编码」的规则（加了会把这一段从主词库抢走）。
     * 开着候选注释时 Rime 拿打的键码当短语候选的注释，comment_format 和拼音条一样换成注音。
     */
    fun keyedPhrases(schemaId: String): PersonalDictManager.KeyedPhrases? =
        if (InputProfiles.describe(schemaId).scheme != InputScheme.ZHUYIN) null
        else PersonalDictManager.KeyedPhrases(DICT, ::codes, digitCodes = false,
            options = mapOf("preedit_format" to "[\"$PREEDIT_FORMAT\"]", "comment_format" to "[\"$PREEDIT_FORMAT\"]"))
}
