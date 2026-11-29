package com.kingzcheung.xime.ui.keyboard

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * 手柄、电视遥控器、车机方向键打字（1.16，用户 11-29「拿着手柄就能打完一句话」）。
 *
 * 不为每个布局写走法：每个能按的东西（键、九键左栏的每一项、候选、展开页的候选）登记自己在窗口里的位置，
 * 方向键按位置走到旁边那个；A 在焦点中心模拟一次手指按下、松开，所以键原有的点按、长按、连删、滑动菜单都照旧。
 * 只在主线程读写。
 */

/** 窗口坐标里的一个框（像素）。单元测试不依赖 Android 和 Compose 的类。 */
internal data class GamepadBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val cx: Float get() = (left + right) / 2f
    val cy: Float get() = (top + bottom) / 2f
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isEmpty: Boolean get() = width <= 0.5f || height <= 0.5f
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
}

internal enum class GamepadDirection(val dx: Int, val dy: Int) {
    LEFT(-1, 0), RIGHT(1, 0), UP(0, -1), DOWN(0, 1);
    val horizontal: Boolean get() = dx != 0
    val sign: Int get() = dx + dy
}

/** 登记的是什么：起点只在 [KEY] 里找；候选、左栏项照样能走到。 */
internal enum class GamepadTargetKind { KEY, RAIL, CANDIDATE }

/** 有专门用处的那几个：候选栏右边的展开箭头（在候选栏里再往上走就是按它）。 */
internal enum class GamepadRole { EXPAND }

/**
 * 从 [current] 往 [direction] 走一格落到哪个（不循环，走到边返回 null）。
 *
 * 左右：上下和当前框重叠一半以上的那些里，横向最近的（同一行紧挨着的键）。
 * 上下：先找最近的上一行或下一行（中心离得最近的那排），再在这排里挑横向离 [anchorX] 最近的——
 * [anchorX] 是上下走时记住的列，从空格往上回到进来时的那一列，从候选栏往下回到原来那一列。
 */
internal fun <T> nextGamepadTarget(current: GamepadBox, targets: List<Pair<T, GamepadBox>>,
                                   direction: GamepadDirection, anchorX: Float = current.cx): T? {
    val others = targets.filter { !it.second.isEmpty && it.second != current }
    if (direction.horizontal) {
        return others.mapNotNull { (target, box) ->
            val overlap = min(box.bottom, current.bottom) - max(box.top, current.top)
            if (overlap < 0.5f * min(box.height, current.height)) return@mapNotNull null
            val gap = (box.cx - current.cx) * direction.dx
            if (gap <= 1f) return@mapNotNull null
            target to (gap + abs(box.cy - current.cy) * 0.5f)
        }.minByOrNull { it.second }?.first
    }
    val ahead = others.filter { (_, box) ->
        val dy = (box.cy - current.cy) * direction.dy
        // 大半在当前框的上边（或下边）才算上一行，同一行里高矮不一的键不算。
        dy > 1f && if (direction.dy < 0) box.bottom <= current.top + current.height * 0.5f
        else box.top >= current.bottom - current.height * 0.5f
    }
    // 最近的一排先在左右和当前框有重叠的那些里找：九键左栏四格和三排数字键不对齐，
    // 不这样的话从 7 往上会落到左栏的「？」（它的中心比 4 近）。没有重叠的再放宽到全部。
    val aligned = ahead.filter { (_, box) -> min(box.right, current.right) - max(box.left, current.left) > 0f }
    val nearest = aligned.ifEmpty { ahead }.minByOrNull { abs(it.second.cy - current.cy) } ?: return null
    val band = max(nearest.second.height, 1f) * 0.5f
    val row = ahead.filter { abs(it.second.cy - nearest.second.cy) <= band }
    return row.minWithOrNull(compareBy<Pair<T, GamepadBox>> { (_, box) ->
        when {
            anchorX < box.left -> box.left - anchorX
            anchorX > box.right -> anchorX - box.right
            else -> 0f
        }
    }.thenBy { abs(it.second.cx - anchorX) })?.first
}

/**
 * 进候选栏时落在哪：和 [entered] 同一排、整个露在 [bar] 里（没有 [bar] 就不限）的那些里最左边的，也就是看得见的首选。
 * 一个都不满足返回 null。
 */
internal fun <T> firstVisibleInRow(candidates: List<Pair<T, GamepadBox>>, entered: GamepadBox, bar: GamepadBox?): T? =
    candidates.filter { (_, box) ->
        !box.isEmpty && abs(box.cy - entered.cy) <= max(entered.height, 1f) * 0.5f &&
            (bar == null || box.left >= bar.left - 1f && box.right <= bar.right + 1f)
    }.minByOrNull { it.second.left }?.first

/** 起点：按键分成行，取中间那行（26 键 ASDF 行、九键 456 行），行里离键盘横向中心最近的键（G、5）。 */
internal fun <T> gamepadStartTarget(keys: List<Pair<T, GamepadBox>>): T? {
    val live = keys.filter { !it.second.isEmpty }
    if (live.isEmpty()) return null
    val rows = mutableListOf<MutableList<Pair<T, GamepadBox>>>()
    for (key in live.sortedBy { it.second.cy }) {
        val row = rows.lastOrNull()
        if (row != null && abs(row.first().second.cy - key.second.cy) <= row.first().second.height * 0.5f) row += key
        else rows += mutableListOf(key)
    }
    val middle = rows[(rows.size - 1) / 2]
    val centerX = (live.minOf { it.second.left } + live.maxOf { it.second.right }) / 2f
    return middle.minWithOrNull(compareBy<Pair<T, GamepadBox>> { abs(it.second.cx - centerX) }
        .thenBy { it.second.cx })?.first
}

/** 面板盖在键盘上时（展开候选 1、符号表情剪贴板 2），只在最上面一层里走。 */
internal val LocalGamepadLayer = compositionLocalOf { 0 }

internal object GamepadFocus {
    private class Target(val token: Any, var layer: Int, var kind: GamepadTargetKind, var role: GamepadRole? = null) {
        var coordinates: LayoutCoordinates? = null
        var reveal: (() -> Unit)? = null
        fun box(): GamepadBox? = coordinates?.takeIf { it.isAttached }?.let {
            val origin = it.positionInWindow()
            GamepadBox(origin.x, origin.y, origin.x + it.size.width, origin.y + it.size.height).takeIf { box -> !box.isEmpty }
        }
    }

    private class Region(val horizontal: Boolean, var layer: Int, var state: ScrollableState,
                         var scroll: ((Float) -> Unit)? = null) {
        var coordinates: LayoutCoordinates? = null
        fun box(): GamepadBox? = coordinates?.takeIf { it.isAttached }?.let {
            val origin = it.positionInWindow()
            GamepadBox(origin.x, origin.y, origin.x + it.size.width, origin.y + it.size.height)
        }
    }

    private val targets = LinkedHashMap<Any, Target>()
    private val regions = LinkedHashMap<Any, Region>()
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    /** 设置「手柄操作」：关着时键不登记，什么都不画。 */
    var enabled by mutableStateOf(true)
    /** 手柄模式：按了手柄的键才进，手指一碰屏幕就出。 */
    var active by mutableStateOf(false)
        private set
    /** 焦点框画在哪个上；键在画的时候读，换焦点只重画不重组。 */
    var focused by mutableStateOf<Any?>(null)
        private set

    private var anchorX = Float.NaN
    private var anchorLayer = -1
    /** 焦点上次在哪（窗口坐标中心）：键盘重新出来、换了布局时回到最近的那个键。 */
    private var lastCenter: Offset? = null
    /** 每层上次停在哪：展开页、面板关掉后回到原来的键。 */
    private val layerFocus = HashMap<Int, Any>()
    private var refocusPosted = false
    /** 键盘上最后停过的键：在候选栏里选完、不打字了，回到这里接着打。 */
    private var lastKey: Any? = null

    fun register(token: Any, layer: Int, kind: GamepadTargetKind, role: GamepadRole? = null) {
        val target = targets.getOrPut(token) { Target(token, layer, kind) }
        target.layer = layer
        target.kind = kind
        target.role = role
        if (active) {
            val focusedLayer = focused?.let { targets[it]?.layer } ?: -1
            if (layer > focusedLayer) postRefocus()
        }
    }

    fun place(token: Any, coordinates: LayoutCoordinates) { targets[token]?.coordinates = coordinates }
    fun reveal(token: Any, action: () -> Unit) { targets[token]?.reveal = action }

    fun remove(token: Any) {
        val target = targets.remove(token) ?: return
        if (token === focused) {
            target.box()?.let { lastCenter = Offset(it.cx, it.cy) }
            focused = null
            if (active) postRefocus()
        }
    }

    fun registerRegion(token: Any, horizontal: Boolean, layer: Int, state: ScrollableState, scroll: (Float) -> Unit) {
        val region = regions.getOrPut(token) { Region(horizontal, layer, state) }
        region.layer = layer
        region.state = state
        region.scroll = scroll
    }

    fun placeRegion(token: Any, coordinates: LayoutCoordinates) { regions[token]?.coordinates = coordinates }
    fun removeRegion(token: Any) { regions.remove(token) }

    /** 开着的面板（展开候选、符号表情菜单剪贴板）：里面没有能走到的东西时（菜单）也不让焦点留在下面的键上。 */
    private val openLayers = LinkedHashMap<Any, Int>()

    fun openLayer(token: Any, layer: Int) {
        openLayers[token] = layer
        if (active) postRefocus()
    }

    fun closeLayer(token: Any) {
        if (openLayers.remove(token) != null && active) postRefocus()
    }

    /** 现在有没有盖在键盘上的面板（B 先关它）。 */
    val panelOpen: Boolean get() = openLayers.isNotEmpty()

    private fun topLayer(): Int = maxOf(openLayers.values.maxOrNull() ?: 0,
        targets.values.filter { it.box() != null }.maxOfOrNull { it.layer } ?: 0)

    private fun liveTargets(layer: Int): List<Pair<Target, GamepadBox>> =
        targets.values.filter { it.layer == layer }.mapNotNull { target -> target.box()?.let { target to it } }

    /** 进手柄模式，焦点框出现在上次的位置（第一次在键盘中间）。 */
    fun activate() {
        if (!enabled) return
        active = true
        refocus()
    }

    /** 手指碰了屏幕、键盘收起：焦点框消失，位置留着下次用。 */
    fun deactivate() {
        if (!active) return
        focusedBox()?.let { lastCenter = Offset(it.cx, it.cy) }
        active = false
    }

    private fun postRefocus() {
        if (refocusPosted) return
        refocusPosted = true
        // 新面板的键这一帧还没量好位置，等布局完了再挑。
        handler.post { refocusPosted = false; if (active) refocus() }
    }

    private fun refocus() {
        val layer = topLayer()
        val live = liveTargets(layer)
        if (live.isEmpty()) {
            focusedBox()?.let { lastCenter = Offset(it.cx, it.cy) }
            focused = null
            return
        }
        val current = live.firstOrNull { it.first.token === focused }
        if (current != null) return
        val remembered = layerFocus[layer]?.let { token -> live.firstOrNull { it.first.token === token } }
        val target = remembered?.first ?: lastCenter?.let { center ->
            live.minByOrNull { (_, box) -> abs(box.cx - center.x) + abs(box.cy - center.y) }?.first
        } ?: gamepadStartTarget(live.filter { it.first.kind == GamepadTargetKind.KEY }.map { it.first to it.second })
            ?: live.minWithOrNull(compareBy<Pair<Target, GamepadBox>> { it.second.top }.thenBy { it.second.left })?.first
        setFocus(target, resetAnchor = true)
    }

    private fun setFocus(target: Target?, resetAnchor: Boolean) {
        focused = target?.token
        if (target == null) return
        layerFocus[target.layer] = target.token
        val box = target.box()
        if (box != null) {
            lastCenter = Offset(box.cx, box.cy)
            if (resetAnchor || anchorX.isNaN() || anchorLayer != target.layer) anchorX = box.cx
        }
        anchorLayer = target.layer
        if (target.kind == GamepadTargetKind.KEY && target.layer == 0) lastKey = target.token
        // 能滑的栏里的（候选、左栏）和面板里的（表情、展开页）选中时滑出来；键盘上的键本来就都看得见。
        if (target.kind != GamepadTargetKind.KEY || target.layer > 0) target.reveal?.invoke()
    }

    /** 方向键走一格。返回 false 是走到边了（不循环）。 */
    fun move(direction: GamepadDirection, allowScroll: Boolean = true): Boolean {
        if (!enabled) return false
        if (!active) { activate(); return true }
        val layer = topLayer()
        val live = liveTargets(layer)
        val current = live.firstOrNull { it.first.token === focused }
        if (current == null) { refocus(); return true }
        val anchor = if (direction.horizontal || anchorX.isNaN()) current.second.cx else anchorX
        val next = nextGamepadTarget(current.second, live.map { it.first to it.second }, direction, anchor)
        val nextBox = next?.let { target -> live.firstOrNull { it.first === target }?.second }
        // 在能滑的一栏里（候选栏、九键左栏、展开页）走到看得见的最后一个：先滑一格，再走过去。
        if (allowScroll) {
            val region = regions.values.firstOrNull { region ->
                region.horizontal == direction.horizontal && region.layer == layer &&
                    region.box()?.contains(current.second.cx, current.second.cy) == true
            }
            val regionBox = region?.box()
            val leavesRegion = nextBox == null || regionBox?.contains(nextBox.cx, nextBox.cy) != true
            val canScroll = region != null && if (direction.sign > 0) region.state.canScrollForward else region.state.canScrollBackward
            if (region != null && leavesRegion && canScroll) {
                val step = (if (direction.horizontal) current.second.width else current.second.height) * direction.sign
                region.scroll?.invoke(step)
                handler.postDelayed({ if (active) move(direction, allowScroll = false) }, SCROLL_SETTLE_MS)
                return true
            }
        }
        if (next == null) return false
        // 从键盘往上进候选栏：落在首选上（栏里看得见的最左边那个），栏不跟着滑；记着的列不变，往下还回原来的键。
        val entersBar = direction == GamepadDirection.UP && current.first.kind == GamepadTargetKind.KEY &&
            next.kind == GamepadTargetKind.CANDIDATE && nextBox != null
        val target = if (entersBar) firstCandidateInBar(live, layer, nextBox!!) ?: next else next
        setFocus(target, resetAnchor = direction.horizontal)
        return true
    }

    /** 和 [entered] 同一排、整个露在候选栏里的候选中最左边那个（展开箭头不算）。 */
    private fun firstCandidateInBar(live: List<Pair<Target, GamepadBox>>, layer: Int, entered: GamepadBox): Target? {
        val bar = regions.values.firstOrNull { it.horizontal && it.layer == layer && it.box()?.contains(entered.cx, entered.cy) == true }?.box()
        return firstVisibleInRow(live.filter { it.first.kind == GamepadTargetKind.CANDIDATE && it.first.role == null }
            .map { it.first to it.second }, entered, bar)
    }

    /**
     * LB / RB：最上层能滑的那一栏滑一屏（候选栏左右、展开页上下）。焦点在哪一栏里就滑哪一栏。
     * 返回 false 是没有能滑的。
     */
    fun page(forward: Boolean): Boolean {
        val layer = topLayer()
        val focusBox = focusedBox()
        val candidates = regions.values.filter { it.layer == layer && it.box() != null }
        val region = candidates.firstOrNull { region -> focusBox != null && region.box()!!.contains(focusBox.cx, focusBox.cy) }
            ?: candidates.firstOrNull() ?: return false
        if (forward && !region.state.canScrollForward || !forward && !region.state.canScrollBackward) return false
        val box = region.box() ?: return false
        val length = if (region.horizontal) box.width else box.height
        region.scroll?.invoke(length * 0.8f * if (forward) 1 else -1)
        // 焦点在这一栏里：滑完落到同一位置上那个。
        if (active && focusBox != null && region.box()?.contains(focusBox.cx, focusBox.cy) == true) {
            lastCenter = Offset(focusBox.cx, focusBox.cy)
            handler.postDelayed({ if (active) { focused = null; refocusNear(layer) } }, SCROLL_SETTLE_MS)
        }
        return true
    }

    private fun refocusNear(layer: Int) {
        val center = lastCenter ?: return refocus()
        val live = liveTargets(layer)
        setFocus(live.minByOrNull { (_, box) -> abs(box.cx - center.x) + abs(box.cy - center.y) }?.first, resetAnchor = true)
    }

    /** 回到键盘上最后停过的那个键（候选上屏、编码打完以后）。 */
    fun returnToKeys() {
        if (!active) return
        val target = lastKey?.let { targets[it] }?.takeIf { it.layer == topLayer() && it.box() != null } ?: return
        setFocus(target, resetAnchor = true)
    }

    /** 最上层里有这个用处的那个在哪（窗口坐标）。 */
    fun roleBox(role: GamepadRole): GamepadBox? {
        val layer = topLayer()
        return targets.values.firstOrNull { it.role == role && it.layer == layer }?.box()
    }

    /** 焦点所在的框（窗口坐标），A 在它中心模拟按下。 */
    fun focusedBox(): GamepadBox? = focused?.let { targets[it]?.box() }

    /** 焦点在候选上（候选栏、展开页）：B 先回到键盘上。 */
    fun focusedKind(): GamepadTargetKind? = focused?.let { targets[it]?.kind }

    private const val SCROLL_SETTLE_MS = 48L
}

/**
 * 登记成手柄能走到的东西，焦点在它上面时描一圈主题强调色的边。设置关着时什么都不做。
 * 放在键帽（已经去掉键缝的那一层）上，框就和键帽一样大。
 */
@Composable
internal fun gamepadTarget(kind: GamepadTargetKind = GamepadTargetKind.KEY, role: GamepadRole? = null): Modifier {
    if (!GamepadFocus.enabled) return Modifier
    // 候选和左栏每按一个键都重建一遍：没在用手柄时不登记，打字时不多花这份重组（平板量到每键约 0.5 ms）。
    // 第一次按手柄的键 active 变了，这里跟着重组、登记，再往上走时候选已经在表里。
    if (kind != GamepadTargetKind.KEY && !GamepadFocus.active) return Modifier
    val token = remember { Any() }
    val layer = LocalGamepadLayer.current
    // 只有能滑的栏里的（候选、左栏）和面板里的才要「选中时滑出来」；键盘上的键不多建这两样，打字时少一点开销。
    val reveals = kind != GamepadTargetKind.KEY || layer > 0
    val requester = if (reveals) remember { BringIntoViewRequester() } else null
    val scope = if (reveals) rememberCoroutineScope() else null
    DisposableEffect(token, layer, kind, role) {
        GamepadFocus.register(token, layer, kind, role)
        if (requester != null && scope != null)
            GamepadFocus.reveal(token) { scope.launch { runCatching { requester.bringIntoView() } } }
        onDispose { GamepadFocus.remove(token) }
    }
    val accent = com.kingzcheung.xime.ui.theme.LocalKeyboardPalette.current?.accent ?: Color(0xFF1A73E8)
    val corner = LocalKeyCornerRadius.current
    val density = LocalDensity.current
    val stroke = with(density) { 2.5.dp.toPx() }
    val inner = with(density) { 1.dp.toPx() }
    val radius = with(density) { corner.toPx() }
    // 玻璃、图片主题上也看得清：外圈强调色，里面再描一圈和它反差大的细线。
    val contrast = if (accent.luminance() > 0.5f) Color.Black.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.7f)
    return (if (requester != null) Modifier.bringIntoViewRequester(requester) else Modifier)
        .onGloballyPositioned { GamepadFocus.place(token, it) }
        .drawWithContent {
            drawContent()
            if (GamepadFocus.active && GamepadFocus.focused === token) {
                val half = stroke / 2f
                drawRoundRect(accent, topLeft = Offset(half, half),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(max(radius - half, 0f)), style = Stroke(stroke))
                drawRoundRect(contrast, topLeft = Offset(stroke + inner / 2f, stroke + inner / 2f),
                    size = Size(size.width - 2 * stroke - inner, size.height - 2 * stroke - inner),
                    cornerRadius = CornerRadius(max(radius - stroke, 0f)), style = Stroke(inner))
            }
        }
}

/** 能滑的一栏（候选栏、九键左栏、展开页）：焦点走到看得见的最后一个时先滑一格。 */
@Composable
internal fun Modifier.gamepadScrollRegion(state: ScrollableState, horizontal: Boolean): Modifier {
    if (!GamepadFocus.enabled) return this
    val token = remember { Any() }
    val layer = LocalGamepadLayer.current
    val scope = rememberCoroutineScope()
    DisposableEffect(token, layer, state, horizontal) {
        GamepadFocus.registerRegion(token, horizontal, layer, state) { delta -> scope.launch { state.scrollBy(delta) } }
        onDispose { GamepadFocus.removeRegion(token) }
    }
    return this.onGloballyPositioned { GamepadFocus.placeRegion(token, it) }
}
