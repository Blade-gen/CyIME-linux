package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.keyboard.ToolbarAction
import com.kingzcheung.xime.speech.RecognitionState

/**
 * 画那一排：按钮和工具栏是同一个（[ToolbarActionButton]），按下、开启的底色和玻璃上的字色处理也同一套；
 * 每格等宽铺满（空位占一格、不画）；长按两秒拖动换位，和工具栏一样（[ReorderableToolbar]）。
 */
@Composable
internal fun KeyboardBottomButtonRow(
    actions: List<ToolbarAction>,
    visuals: CandidateBarVisuals,
    voiceAmplitude: Float,
    voiceState: RecognitionState,
    onReorder: ((List<String>) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // 玻璃时字色和工具栏一样按玻璃算（CandidateBar 同一套），深色应用透上来也看得清。
    val glass = LocalKeyboardInputPreferences.current.frostedGlass
    val themeSurface = com.kingzcheung.xime.ui.theme.LocalMaterialPalette.current?.surface
        ?: visuals.preeditBackgroundColor.takeUnless { it == Color.Unspecified || it.alpha == 0f }
        ?: if (visuals.isDarkTheme) Color(0xFF202020) else Color(0xFFF2F2F2)
    val themeKey = com.kingzcheung.xime.ui.theme.LocalKeyboardPalette.current?.key ?: themeSurface
    val shadowRadius = with(LocalDensity.current) { 1.dp.toPx() }
    val glassNormalized = glass.normalized()
    val panelOpacity = com.kingzcheung.xime.ui.theme.LocalSharedKeyboardBackdrop.current?.opacity
        ?: glassNormalized.backgroundOpacity
    val stripGlass = glass.copy(backgroundOpacity = maxOf(panelOpacity, glassNormalized.keyOpacity))
    val textSurface = remember(stripGlass, themeSurface, themeKey, shadowRadius, visuals.textColor, visuals.selectedTextColor, visuals.accentColor) {
        if (glass.enabled) resolveFrostedTextSurface(themeSurface, visuals.textColor,
            visuals.selectedTextColor, visuals.accentColor, stripGlass, themeKey, shadowRadius) else null
    }
    val protectedVisuals = visuals.withTextSurface(textSurface)
    ReorderableToolbar(actions, protectedVisuals.accentColor, onReorder,
        modifier = modifier.glassTextHalo(textSurface?.halo).testTag("keyboard-bottom-row")) { action ->
        ToolbarActionButton(action, protectedVisuals, protectedVisuals.textColor, voiceAmplitude, voiceState,
            modifier = Modifier.fillMaxWidth())
    }
}
