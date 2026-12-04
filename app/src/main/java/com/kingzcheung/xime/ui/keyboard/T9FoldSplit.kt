package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.settings.SettingsPreferences

/**
 * 折叠屏九键拆开时画的那两半：数字那半去掉「返回」、九键那半去掉「123」（12-04 他问这两个键点了怎样：拆开后都没用），
 * 旁边的 0、空格补上宽度。其他地方都是 false，键盘不变。
 */
internal val LocalT9FoldSplitHalf = staticCompositionLocalOf { false }

/** 中缝对调按钮的直径（dp）。 */
private const val T9_FOLD_SWAP_BUTTON_DP = 40f

/**
 * 折叠屏内屏（竖折痕从键盘中间过）开分体时的九键（他 12-04 选）：数字键盘和九宫格字母各占折痕一边，
 * 各自居中在那半块屏，大小一样（较窄那块屏的 [FoldKeyboardGeometry.DEFAULT_HALF_PANEL_FRACTION]）。
 * 默认左半数字、右半字母；折痕上的对调按钮点一下换边并记住（[SettingsPreferences.isT9FoldNumbersRight]）。
 *
 * 不在折叠屏内屏、悬浮、没开分体、键盘没铺满窗口时直接整块画九键（[t9]），和原来一样。
 *
 * 数字那半：数字和符号直接上屏（打着拼音时先上屏高亮候选，同快捷符号）；删除走九键的删除（打着拼音时删拼音）；
 * 空格、回车、清空等命令键照九键原来的处理（[onKeyPress]）。
 */
@Composable
internal fun T9FoldSplit(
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
    val fold = KeyboardFoldState.fold
    if (!enabled || fold == null || !fold.vertical) {
        t9(modifier)
        return
    }
    val context = LocalContext.current
    val density = LocalDensity.current.density
    // 键盘区在窗口里的左边（px）；还没量到时按键盘在窗口里居中算（固定键盘本来就铺满居中）。
    var areaLeftPx by remember { mutableStateOf(Float.NaN) }
    var numbersRight by remember { mutableStateOf(SettingsPreferences.isT9FoldNumbersRight(context)) }
    BoxWithConstraints(modifier.onGloballyPositioned {
        val left = it.boundsInWindow().left
        if (left != areaLeftPx) areaLeftPx = left
    }) {
        val width = maxWidth.value
        val areaLeft = if (areaLeftPx.isNaN()) (fold.windowWidth - width) / 2f else areaLeftPx / density
        val panels = FoldKeyboardGeometry.splitPanels(fold, areaLeft, areaLeft + width)
        if (panels == null) {
            t9(Modifier.fillMaxSize())
            return@BoxWithConstraints
        }
        val (leftPanel, rightPanel) = panels
        val half = FoldKeyboardGeometry.t9FoldHalfWidth(panels)
        val leftX = (leftPanel - half) / 2f
        val rightX = width - rightPanel + (rightPanel - half) / 2f
        val hingeMiddle = leftPanel + (width - leftPanel - rightPanel) / 2f

        val numberKeyPress: (String) -> Unit = { key ->
            when {
                key == "delete" -> t9Delete(controller, callbacks, onKeyPress)
                isT9FoldCommandKey(key) -> onKeyPress(key)
                else -> callbacks.onCommitText?.invoke(key) ?: onKeyPress(key)
            }
        }
        val numbersX = if (numbersRight) rightX else leftX
        val lettersX = if (numbersRight) leftX else rightX
        CompositionLocalProvider(LocalT9FoldSplitHalf provides true) {
            numbers(Modifier.offset(x = numbersX.dp).width(half.dp).fillMaxHeight(), numberKeyPress)
            t9(Modifier.offset(x = lettersX.dp).width(half.dp).fillMaxHeight())
        }
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .offset(x = (hingeMiddle - T9_FOLD_SWAP_BUTTON_DP / 2f).dp)
                .size(T9_FOLD_SWAP_BUTTON_DP.dp)
                .clip(CircleShape)
                .background(swapButtonColor)
                .clickable {
                    numbersRight = !numbersRight
                    SettingsPreferences.setT9FoldNumbersRight(context, numbersRight)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.SwapHoriz, contentDescription = "左右对调", tint = swapIconColor)
        }
    }
}

/**
 * 数字键盘发出的命令键（[NumberKeyboardLayout] 的空格、回车、清空滑动，[KeyboardModeKey] 的「符号」「返回」）：照九键原来的处理。
 * 其余（数字、@、点、冒号、左栏符号，含用户自己加的多字符号）都直接上屏；删除另走 [t9Delete]。
 */
private val T9_FOLD_NUMBER_COMMANDS = setOf("space", "enter", "clear_composition", "clear_all", "undo_clear", "symbol", "abc", "number")

internal fun isT9FoldCommandKey(key: String): Boolean = key in T9_FOLD_NUMBER_COMMANDS
