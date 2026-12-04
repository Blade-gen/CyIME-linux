package com.kingzcheung.xime.ui.keyboard

import android.os.Build
import android.util.Size
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InlineSuggestion
import android.widget.inline.InlineContentView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.kingzcheung.xime.service.InlineSuggestionViews
import com.kingzcheung.xime.platform.AndroidPlatform

/**
 * 一条自动填充建议。
 *
 * [maxWidthPx]：最宽这么多（像素），多出来的裁掉。建议是贴在单独图层上的，Compose 外面的裁剪管不到它，
 * 只有它自己这个 View 的边界能裁住，所以宽度要在这里限住（12-02：长账号伸出去盖住收起键）。
 * [shown]：false 时把那层图藏起来（横滑时没整条露出来的那条），View 和位置照旧留着，滑进来再显示。
 */
@Composable
fun InlineSuggestionView(
    suggestion: Any?,
    modifier: Modifier = Modifier,
    maxWidthPx: Int = 0,
    shown: Boolean = true,
) {
    if (!AndroidPlatform.inlineSuggestions) return

    val realSuggestion = suggestion as? InlineSuggestion ?: return
    val context = LocalContext.current
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier) {
        val targetHeightPx = with(density) { maxHeight.toPx().toInt() }

        // InlineSuggestion#inflate 对同一对象只能调用一次（平台限制），
        // 已 inflate 的结果由进程级缓存保存，避免重组/进出组合时重复 inflate 崩溃。
        // 宽度按内容（WRAP_CONTENT）：原来每条固定 180dp，账号、邮箱长一点就被截掉（GitHub #117）。
        // 最宽多少由请求建议时的 InlinePresentationSpec 定（InlineSuggestionManager，按「<」和收起键之间的宽度）。
        LaunchedEffect(realSuggestion) {
            InlineSuggestionViews.inflate(
                realSuggestion,
                context,
                Size(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, targetHeightPx),
            )
        }

        val view = InlineSuggestionViews.views[realSuggestion]
        if (view != null) {
            val widthLimit = if (maxWidthPx > 0) Modifier.widthIn(max = with(density) { maxWidthPx.toDp() }) else Modifier
            key(System.identityHashCode(realSuggestion)) {
                AndroidView(
                    factory = { view },
                    modifier = Modifier.fillMaxHeight().then(widthLimit),
                    onRelease = { it.showSurface(false) },
                    update = { it.showSurface(shown) },
                )
            }
        }
    }
}

/**
 * 藏起、放出建议那层图。只设外面的 View 不够：SurfaceView 只看它自己的可见性，
 * 父 View 藏了，那层图照样浮在键盘上面。所以连里面的 SurfaceView 一起设。
 */
@RequiresApi(Build.VERSION_CODES.R)
private fun InlineContentView.showSurface(shown: Boolean) {
    val visibility = if (shown) View.VISIBLE else View.INVISIBLE
    if (this.visibility != visibility) this.visibility = visibility
    fun walk(group: ViewGroup) {
        for (i in 0 until group.childCount) {
            when (val child = group.getChildAt(i)) {
                is SurfaceView -> if (child.visibility != visibility) child.visibility = visibility
                is ViewGroup -> walk(child)
            }
        }
    }
    walk(this)
}
