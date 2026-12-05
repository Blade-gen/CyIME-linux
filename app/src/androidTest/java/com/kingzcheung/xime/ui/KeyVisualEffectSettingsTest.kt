package com.kingzcheung.xime.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.ui.settings.KeyVisualEffectSettings
import com.kingzcheung.xime.viewmodel.KeyEffectUiState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class KeyVisualEffectSettingsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun separateSwitchesRemainReachableAtNarrowWidthsAndLargeFonts() {
        var state by mutableStateOf(KeyEffectUiState())
        var fontScale by mutableStateOf(1f)
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                MaterialTheme {
                    Column(Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        KeyVisualEffectSettings(state,
                            { state = state.copy(keyHighlightEnabled = it.highlight, keyGlowEnabled = it.glow) },
                            { state = state.copy(keyAnimationEnabled = it) },
                            { state = state.copy(gapLight = state.gapLight.copy(enabled = it)) },
                            { state = state.copy(gapLight = it) })
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.5f, 2f)) {
            rule.runOnIdle { state = KeyEffectUiState(); fontScale = scale }
            val animation = rule.onNodeWithText("键帽回弹")
            val light = rule.onNodeWithText("炫光")
            animation.performScrollTo().assertIsOff().assertHeightIsAtLeast(48.dp).performClick()
            rule.onNodeWithText("仅亮灭").performScrollTo().assertIsSelected()
            light.performScrollTo().assertIsNotSelected().assertHeightIsAtLeast(48.dp).performClick()
            animation.performScrollTo().assertIsOn().performClick()
            light.performScrollTo().assertIsSelected()
            for (label in listOf("关闭", "仅亮灭", "按下变色，松手立即恢复。", "键帽回弹", "炫光", "点按时键帽缩放回弹。", "按住发光，松手后逐渐淡出。")) {
                val layouts = mutableListOf<TextLayoutResult>()
                rule.onNodeWithText(label, useUnmergedTree = true).performScrollTo()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertFalse("$label at font=$scale", layouts.single().hasVisualOverflow)
            }
        }
    }
}
