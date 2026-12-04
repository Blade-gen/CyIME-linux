package com.kingzcheung.xime.ui.keyboard

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 折叠屏的折痕（铰链）在输入法窗口里的位置，单位 dp，原点是窗口左上角；没有折痕或读不到时 [KeyboardFoldState.fold] 为 null。
 * 由服务从 Jetpack WindowManager 的 FoldingFeature 换算（[com.kingzcheung.xime.service.KeyboardFoldWatcher]）。
 */
internal data class KeyboardFold(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    /** 输入法窗口宽、高（dp），和折痕同一坐标系。 */
    val windowWidth: Float,
    val windowHeight: Float,
    /** 折痕竖着：屏幕分成左右两块（书本式折叠屏内屏竖着拿）。 */
    val vertical: Boolean,
    /** 半折（帐篷、桌面姿态）；摊平是 false。 */
    val halfOpened: Boolean,
)

/** 当前折痕；Compose 里读会跟着姿态变化重组（打开、合上、半折）。 */
internal object KeyboardFoldState {
    var fold by mutableStateOf<KeyboardFold?>(null)
}

/**
 * 折叠屏上键盘怎么摆（12-04 他转来的三星内屏截图）：
 * - 竖折痕 + 分体：两半各自居中在折痕两边那半块屏，外侧留白，谁也不压折痕；
 * - 横折痕 + 半折（翻盖机立在桌上）：键盘铺满折痕以下的下半屏，应用在上半屏。
 * 尺寸都是 dp。
 */
internal object FoldKeyboardGeometry {
    /**
     * 自动缝宽时每半占较窄那块屏的比例：截图里三星每半 683px / 半屏 960px ≈ 0.71。
     * 比原来「两半贴边、缝 12%」的键窄一些，两边都有留白，拇指够得着外侧的键。
     */
    const val DEFAULT_HALF_PANEL_FRACTION = 0.72f

    /** 折痕离窗口中线超过这个比例（相对窗口宽或高）不当作折叠屏的两半（例如三折叠只露一块、副屏）。 */
    private const val MAX_FOLD_OFFCENTER = 0.2f

    /**
     * 分体键盘横跨竖折痕时，折痕左右两块屏的宽（dp）：键盘区 [areaLeft]..[areaRight]（窗口坐标）。
     * 没有竖折痕、折痕不在键盘区中间附近、键盘没铺满窗口（悬浮、自由窗口）时为 null。
     */
    fun splitPanels(fold: KeyboardFold?, areaLeft: Float, areaRight: Float): Pair<Float, Float>? {
        if (fold == null || !fold.vertical) return null
        val width = areaRight - areaLeft
        if (!width.isFinite() || width <= 0f || fold.windowWidth <= 0f) return null
        // 只认铺满窗口的分体（固定键盘）：两边让开挖孔、导航栏的几十 dp 不算没铺满。
        if (width < fold.windowWidth * 0.85f) return null
        val middle = (fold.left + fold.right) / 2f
        if (kotlin.math.abs(middle - (areaLeft + areaRight) / 2f) > width * MAX_FOLD_OFFCENTER) return null
        val left = fold.left - areaLeft
        val right = areaRight - fold.right
        return if (left > 0f && right > 0f) left to right else null
    }

    /**
     * 两半居中在各自那块屏时，键盘区左右两侧要多留的白（dp）。每半键区宽 [halfWidth]，两半外侧原有 [gutter] 留边。
     * 某一边放不下（半边比那块屏还宽）时那边不留白；两边都不用留时返回 null（键盘照原样）。
     */
    fun centeredSides(panels: Pair<Float, Float>, halfWidth: Float, gutter: Float): Pair<Float, Float>? {
        if (!halfWidth.isFinite() || halfWidth <= 0f) return null
        val left = ((panels.first - halfWidth) / 2f - gutter).coerceAtLeast(0f)
        val right = ((panels.second - halfWidth) / 2f - gutter).coerceAtLeast(0f)
        return if (left < 0.5f && right < 0.5f) null else left to right
    }

    /** 分体每半键区宽（dp）：整宽 [width] 去掉两边留边和中缝（[gapFraction] × 宽）再对半。 */
    fun halfWidth(width: Float, gapFraction: Float, gutter: Float): Float =
        ((width - 2f * gutter - gapFraction * width) / 2f).coerceAtLeast(0f)

    /**
     * 两侧留白 [sides] 以后，中缝占变窄后键盘区的比例：每半键区宽和不留白时一样（键大小不变，只是挪到各自那块屏中间）。
     */
    fun gapAfterSides(width: Float, gapFraction: Float, gutter: Float, sides: Pair<Float, Float>): Float {
        val inner = width - sides.first - sides.second
        if (inner <= 0f) return gapFraction
        val gap = inner - 2f * gutter - 2f * halfWidth(width, gapFraction, gutter)
        return (gap / inner).coerceIn(0f, 1f)
    }

    /**
     * 折叠屏分体的自动缝宽（占整宽比例）：每半占较窄那块屏的 [DEFAULT_HALF_PANEL_FRACTION]。
     * 这里的「缝」和平常一样指两半之外的全部空余，居中后一部分变成外侧留白。
     */
    fun defaultGap(width: Float, gutter: Float, panels: Pair<Float, Float>): Float {
        val half = minOf(panels.first, panels.second) * DEFAULT_HALF_PANEL_FRACTION
        return ((width - 2f * gutter - 2f * half) / width).coerceAtLeast(0f)
    }

    /**
     * 半折立在桌上（横折痕、半折）时固定键盘卡片的高（dp）：折痕下沿到窗口底，去掉卡片下面的留白和导航条 [bottomSpace]。
     * 不是这种姿态、折痕不在屏幕中间附近、算出来太矮时为 null（照用户设的高度）。
     */
    fun tabletopKeyboardHeight(fold: KeyboardFold?, bottomSpace: Float): Int? {
        if (fold == null || fold.vertical || !fold.halfOpened || fold.windowHeight <= 0f) return null
        val middle = (fold.top + fold.bottom) / 2f
        if (kotlin.math.abs(middle - fold.windowHeight / 2f) > fold.windowHeight * MAX_FOLD_OFFCENTER) return null
        val height = fold.windowHeight - fold.bottom - bottomSpace.coerceAtLeast(0f)
        return height.toInt().takeIf { it >= 120 }
    }
}

/**
 * 分体九键（他 12-04：「九宫格的时候这个就作为分体键盘的样式」）两半的位置，dp，原点是键盘区左边：
 * 每半宽 [half]，左半从 [leftX]、右半从 [rightX] 开始，[middle] 是中缝（折叠屏上是折痕）正中，对调按钮放这里。
 */
internal data class T9SplitPlacement(val half: Float, val leftX: Float, val rightX: Float, val middle: Float) {
    companion object {
        /** 折叠屏内屏：两半一样大（较窄那块屏的 72%），各自居中在折痕两边那块屏。 */
        fun fold(width: Float, panels: Pair<Float, Float>): T9SplitPlacement {
            val (left, right) = panels
            val half = minOf(left, right) * FoldKeyboardGeometry.DEFAULT_HALF_PANEL_FRACTION
            return T9SplitPlacement(half, (left - half) / 2f, width - right + (right - half) / 2f,
                left + (width - left - right) / 2f)
        }

        /** 其他够宽的屏（平板、手机横屏）：和 26 键分体一样两半贴着左右留边，中缝宽 [gapFraction] × 宽（同一个缝宽设置）。 */
        fun edges(width: Float, gutter: Float, gapFraction: Float): T9SplitPlacement {
            val half = FoldKeyboardGeometry.halfWidth(width, gapFraction, gutter)
            return T9SplitPlacement(half, gutter, width - gutter - half, width / 2f)
        }
    }
}
