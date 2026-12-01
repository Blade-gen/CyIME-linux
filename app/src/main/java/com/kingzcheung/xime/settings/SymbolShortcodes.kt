package com.kingzcheung.xime.settings

import com.charleskorn.kaml.YamlMap
import com.charleskorn.kaml.YamlScalar

/**
 * 英文缩写、希腊字母英文名的符号短码：/tm ™、/oc ©、/delta δ Δ（用户 12-01 看了万象的 /tm /oc，选「再加万象式短码」）。
 * 码是自己按英文定的，没有抄万象（CC BY 4.0）或 Squirrel（GPL）的表；希腊字母名和 cyime_greek_letters.lua 用同一套英文名。
 *
 * 前缀跟着各方案自己的符号模式：14 键、注音的 cyime_punctuator.yaml 用 /（这份表也原样写在那里）；
 * 雾凇 26 键全拼、双拼的符号模式是 v 开头（recognizer 的 punct 规则 ^v…），在它们的方案补丁里写成 vtm、voc、vdelta。
 * 方案自己的 punctuator/symbols 先查，雾凇 symbols_v 里本来就有的码不会被这里盖掉（librime 先查方案里的，再查 import_preset）。
 */
object SymbolShortcodes {
    /** 码（不带前缀）和候选，按顺序。 */
    internal val CODES: List<Pair<String, List<String>>> = listOf(
        "tm" to listOf("™"),
        "oc" to listOf("©"),
        "or" to listOf("®"),
        "sm" to listOf("℠"),
        "num" to listOf("№"),
        "alpha" to listOf("α", "Α"),
        "beta" to listOf("β", "Β"),
        "gamma" to listOf("γ", "Γ"),
        "delta" to listOf("δ", "Δ"),
        "epsilon" to listOf("ε", "ϵ", "Ε"),
        "zeta" to listOf("ζ", "Ζ"),
        "eta" to listOf("η", "Η"),
        "theta" to listOf("θ", "ϑ", "Θ"),
        "iota" to listOf("ι", "Ι"),
        "kappa" to listOf("κ", "Κ"),
        "lambda" to listOf("λ", "Λ"),
        "mu" to listOf("μ", "Μ"),
        "nu" to listOf("ν", "Ν"),
        "xi" to listOf("ξ", "Ξ"),
        "omicron" to listOf("ο", "Ο"),
        "pi" to listOf("π", "Π"),
        "rho" to listOf("ρ", "Ρ"),
        "sigma" to listOf("σ", "ς", "Σ"),
        "tau" to listOf("τ", "Τ"),
        "upsilon" to listOf("υ", "Υ"),
        "phi" to listOf("φ", "ϕ", "Φ"),
        "chi" to listOf("χ", "Χ"),
        "psi" to listOf("ψ", "Ψ"),
        "omega" to listOf("ω", "Ω"),
    )

    internal const val KEY = "punctuator/symbols/+"

    /** 方案符号模式的前缀：recognizer/patterns/punct 开头 ^ 后面那一个字符（雾凇是 v，14 键是 /）；读不出时 null。 */
    internal fun prefixOf(schema: String): String? {
        val root = runCatching { SchemaManager.yaml.parseToYamlNode(schema) }.getOrNull() as? YamlMap ?: return null
        val recognizer = root.entries.entries.firstOrNull { it.key.content == "recognizer" }?.value as? YamlMap ?: return null
        val patterns = recognizer.entries.entries.firstOrNull { it.key.content == "patterns" }?.value as? YamlMap ?: return null
        val punct = (patterns.entries.entries.firstOrNull { it.key.content == "punct" }?.value as? YamlScalar)?.content ?: return null
        val lead = punct.removePrefix("^").firstOrNull() ?: return null
        return lead.toString().takeIf { lead == 'v' || lead == '/' }
    }

    /**
     * 写进方案补丁的几行：只给 v 开头符号模式的方案（雾凇 26 键全拼、双拼）。/ 开头的 14 键、注音引的是
     * cyime_punctuator，表里本来就有；九键打不出字母码；导入的方案不动。码只用小写字母，合雾凇 punct 规则 ^v([0-9]|10|[A-Za-z]+)$。
     */
    internal fun lines(schema: String): List<String> {
        if ("cyime_punctuator" in schema) return emptyList()
        val prefix = prefixOf(schema)?.takeIf { it == "v" } ?: return emptyList()
        return listOf("\"$KEY\":") + CODES.map { (code, values) ->
            "  \"$prefix$code\": [" + values.joinToString(", ") { "\"$it\"" } + "]"
        }
    }

    /** cyime_punctuator.yaml 里这一段该有的样子（测试对照用）。 */
    internal fun punctuatorLines(): List<String> = CODES.map { (code, values) ->
        "    '/$code': [ " + values.joinToString(", ") + " ]"
    }
}
