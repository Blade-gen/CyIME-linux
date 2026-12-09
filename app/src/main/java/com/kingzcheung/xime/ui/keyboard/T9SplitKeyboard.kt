package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.settings.SettingsPreferences

/**
 * 分体九键画的那两半：数字那半去掉「返回」、九键那半去掉「123」（12-04 他问这两个键点了怎样：拆开后都没用），
 * 旁边的 0、空格补上宽度。其他地方都是 false，键盘不变。
 */
internal val LocalT9SplitHalf = staticCompositionLocalOf { false }

/** 中缝对调按钮的直径（dp）。 */
private const val T9_SPLIT_SWAP_BUTTON_DP = 40f

/**
 * 分体键盘时的九键（他 12-04：先定折叠屏左半数字、右半九宫格字母，又定「九宫格的时候这个就作为分体键盘的样式」）：
 * 数字键盘和九宫格字母各占一边，两半一样大。
 * - 折叠屏内屏（竖折痕从键盘中间过）：各自居中在折痕两边那半块屏（[T9SplitPlacement.fold]）。
 * - 其他够宽的屏（平板、手机横屏）：和 26 键分体一样贴着左右留边，中缝用同一个缝宽设置（[T9SplitPlacement.edges]）。
 * 默认左半数字、右半字母；中缝正中的对调按钮点一下换边并记住（[SettingsPreferences.isT9SplitNumbersRight]）。
 *
 * 没开分体（屏幕窄时 KeyboardView 已经把它当关着）、悬浮时直接整块画九键（[t9]），和原来一样。
 * 分体和整块九键的切换就是「分体键盘」开关本身。
 *
 * 数字那半：数字和符号直接上屏（打着拼音时先上屏高亮候选，同快捷符号）；删除走九键的删除（打着拼音时删拼音）；
 * 空格、回车、清空等命令键照九键原来的处理（[onKeyPress]）。
 */
@Composable
internal fun T9SplitKeyboard(
    enabled: Boolean,
    modifier: Modifier,
    controller: T9InputController,
    callbacks: KeyboardCallbacks,
    onKeyPress: (String) -> Unit,
    swapButtonColor: Color,
    swapIconColor: Color,
    numbers: @Composable (Modifier, (String) -> Unit) -> Unit,
    t9: @Composable (Modifier) -> Unit,
) {
    if (!enabled) {
        t9(modifier)
        return
    }
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val display = LocalView.current.display
    val configuration = LocalConfiguration.current
    // 中缝和 26 键分体同一个设置（横竖屏分开存；调节界面拖动时先用预览值）。
    val savedGap = LocalSplitGapPreview.current?.value ?: LocalKeyboardInputPreferences.current.let {
        if (configuration.screenWidthDp > configuration.screenHeightDp) it.splitGapLandscape else it.splitGapPortrait
    }
    // 外侧边也和 26 键同一个设置（拖过才有；没拖过平常贴边、折叠屏居中在折痕两边）。
    val savedOuter = splitOuterSetting(LocalSplitOuterPreview.current?.value, LocalKeyboardInputPreferences.current.let {
        if (configuration.screenWidthDp > configuration.screenHeightDp) it.splitOuterLandscape else it.splitOuterPortrait
    })
    val pitchDp = remember(context, display, configuration, density) {
        keyboardPhysicalMetrics(context, display, density)?.dpFromMillimeters(CALIBRATED_QWERTY_PITCH_MM)
    }
    // 键盘区在窗口里的左边（px）；还没量到时按键盘在窗口里居中算（固定键盘本来就铺满居中）。
    var areaLeftPx by remember { mutableStateOf(Float.NaN) }
    var numbersRight by remember { mutableStateOf(SettingsPreferences.isT9SplitNumbersRight(context)) }
    val splitGap = LocalSplitKeyboardGap.current
    val outerOwner = remember { Any() }
    BoxWithConstraints(modifier.onGloballyPositioned {
        val left = it.boundsInWindow().left
        if (left != areaLeftPx) areaLeftPx = left
    }) {
        val width = maxWidth.value
        val fold = KeyboardFoldState.fold
        val panels = fold?.let {
            val areaLeft = if (areaLeftPx.isNaN()) (it.windowWidth - width) / 2f else areaLeftPx / density
            FoldKeyboardGeometry.splitPanels(it, areaLeft, areaLeft + width)
        }
        val foldCentered = panels != null && savedOuter == null
        val gutter = SplitKeyboardGeometry.gutterDp(false)
        val placement = if (foldCentered) T9SplitPlacement.fold(width, panels!!) else {
            T9SplitPlacement.edges(width, gutter,
                SplitKeyboardGeometry.resolvedGap(savedGap, width, gutter, pitchDp, panels = null), savedOuter ?: 0f)
        }
        // 两半外侧留白时告诉候选栏／工具栏，让它们也只排在两半上面（和 26 键分体同一份 [SplitKeyboardGap.outerX]）。
        if (splitGap != null) {
            val outer = placement.outerEdges(width, if (foldCentered) 0f else gutter)?.takeUnless { areaLeftPx.isNaN() }
                ?.let { (left, right) -> (areaLeftPx + left * density) to (areaLeftPx + right * density) }
            SideEffect { splitGap.updateOuter(outerOwner, outer) }
            DisposableEffect(splitGap) { onDispose { splitGap.releaseOuter(outerOwner) } }
        }

        val numberKeyPress: (String) -> Unit = { key ->
            when {
                key == "delete" -> t9Delete(controller, callbacks, onKeyPress)
                isT9SplitCommandKey(key) -> onKeyPress(key)
                else -> callbacks.onCommitText?.invoke(key) ?: onKeyPress(key)
            }
        }
        val numbersX = if (numbersRight) placement.rightX else placement.leftX
        val lettersX = if (numbersRight) placement.leftX else placement.rightX
        CompositionLocalProvider(LocalT9SplitHalf provides true) {
            numbers(Modifier.offset(x = numbersX.dp).width(placement.half.dp).fillMaxHeight(), numberKeyPress)
            t9(Modifier.offset(x = lettersX.dp).width(placement.half.dp).fillMaxHeight())
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(x = (placement.middle - T9_SPLIT_SWAP_BUTTON_DP / 2f).dp)
                .size(T9_SPLIT_SWAP_BUTTON_DP.dp)
                .clip(CircleShape)
                .background(swapButtonColor)
                .clickable {
                    numbersRight = !numbersRight
                    SettingsPreferences.setT9SplitNumbersRight(context, numbersRight)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.SwapHoriz, contentDescription = "左右对调", tint = swapIconColor)
        }
    }
}

/**
 * 数字键盘发出的命令键（[NumberKeyboardLayout] 的空格、回车、清空滑动，[KeyboardModeKey] 的「符号」）：照九键原来的处理。
 * 其余（数字、@、点、冒号、左栏符号，含用户自己加的多字符号）都直接上屏；删除另走 [t9Delete]。
 */
private val T9_SPLIT_NUMBER_COMMANDS = setOf("space", "enter", "clear_composition", "clear_all", "undo_clear", "symbol", "abc", "number")

internal fun isT9SplitCommandKey(key: String): Boolean = key in T9_SPLIT_NUMBER_COMMANDS
