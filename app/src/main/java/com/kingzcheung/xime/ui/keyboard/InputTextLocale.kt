package com.kingzcheung.xime.ui.keyboard

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.text.intl.LocaleList
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputScheme

/**
 * 键盘上的汉字按哪种写法画（候选、编码、按键）。同一个字在简体中文、繁体中文、日文、韩文里写法不同（直、骨、角…），
 * 不说是哪种语言时跟系统语言走：日文系统上打中文，候选会是日本写法。Gboard 换了键盘语言字形跟着换，这里一样。
 *
 * 中文：注音、仓颉（出繁体字）和「繁体输出」开着时按台湾写法，其他按大陆写法；日语 ja；韩语 ko。
 * 英文等字母语言不指定，跟系统走。
 */
internal fun inputTextLocaleTag(language: InputLanguage, scheme: InputScheme, traditionalOutput: Boolean): String? =
    when (language) {
        InputLanguage.CHINESE ->
            if (scheme == InputScheme.ZHUYIN || scheme == InputScheme.CANGJIE || traditionalOutput) "zh-TW" else "zh-CN"
        InputLanguage.JAPANESE -> "ja-JP"
        InputLanguage.KOREAN -> "ko-KR"
        else -> null
    }

/** 汉字的四种写法：简体中文、繁体中文、日文、韩文；不是这四种语言时 null。 */
internal fun hanWriting(locale: java.util.Locale): String? = when (locale.language) {
    "zh" -> if (locale.script == "Hant" || (locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO"))) "Hant" else "Hans"
    "ja" -> "ja"
    "ko" -> "ko"
    else -> null
}

/**
 * 系统画汉字用的写法：系统语言列表里第一个中日韩语言的写法。一个都没有时安卓按简体中文画。
 */
internal fun systemHanWriting(systemLocales: List<java.util.Locale>): String =
    systemLocales.firstNotNullOfOrNull { hanWriting(it) } ?: "Hans"

/** 系统语言列表（不是应用自己设的界面语言：输入框按系统语言画字）。 */
internal fun systemLocales(): List<java.util.Locale> {
    val list = android.content.res.Resources.getSystem().configuration.locales
    return (0 until list.size()).map { list[it] }
}

/**
 * 上屏的字里有汉字、知道是哪种写法、而且和系统画汉字的写法不一样时才标（[withTextLocale]）。
 * 和系统一样时不标：字形本来就对，而 QQ 改群昵称这类输入框把标记算进字数，两三个字占二三十个字符，
 * 有时汉字两边还多出尖括号（11-29 群友和 #703，他选「只在和系统语言不同时才带」）。
 */
internal fun needsTextLocale(text: String, tag: String?, systemLocales: List<java.util.Locale>): Boolean =
    tag != null && hanWriting(java.util.Locale.forLanguageTag(tag)) != systemHanWriting(systemLocales) &&
        text.codePoints().anyMatch { Character.UnicodeScript.of(it) == Character.UnicodeScript.HAN }

/**
 * 上屏的字带上输入语言（LocaleSpan）：输入框按它画汉字。日语键盘打「自信」，候选里是日本写法，
 * 系统是中文时上屏后输入框却按中文写法画（用户 11-16，之前也提过）。字本身没变，只是写法跟系统走了。
 * 认 span 的输入框（普通 EditText 等）按标的语言画；不认的照旧按系统语言画。写法和系统一样时不标（见 [needsTextLocale]）。
 */
internal fun withTextLocale(text: String, tag: String?, systemLocales: List<java.util.Locale> = systemLocales()): CharSequence {
    if (!needsTextLocale(text, tag, systemLocales)) return text
    return android.text.SpannableString(text).apply {
        setSpan(android.text.style.LocaleSpan(java.util.Locale.forLanguageTag(tag!!)), 0, length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

/** 里面没自己指定 style 的文字按当前输入语言的写法画；自己指定 style 的用 [withInputTextLocale]。 */
@Composable
internal fun ProvideInputTextLocale(language: InputLanguage, scheme: InputScheme, traditionalOutput: Boolean,
    content: @Composable () -> Unit) {
    val tag = inputTextLocaleTag(language, scheme, traditionalOutput)
    val locale = remember(tag) { tag?.let { LocaleList(it) } }
    if (locale == null) content()
    else CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(localeList = locale), content = content)
}

/** 自己写的 TextStyle 也带上外面定的写法。 */
@Composable
internal fun androidx.compose.ui.text.TextStyle.withInputTextLocale(): androidx.compose.ui.text.TextStyle =
    LocalTextStyle.current.localeList?.let { copy(localeList = it) } ?: this
