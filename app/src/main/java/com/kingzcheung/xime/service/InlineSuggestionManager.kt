package com.kingzcheung.xime.service

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Size
import android.view.SurfaceControl
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.widget.inline.InlineContentView
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kingzcheung.xime.R
import java.util.concurrent.Executor
import com.kingzcheung.xime.platform.AndroidPlatform

/**
 * 进程内共享的 InlineSuggestion 视图缓存。
 *
 * [InlineSuggestion.inflate] 对同一个对象实例只能调用一次，重复调用会抛出
 * `IllegalStateException("Already called #inflate()")`。这里按对象缓存已
 * inflate 的 [InlineContentView]，跨重组/进出组合复用，并在建议更新或清除时
 * 释放旧视图对应的 surface。
 */
internal class InlineSuggestionKey(val suggestion: InlineSuggestion) {
    override fun equals(other: Any?): Boolean =
        this === other || (other is InlineSuggestionKey && suggestion === other.suggestion)
    override fun hashCode(): Int = System.identityHashCode(suggestion)
}

internal object InlineSuggestionViews {
    // Android 14+ 上 InlineSuggestion.inflate() 会修改参与自身 hashCode() 的内部字段（#834/#920）；
    // 必须按实例引用身份作为键，否则异步 inflate 回调及重组读取会因哈希变化而丢失已生成的视图。
    val views = mutableStateMapOf<InlineSuggestionKey, InlineContentView?>()

    operator fun get(suggestion: InlineSuggestion): InlineContentView? =
        views[InlineSuggestionKey(suggestion)]

    fun contains(suggestion: InlineSuggestion): Boolean =
        views.containsKey(InlineSuggestionKey(suggestion))

    /**
     * 候选栏现在的样子，由键盘报上来（[CandidateBar] 每次重组时更新）；下次向系统要建议时按它画胶囊。
     * 字色、强调色用键盘真正在用的颜色（背景图、玻璃下的字色和主题表里的不一定一样）；
     * [chipMaxWidthPx] 是「<」和收起键之间那块的宽度：一条建议最宽到这里，不会伸出去压住收起键（12-02）。
     * 0 表示还没报过，用主题表的颜色和按屏宽估的宽度。
     */
    @Volatile var textColorArgb: Int = 0
    @Volatile var accentColorArgb: Int = 0
    @Volatile var chipMaxWidthPx: Int = 0

    private val inflateExecutor: Executor =
        Executor { command -> Handler(Looper.getMainLooper()).post(command) }

    /**
     * 这条建议向系统要好后的宽度（像素）：系统把实际大小写在 View 的 layoutParams 里；
     * 还没要好是 null，宽度不明（不是正数）时按 [Int.MAX_VALUE]，分页时会单独占一页。
     */
    fun inflatedWidth(suggestion: Any?): Int? {
        val real = suggestion as? InlineSuggestion ?: return null
        val view = views[InlineSuggestionKey(real)] ?: return null
        return view.layoutParams?.width?.takeIf { it > 0 } ?: Int.MAX_VALUE
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun inflate(suggestion: InlineSuggestion, context: Context, size: Size) {
        val key = InlineSuggestionKey(suggestion)
        if (views.containsKey(key)) return
        // null 表示已向系统请求。撤下建议时会移除此项，迟到的回调不能把它加回来。
        views[key] = null
        suggestion.inflate(context, size, inflateExecutor) { contentView ->
            if (views.containsKey(key)) views[key] = contentView
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun retain(keep: Collection<InlineSuggestion>) {
        val keepSet = keep.mapTo(HashSet()) { InlineSuggestionKey(it) }
        views.keys.filter { it !in keepSet }.forEach { release(it) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun releaseAll() {
        views.keys.toList().forEach { release(it) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun release(key: InlineSuggestionKey) {
        views.remove(key)?.surfaceControl?.let { sc ->
            SurfaceControl.Transaction().reparent(sc, null).apply()
        }
    }
}

class InlineSuggestionManager(private val context: Context) {

    var suggestions by mutableStateOf<List<InlineSuggestion>>(emptyList())
        private set

    var isAvailable: Boolean = false
        private set

    var candidateTextColorArgb: Int = Color.BLACK
    var isDarkTheme: Boolean = false

    @RequiresApi(Build.VERSION_CODES.R)
    fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? {
        return try {
            val textColor = InlineSuggestionViews.textColorArgb.takeIf { it != 0 } ?: candidateTextColorArgb
            val altTextColor = (textColor and 0x00FFFFFF) or (0x99 shl 24)
            // 和剪贴板胶囊同一个样子（他 12-02「剪贴板怎么做 密码就怎么做」）：两头圆、强调色细边、淡淡的强调色底。
            // 只能整张染一个色，所以描边和底的深浅写在图里（见 bg_inline_suggestion_*）。
            val accent = InlineSuggestionViews.accentColorArgb.takeIf { it != 0 } ?: textColor
            val chipDrawable = if (isDarkTheme) {
                R.drawable.bg_inline_suggestion_dark
            } else {
                R.drawable.bg_inline_suggestion_light
            }
            val chipBg = Icon.createWithResource(context, chipDrawable).apply {
                setTint(accent)
            }
            val density = context.resources.displayMetrics.density
            val style = InlineSuggestionUi.newStyleBuilder()
                .setSingleIconChipStyle(
                    ViewStyle.Builder()
                        .setBackgroundColor(Color.TRANSPARENT)
                        .setPadding(0, 0, 0, 0)
                        .build()
                )
                .setChipStyle(
                    ViewStyle.Builder()
                        .setBackground(chipBg)
                        .setPadding((12 * density).toInt(), 0, (12 * density).toInt(), 0)
                        .build()
                )
                .setTitleStyle(
                    TextViewStyle.Builder()
                        .setTextColor(textColor)
                        .setTextSize(15f)
                        .build()
                )
                .setSubtitleStyle(
                    TextViewStyle.Builder()
                        .setTextColor(altTextColor)
                        .setTextSize(12f)
                        .build()
                )
                .build()
            val styleBundle = UiVersions.newStylesBuilder()
                .addStyle(style)
                .build()
            // 按内容排宽，长账号、长邮箱也尽量整条显示（GitHub #117）；但最宽只到「<」和收起键之间那块，
            // 原来最宽到屏幕宽，长的一条伸出去盖住右边的收起键，字和按钮叠在一起（12-02 他的截图）。
            val screenWidth = context.resources.displayMetrics.widthPixels
            val maxChipWidth = InlineSuggestionViews.chipMaxWidthPx.takeIf { it > 0 }
                ?: (screenWidth - (2 * 64 + 24) * density).toInt()
            val spec = InlinePresentationSpec.Builder(
                Size(0, 0), Size(maxChipWidth.coerceIn((120 * density).toInt(), screenWidth), 400)
            ).setStyle(styleBundle).build()
            InlineSuggestionsRequest.Builder(listOf(spec))
                .setMaxSuggestionCount(InlineSuggestionsRequest.SUGGESTION_COUNT_UNLIMITED)
                .build()
        } catch (e: Throwable) {
            Log.w("InlineSuggestionManager", "onCreateInlineSuggestionsRequest failed", e)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        isAvailable = true
        val newSuggestions = response.inlineSuggestions
        // 空响应表示宿主撤销了建议（如用户开始输入），需清除旧建议
        if (newSuggestions.isEmpty() && suggestions.isEmpty()) {
            return true
        }
        suggestions = newSuggestions
        InlineSuggestionViews.retain(newSuggestions)
        return true
    }

    fun clear() {
        suggestions = emptyList()
        isAvailable = false
        if (AndroidPlatform.inlineSuggestions) {
            InlineSuggestionViews.releaseAll()
        }
    }
}
