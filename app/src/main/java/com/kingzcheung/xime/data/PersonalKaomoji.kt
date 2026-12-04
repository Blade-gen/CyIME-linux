package com.kingzcheung.xime.data

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import com.kingzcheung.xime.clipboard.VerificationCodeSmsReceiver
import com.kingzcheung.xime.settings.IncognitoState
import org.json.JSONArray

/** 用户主动保存的文字，和有条数上限的「最近」分开存。 */
internal object PersonalKaomoji {
    private const val KEY = "personal_kaomoji"
    val privateInput get() = IncognitoState.active || IncognitoState.passwordField

    fun get(context: Context): List<String> = RecentUsageStore.get(context, KEY)

    private fun ClipDescription.isPrivate() =
        extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true ||
            label == VerificationCodeSmsReceiver.CLIP_LABEL

    /** 只有用户点「从剪贴板添加」才读取一条纯文本预览。不要解析图片、URI 或 Intent。 */
    fun preview(context: Context): String? {
        if (privateInput) return null
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
        return try {
            if (clipboard.primaryClipDescription?.isPrivate() != false) return null
            val clip = clipboard.primaryClip ?: return null
            if (clip.itemCount != 1 || clip.description.isPrivate()) return null
            val item = clip.getItemAt(0)
            if (item.uri != null || item.intent != null) return null
            item.text?.takeIf { it.length <= 128 }?.toString()?.trim()?.takeIf(::valid)
        } catch (_: SecurityException) {
            null
        }
    }

    // "delete" 在表情面板是退格指令。不要把普通段落、换行和纯数字误存成颜文字。
    private fun valid(face: String) = face.isNotBlank() && face != "delete" &&
        face.codePointCount(0, face.length) <= 64 &&
        face.none { it.isISOControl() || it == '\u2028' || it == '\u2029' } &&
        face.any { !it.isLetterOrDigit() && !it.isWhitespace() }

    fun add(context: Context, face: String): List<String> {
        val previous = get(context)
        if (privateInput || !valid(face) || face in previous) return previous
        val next = listOf(face) + previous
        context.getSharedPreferences(ExpressionPanelMemory.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY, JSONArray(next).toString()).apply()
        return next
    }

    fun remove(context: Context, face: String): List<String> {
        val previous = get(context)
        if (face !in previous) return previous
        val next = previous - face
        val edit = context.getSharedPreferences(ExpressionPanelMemory.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY, JSONArray(next).toString())
        // 内置表情即使从「我的」移除，原有的使用记录也不应消失。
        if (KaomojiData.categories.none { face in it.faces }) {
            val key = RecentUsageStore.KEY_RECENT_KAOMOJI
            val recent = RecentUsageStore.get(context, key)
            if (face in recent) edit.putString(key, JSONArray(recent - face).toString())
        }
        edit.apply()
        return next
    }
}
