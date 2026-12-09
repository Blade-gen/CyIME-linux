package com.kingzcheung.xime.service

import com.kingzcheung.xime.rime.PinyinEditBuffer
import com.kingzcheung.xime.rime.editOffset
import com.kingzcheung.xime.rime.PinyinEditSession
import com.kingzcheung.xime.rime.PinyinEditDisplay
import com.kingzcheung.xime.ui.keyboard.isT9Schema
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** No InputConnection writes: only the unconfirmed Rime code can be edited. */
internal class ImePreeditEditor(private val service: XimeInputMethodService) {
    private val multiTap = com.kingzcheung.xime.rime.PinyinMultiTap()
    private var liveOwner: PinyinEditSession? = null
    private var liveSession: PinyinEditSession? = null

    private fun enqueue(schema: String, block: suspend () -> Unit) {
        val t9Queue = if (isT9Schema(schema)) service.keyboardCallbacks?.onT9RunLiteralInput else null
        if (t9Queue != null) t9Queue(block) else service.keyRouter.postRimeJob { block() }
    }

    fun open(reply: (PinyinEditSession?) -> Unit) {
        val state = service.uiState.value
        if (state.isAsciiMode || !PinyinEditBuffer.supports(state.currentSchemaId)) { reply(null); return }
        enqueue(state.currentSchemaId) {
            // Drain a preceding nine-key UI snapshot before reading its protected partial segments.
            withContext(Dispatchers.Main) { Unit }
            if (service.uiState.value.inputSessionId != state.inputSessionId ||
                service.uiState.value.currentSchemaId != state.currentSchemaId) return@enqueue
            val engine = service.rimeEngine
            val snapshot = engine.readPinyinEditSnapshot()
            val input = snapshot.getOrNull(0).orEmpty()
            val confirmed = snapshot.getOrNull(2)?.toIntOrNull()?.coerceIn(0, input.length) ?: 0
            val t9 = isT9Schema(state.currentSchemaId)
            val rawText = if (t9) t9EditReading(state.currentSchemaId, input, snapshot.getOrNull(4).orEmpty()) else input.drop(confirmed)
            val semicolon = !t9 && PinyinEditBuffer.keepsSemicolon(state.currentSchemaId)
            // 笔画编码里的通配符 * 是编码，留着（打开编辑条不能把它删掉）。
            val wildcard = !t9 && PinyinEditBuffer.isStrokeCode(state.currentSchemaId)
            val normalized = PinyinEditBuffer.normalized(rawText, PinyinEditBuffer.keepsCase(state.currentSchemaId), semicolon, wildcard)
            val unsupportedCode = rawText.any { it !in 'a'..'z' && it !in 'A'..'Z' && it != '\'' && !it.isWhitespace() && it != 'ü' &&
                !(semicolon && it == ';') && !(wildcard && it == '*') }
            val prefix = if (t9) service.t9PartialSegments.joinToString("") { it.text }
                else snapshot.getOrNull(3).orEmpty()
            val shownReading = snapshot.getOrNull(4).orEmpty().removePrefix(prefix).trim()
            val display = PinyinEditDisplay(normalized, if (t9) t9EditReading(state.currentSchemaId, input, shownReading) else shownReading, t9, includeAutomaticBoundaries = false, isMerged14 = com.kingzcheung.xime.settings.InputProfiles.describe(state.currentSchemaId).layout == com.kingzcheung.xime.settings.InputLayout.MERGED14, groups = com.kingzcheung.xime.settings.CustomKeyboardLayouts.forSchema(state.currentSchemaId)?.rows?.flatten() ?: if (com.kingzcheung.xime.settings.InputProfiles.describe(state.currentSchemaId).layout == com.kingzcheung.xime.settings.InputLayout.MERGED14) com.kingzcheung.xime.rime.merged14Groups else emptyList())
            val text = display.text
            // 编辑缓冲只放按键和手动分词号；自动分割只在编辑条上画成空格，退格删不到（12-06 用户定的规则）。
            // Merely opening/moving does not rewrite Rime or lock a nine-key translation; a real edit does.
            val breaks = editBreaks(state.currentSchemaId, t9, input, text, shownReading)
            val session = if (input.isEmpty() || text.isEmpty() || unsupportedCode) null
            else PinyinEditSession(state.inputSessionId, state.currentSchemaId, input,
                if (t9) "" else input.take(confirmed), prefix, text,
                if (t9) com.kingzcheung.xime.rime.mapCodeOffset(input, text, snapshot.getOrNull(1)?.toIntOrNull() ?: input.length) else display.displayOffset(((snapshot.getOrNull(1)?.toIntOrNull() ?: input.length) - confirmed).coerceIn(0, normalized.length)), t9, if (t9) engine.t9GetRemainingDigits() else "", service.uiState.value.t9RightCandidateSelectedCount,
                automaticBreaks = breaks)
            withContext(Dispatchers.Main) {
                if (service.uiState.value.inputSessionId == state.inputSessionId &&
                    service.uiState.value.currentSchemaId == state.currentSchemaId) {
                    if (unsupportedCode) android.widget.Toast.makeText(service, "请先选择左侧拼音，再编辑编码", android.widget.Toast.LENGTH_SHORT).show()
                    multiTap.reset()
                    liveOwner = session
                    liveSession = session
                    reply(session)
                }
            }
        }
    }

    /** Reuse the real keyboard. All edits share its FIFO and update composition immediately. */
    fun edit(owner: PinyinEditSession, key: String?, selection: Int?, replacement: String?, reply: (PinyinEditSession?) -> Unit) {
        val eventTime = android.os.SystemClock.uptimeMillis()
        enqueue(owner.schemaId) {
            val session = liveSession
            if (liveOwner !== owner || !owner.isActive() || session == null || !isOwnerCurrent(session)) {
                withContext(Dispatchers.Main) { reply(null) }; return@enqueue
            }
            var text = session.text
            var caret = (selection ?: session.caret).coerceIn(0, text.length)
            if (selection != null && key == null && replacement == null) caret = snapDoublePinyin(session, caret, 0)
            // 14 键：与编辑缓冲逐字对齐的按键（合并键大写），删改时跟着改，送进引擎的是它而不是显示的读音。
            val merged14 = !session.isT9 && com.kingzcheung.xime.settings.InputProfiles.describe(session.schemaId).layout ==
                com.kingzcheung.xime.settings.InputLayout.MERGED14
            var keys = if (merged14) com.kingzcheung.xime.rime.merged14KeysOf(text,
                session.expectedInput.drop(session.protectedInput.length)) ?: text else null
            // 编码中间点了 14 键的合并键（qw）：插在光标处，仍是合并键，不关掉编辑。
            val mergedTap = merged14 && key != null && com.kingzcheung.xime.rime.MergedLetterInput.isGroup(key, true)
            val letters = when {
                com.kingzcheung.xime.settings.InputProfiles.describe(session.schemaId).layout == com.kingzcheung.xime.settings.InputLayout.MERGED14 && key?.length == 1 ->
                    com.kingzcheung.xime.rime.merged14Groups.firstOrNull { it.first().toString() == key }
                else -> null
            }
            // A nine-key digit typed at the code caret is the same ambiguous key as one typed
            // at the end: rebuild the editable code as plain keys, never a fixed letter.
            // Backspace likewise removes the key before the caret, as it does at the end.
            val t9Key = session.isT9 && replacement == null && selection == null &&
                (key?.length == 1 && key[0] in '2'..'9' || key == "delete" && text.take(caret).any { it != '\'' })
            if (letters == null || replacement != null || selection != null) multiTap.reset()
            if (t9Key) {
                val edited = com.kingzcheung.xime.rime.editT9Keys(text, caret, key)
                text = edited.first
                caret = edited.second
            } else if (letters != null && replacement == null && selection == null) {
                val edited = multiTap.press(text, caret, letters, eventTime)
                keys = keys?.let { it.take(edited.second - 1) + edited.first[edited.second - 1] + it.drop(caret) }
                text = edited.first; caret = edited.second
            } else if (replacement != null) {
                text = if (session.isT9) PinyinEditBuffer.normalizedT9(replacement)
                    else PinyinEditBuffer.normalized(replacement, PinyinEditBuffer.keepsCase(session.schemaId),
                        PinyinEditBuffer.keepsSemicolon(session.schemaId), PinyinEditBuffer.isStrokeCode(session.schemaId))
                keys = keys?.let { text }
                caret = text.length
            } else if (key?.startsWith("preedit_cursor:") == true) {
                val movement = key.substringAfter(":")
                caret = when (movement) {
                    "start" -> 0
                    "end" -> text.length
                    // 点气泡、小签、整行打开编辑时点在第几个字母后面（11-23 用户反馈：原来总在最后）：
                    // 按屏上显示的拼音对到编辑缓冲里，对不上（纠错读音、别的方案）就留在原处。
                    else -> if (movement.startsWith("letters:")) {
                        val code = service.candidateState.value.shownPreedit(service.uiState.value.inputProfile)
                        movement.removePrefix("letters:").toIntOrNull()
                            ?.let { session.editOffset(code, com.kingzcheung.xime.rime.offsetAfterPreeditLetters(code, it)) }
                            ?.let { snapDoublePinyin(session, it.coerceIn(0, text.length), 0) } ?: caret
                    } else if (movement.startsWith("inline:")) {
                        val code = service.inlinePinyinText()
                            ?: service.candidateState.value.shownPreedit(service.uiState.value.inputProfile)
                        movement.removePrefix("inline:").toIntOrNull()?.let { session.editOffset(code, it) }
                            ?.let { snapDoublePinyin(session, it, 0) } ?: caret
                    } else (movement.toIntOrNull() ?: 0).let { step ->
                        snapDoublePinyin(session, (caret + step).coerceIn(0, text.length), step.coerceIn(-1, 1))
                    }
                }
            } else if (key == "delete") {
                if (caret > 0) { text = text.removeRange(caret - 1, caret); keys = keys?.removeRange(caret - 1, caret); caret-- }
                else if (if (session.isT9) session.protectedText.isEmpty() else session.protectedInput.isEmpty()) {
                    // 光标在编码最前面：编码里没有可删的，删输入框里编码前面的字，编码留着接着打
                    // （11-09 平板：原来删除键在这里没反应）。九键一样（#615：九键双拼删到编码最前面后删除键没反应）；
                    // 前面有已选好的字（protectedText）时不删，免得删掉还没上屏的字以外的东西。
                    withContext(Dispatchers.Main) {
                        if (owner.isActive() && isOwnerCurrent(session)) service.deleteBeforeComposition()
                        reply(session)
                    }
                    return@enqueue
                }
            } else if (key != null) {
                // 英文单词方案的编码分大小写：Shift 打的大写字母原样插进去。
                val insertion = if (session.isT9 && key == "1") "'"
                    else if (mergedTap) com.kingzcheung.xime.rime.merged14TapDisplay(key)
                    else if (PinyinEditBuffer.keepsCase(session.schemaId)) key else key.lowercase()
                val pressed = if (mergedTap) com.kingzcheung.xime.rime.merged14TapKey(key) else insertion
                keys = keys?.let { it.take(caret) + pressed + it.drop(caret) }
                text = text.take(caret) + insertion + text.drop(caret)
                caret += insertion.length
            }
            // 笔画编码的分词号连打、打在开头都算一个字（11-18），不合并、不去掉。
            if (text != session.text && !PinyinEditBuffer.isStrokeCode(session.schemaId)) {
                val merged = PinyinEditBuffer.mergeSeparators(text, caret)
                keys = keys?.let { PinyinEditBuffer.mergeSeparators(it, caret).first }
                text = merged.first
                caret = merged.second
                // 删光前面的音节后，开头剩下的分隔符没用：留着显示成「‘hao」（11-09 平板）。
                // 编码分大小写的方案（英文单词）里开头的撇号可能是单词本身的，不去掉。
                if (!PinyinEditBuffer.keepsCase(session.schemaId)) {
                    val trimmed = PinyinEditBuffer.dropLeadingSeparators(text, caret)
                    keys = keys?.let { PinyinEditBuffer.dropLeadingSeparators(it, caret).first }
                    text = trimmed.first
                    caret = trimmed.second
                }
            }
            val engine = service.rimeEngine
            val changed = text != session.text
            val result = engine.editPinyinAndReadState {
                // Candidates follow the caret. Merely moving it must not lock an ambiguous
                // nine-key reading, so only the engine caret moves; an edit rebuilds the keys first.
                if (session.isT9) (!changed || engine.applyT9PinyinEdit(session.expectedInput, text,
                    session.t9RemainingDigits, session.schemaId) { owner.isActive() && isOwnerCurrent(session) }) &&
                    engine.placeT9CodeCaret(com.kingzcheung.xime.rime.codeKeysBefore(text, caret),
                        if (changed) null else session.expectedInput, session.schemaId) { owner.isActive() && isOwnerCurrent(session) }
                else {
                    val engineText = if (changed) session.protectedInput + (com.kingzcheung.xime.settings.CustomKeyboardLayouts.find(session.schemaId)?.encode(text)
                        ?: keys?.takeIf { it.length == text.length } ?: text) else session.expectedInput
                    val engineCaret = if (changed) caret else PinyinEditDisplay(
                        session.expectedInput.drop(session.protectedInput.length), session.text, isMerged14 = com.kingzcheung.xime.settings.InputProfiles.describe(session.schemaId).layout == com.kingzcheung.xime.settings.InputLayout.MERGED14, groups = com.kingzcheung.xime.settings.CustomKeyboardLayouts.forSchema(session.schemaId)?.rows?.flatten() ?: if (com.kingzcheung.xime.settings.InputProfiles.describe(session.schemaId).layout == com.kingzcheung.xime.settings.InputLayout.MERGED14) com.kingzcheung.xime.rime.merged14Groups else emptyList()).rawOffset(caret)
                    // 光标在编码最前面时，候选按整段编码给：Rime 的光标放在 0 时前面没有编码，
                    // 候选是空的，空格选不了字（11-09 平板）。显示的光标仍在最前面。
                    val placedCaret = if (engineCaret == 0) engineText.length - session.protectedInput.length else engineCaret
                    engine.applyPinyinEdit(session.expectedInput, engineText,
                        session.protectedInput.length + placedCaret, session.protectedInput.length,
                        session.protectedText, session.schemaId, visibleReading = text) { owner.isActive() && isOwnerCurrent(session) }
                }
            }
            if (result == null) { withContext(Dispatchers.Main) { reply(null) }; return@enqueue }
            if (t9Key) {
                // Show the engine's reading of the plain keys, caret right after the new key.
                val display = PinyinEditDisplay(text, t9EditReading(session.schemaId, text,
                    result.preeditText.removePrefix(session.protectedText).trim()), true, includeAutomaticBoundaries = false)
                caret = display.displayOffset(caret)
                text = display.text
            }
            // 改了编码就按引擎新的读音重找自动分割；只挪光标时分割不变。九键引擎给的是整段读音；
            // 字母键盘光标后的键 Rime 原样回显，那一段沿用改之前的分界（mergeEditBreaks）。
            // 字母键盘按 Rime 自己的读音找：14 键光标在编码中间时显示用的读音是编辑缓冲本身，
            // 没有分割（12-07 平板 f6：zhedu| ma，前面的空格没了）。26 键两者本来一样。
            val breakReading = if (session.isT9) result.preeditText.removePrefix(session.protectedText).trim()
                else engine.rawPinyinEditReading()
            val breaks = if (!changed) session.automaticBreaks else editBreaks(session.schemaId, session.isT9,
                result.inputText, text, breakReading).let { fresh ->
                if (session.isT9 || caret >= text.length) fresh
                else com.kingzcheung.xime.rime.mergeEditBreaks(fresh, session.automaticBreaks, session.text, session.caret, text, caret)
            }
            val next = session.copy(expectedInput = result.inputText, text = text, caret = caret,
                t9RemainingDigits = if (session.isT9) engine.t9GetRemainingDigits() else "", automaticBreaks = breaks)
            liveSession = next
            withContext(Dispatchers.Main) {
                if (!owner.isActive() || !isOwnerCurrent(session)) return@withContext
                if (session.isT9) service.keyboardCallbacks?.onT9RefreshAfterPreeditEdit?.invoke()
                // A caret-only move leaves the host's text and composing span intact.
                // 改字/退格且光标在编码中间时，把写组合区与放回光标合进同一批编辑，避免光标在编码末尾闪一下再跳回。
                val restoreInlineCaret = key?.startsWith("preedit_cursor:inline:") != true
                val batchIc = if (changed && restoreInlineCaret && !service.uiState.value.inputTarget.isInternal &&
                    service.inlinePinyinText() != null) service.currentInputConnection else null
                batchIc?.beginBatchEdit()
                try {
                    service.sessionController.updateUIWithResult(result, updateInputBoxComposition = changed)
                    // A host drag has already placed the cursor. Replaying queued positions here
                    // would pull the handle backwards while the user is still dragging it.
                    if (restoreInlineCaret) service.showInlineEditCaret(next)
                } finally {
                    batchIc?.endBatchEdit()
                }
                reply(next)
            }
        }
    }

    /**
     * 双拼只挪光标时落到音节分界（[com.kingzcheung.xime.rime.snapDoublePinyinCaret]）。读音取引擎当前的，
     * 去掉已经选好的字。别的方案原样返回。
     */
    private fun snapDoublePinyin(session: PinyinEditSession, caret: Int, direction: Int): Int {
        if (session.isT9) return if (com.kingzcheung.xime.settings.DoublePinyinSchemes.isT9(session.schemaId))
            com.kingzcheung.xime.rime.snapT9DoublePinyinCaret(session.text, caret, direction, session.automaticBreaks) else caret
        if (com.kingzcheung.xime.settings.InputProfiles.describe(session.schemaId).scheme !=
            com.kingzcheung.xime.settings.InputScheme.DOUBLE_PINYIN) return caret
        val snapshot = service.rimeEngine.readPinyinEditSnapshot()
        val reading = snapshot.getOrNull(4).orEmpty().removePrefix(snapshot.getOrNull(3).orEmpty())
            .removePrefix(session.protectedText).trim()
        return com.kingzcheung.xime.rime.snapDoublePinyinCaret(session.text, reading,
            com.kingzcheung.xime.settings.DoublePinyinSchemes.find(session.schemaId), caret, direction)
    }

    /**
     * 编辑条里九键编码的显示：九键全拼就是引擎的读音（一个字母一个键）；九键双拼的读音是全拼、一个字两个键，
     * 换成双拼键字母（#615），换不出来时显示按过的数字，保证一个字符对一个键。读音里有已选的汉字时原样。
     */
    private fun t9EditReading(schemaId: String, keys: String, reading: String): String {
        if (!com.kingzcheung.xime.settings.DoublePinyinSchemes.isT9(schemaId)) return reading.replace(" ", "")
        com.kingzcheung.xime.rime.t9DoublePinyinKeys(keys, reading,
            com.kingzcheung.xime.settings.DoublePinyinSchemes.find(schemaId))?.let { codes ->
            // 双拼键串按音节还原了分界，仅把手动分词带入编辑缓冲。
            val breaks = reading.filter { it == ' ' || it == '\'' }
            return buildString {
                var index = 0
                for (c in codes) {
                    if (c != '\'') append(c)
                    else if (breaks.getOrNull(index++) == '\'') append(c)
                }
                if (reading.endsWith('\'')) append('\'')
            }
        }
        val digits = keys.filter { it != '\'' && !it.isWhitespace() }
        return if (digits.isNotEmpty() && digits.all { it in '2'..'9' } && reading.all { it.code < 128 }) digits else reading
    }

    /**
     * 编辑条上要画成空格的自动分割（第几个键后面），见 [PinyinEditSession.automaticBreaks]。[keys] 是引擎的原始输入，
     * [text] 是编辑缓冲，[reading] 是去掉已选字后的引擎读音。读音和按键对不上（纠错读音、双拼显示全拼等）时不画。
     */
    private fun editBreaks(schemaId: String, t9: Boolean, keys: String, text: String, reading: String): List<Int> {
        if (reading.isEmpty() || reading.any { it.code > 0x7f && it != 'ü' && it != 'Ü' } ||
            PinyinEditBuffer.isStrokeCode(schemaId)) return emptyList()
        if (t9 && com.kingzcheung.xime.settings.DoublePinyinSchemes.isT9(schemaId)) {
            val codes = com.kingzcheung.xime.rime.t9DoublePinyinKeys(keys, reading,
                com.kingzcheung.xime.settings.DoublePinyinSchemes.find(schemaId)) ?: return emptyList()
            if (codes.count { it != '\'' } != text.count { it != '\'' }) return emptyList()
            return com.kingzcheung.xime.rime.t9DoublePinyinEditBreaks(codes, reading)
        }
        val profile = com.kingzcheung.xime.settings.InputProfiles.describe(schemaId)
        val groups = com.kingzcheung.xime.settings.CustomKeyboardLayouts.forSchema(schemaId)?.rows?.flatten()
            ?: if (profile.layout == com.kingzcheung.xime.settings.InputLayout.MERGED14) com.kingzcheung.xime.rime.merged14Groups else emptyList()
        fun plain(c: Char) = if (c == 'ü' || c == 'Ü') 'v' else c.lowercaseChar()
        return com.kingzcheung.xime.rime.automaticEditBreaks(text, reading) { a, b ->
            when {
                t9 -> com.kingzcheung.xime.rime.t9KeyOf(plain(a)) == com.kingzcheung.xime.rime.t9KeyOf(plain(b))
                groups.isNotEmpty() -> com.kingzcheung.xime.rime.groupRepresentative(plain(a), groups) ==
                    com.kingzcheung.xime.rime.groupRepresentative(plain(b), groups)
                else -> plain(a) == plain(b)
            }
        }
    }

    private fun isOwnerCurrent(session: PinyinEditSession): Boolean = service.uiState.value.let {
        it.inputSessionId == session.inputSessionId && it.currentSchemaId == session.schemaId && !it.isAsciiMode &&
            (!session.isT9 || (it.t9RightCandidateSelectedCount == session.t9SelectionCount &&
                service.t9PartialSegments.joinToString("") { part -> part.text } == session.protectedText))
    }

}
