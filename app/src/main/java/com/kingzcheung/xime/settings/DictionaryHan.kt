package com.kingzcheung.xime.settings

// 基本区和扩展 A～J。旧 Android 的 Unicode 表不认识较新的扩展字，不能只查 UnicodeScript。
// https://www.unicode.org/Public/17.0.0/ucd/PropList.txt 里的 Unified_Ideograph（不含兼容区）。
internal fun isDictionaryHan(cp: Int): Boolean = when (cp) {
    in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0x20000..0x2A6DF, in 0x2A700..0x2B81D,
    in 0x2B820..0x2CEAD, in 0x2CEB0..0x2EBE0, in 0x2EBF0..0x2EE5D,
    in 0x30000..0x3134A, in 0x31350..0x33479 -> true
    else -> false
}

internal fun String.isDictionaryHanWord(min: Int = 2, max: Int = 32): Boolean {
    var count = 0
    var i = 0
    while (i < length) {
        val cp = codePointAt(i)
        if (!isDictionaryHan(cp) || ++count > max) return false
        i += Character.charCount(cp)
    }
    return count >= min
}

internal fun String.codePointLength(): Int = codePointCount(0, length)
