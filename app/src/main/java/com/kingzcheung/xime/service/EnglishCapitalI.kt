package com.kingzcheung.xime.service

import android.view.inputmethod.InputConnection

/** Auto-capitalize only an independent pronoun at the current insertion point. */
internal fun InputConnection.hasStandaloneEnglishI(): Boolean {
    val caret = SelectedEnglishCompletion.caret(this) ?: return false
    return try {
        val before = getTextBeforeCursor(2, 0)?.toString() ?: return false
        val following = getTextAfterCursor(1, 0) ?: return false
        val after = following.firstOrNull()
        if (!before.endsWith("i") || before.length == 1 && caret != 1) return false
        val left = before.getOrNull(before.length - 2)
        if (left != null && !left.isWhitespace() && left !in "([{（“「『") return false
        if (after != null && !after.isWhitespace() && after !in ".,!?;:)]}，。！？；：）”」』") return false
        SelectedEnglishCompletion.caret(this) == caret
    } catch (_: RuntimeException) {
        false
    }
}

internal fun InputConnection.capitalizeStandaloneEnglishI(): Boolean =
    hasStandaloneEnglishI() && commitEnglishCompletion("i", "I")

internal fun englishDirectOptionsAllowed(ascii: Boolean, profile: com.kingzcheung.xime.settings.InputProfile,
    secret: Boolean, scoped: Boolean, internal: Boolean): Boolean =
    !secret && !scoped && !internal && (ascii || profile.typesLettersDirectly &&
        profile.language == com.kingzcheung.xime.settings.InputLanguage.ENGLISH)

internal fun commitDirectEnglishSpace(pending: String, capitalize: Boolean, connection: InputConnection?, space: () -> Unit): String {
    val upper = pending == "i" && capitalize && connection?.capitalizeStandaloneEnglishI() == true
    space()
    return if (upper) "I" else pending
}

internal fun CandidateState.withEnglishWords(words: List<String>, capitalI: Boolean): CandidateState {
    val promote = capitalI && pendingEnglishText == "i" && "I" in words
    val ordered = if (promote) listOf("I") + words.filterNot { it.equals("i", ignoreCase = true) } else words
    return copy(associationCandidates = ordered, englishFirstCompletionPending = false, englishCapitalIFirst = promote)
}
