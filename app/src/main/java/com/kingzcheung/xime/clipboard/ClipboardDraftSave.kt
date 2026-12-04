package com.kingzcheung.xime.clipboard

internal enum class ClipboardDraftSaveResult(val errorMessage: String?) {
    ACCEPTED(null),
    EMPTY_TEXT("内容不能为空"),
    MISSING_ITEM("这条记录已不存在，修改内容仍保留在表单中"),
    TOO_LONG("内容过长，请缩短后保存"),
    FULL("剪贴板空间不足，请清理后重试"),
    FAILED("保存失败，内容仍保留在表单中，请重试"),
}

/** Validate a draft before dismissing its editor; ACCEPTED is not a persistence receipt. */
internal inline fun submitClipboardDraft(
    text: String,
    code: String,
    editingItemId: Long?,
    add: (String, String) -> Unit,
    update: (Long, String, String) -> Boolean,
): ClipboardDraftSaveResult {
    if (text.isBlank()) return ClipboardDraftSaveResult.EMPTY_TEXT
    if (editingItemId == null) {
        add(text, code.trim())
        return ClipboardDraftSaveResult.ACCEPTED
    }
    return if (update(editingItemId, text, code.trim())) {
        ClipboardDraftSaveResult.ACCEPTED
    } else {
        ClipboardDraftSaveResult.MISSING_ITEM
    }
}

/** One per open form, called on the UI thread. Repeated taps share the pending save. */
internal class ClipboardFormSubmission {
    private var saving = false

    suspend fun save(text: String, code: String, editingItemId: Long?,
        add: suspend (String, String) -> ClipboardDraftSaveResult,
        update: (Long, String, String) -> Boolean): ClipboardDraftSaveResult? {
        if (saving) return null
        saving = true
        return try {
            submitClipboardDraft(text, code, editingItemId, add = { body, trigger ->
                return add(body, trigger)
            }, update = update)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ClipboardDraftSaveResult.FAILED
        } finally {
            saving = false
        }
    }
}
