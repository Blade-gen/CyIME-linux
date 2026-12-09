package com.kingzcheung.xime.ui.render

import android.graphics.Rect
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.HardwareCursorAnchor
import com.kingzcheung.xime.ui.keyboard.HardwareKeyboardCandidateBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * JVM Robolectric + Native Graphics Compose 集成验证（#916 §7.2）：
 * 无需外接设备即可在 testDebugUnitTest 中逐帧实测 `showPreedit = false`（拼音显示在输入框）下
 * 临界点 2px 往复波动零跳变、真实换行释放、inputSessionId 切换隔离与清空重输重捕起点。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "zh-rCN-w600dp-h480dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HardwareCandidateInlineSteadyRenderTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun inlinePreeditDoesNotJitterNearPlacementBoundary() {
        val sessionId = mutableStateOf(1L)
        val input = mutableStateOf("n")
        val candidates = mutableStateOf(listOf("你", "泥"))
        val anchor = mutableStateOf<HardwareCursorAnchor?>(null)
        val viewLocation = IntArray(2)
        val reportedHistory = mutableListOf<Rect>()

        rule.setContent {
            val view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                MaterialTheme {
                    Box(
                        Modifier.size(540.dp, 420.dp)
                            .padding(start = 20.dp, top = 20.dp)
                            .onGloballyPositioned { view.getLocationOnScreen(viewLocation) }
                    ) {
                        HardwareKeyboardCandidateBar(
                            inputText = input.value,
                            preeditText = input.value,
                            showPreedit = false,
                            candidates = candidates.value,
                            hasNextPage = false,
                            hasPrevPage = false,
                            cursorAnchor = anchor.value,
                            avoidCaret = anchor.value,
                            highlightIndex = 0,
                            cardBackgroundColor = Color.Black,
                            candidateTextColor = Color.White,
                            activeColor = Color.Blue,
                            inputSessionId = sessionId.value,
                            onBoundsChanged = { bounds ->
                                if (bounds != null) reportedHistory += Rect(bounds)
                            },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("hardware-preedit-card", true).assertDoesNotExist()
        val host = rule.onNodeWithTag("hardware-candidate-host", true).fetchSemanticsNode().boundsInRoot
        fun card() = rule.onNodeWithTag("hardware-candidate-card", true).fetchSemanticsNode().boundsInRoot
        val measuredHeight = card().height

        rule.runOnIdle { input.value = "" }
        rule.waitForIdle()

        val criticalBottom = host.height - 8f - measuredHeight - 8f
        val criticalTop = criticalBottom - 30f
        fun setCaret(x: Float, top: Float, bottom: Float, code: String, words: List<String>) {
            rule.runOnIdle {
                input.value = code
                candidates.value = words
                anchor.value = HardwareCursorAnchor(
                    viewLocation[0] + host.left + x,
                    viewLocation[1] + host.top + top,
                    viewLocation[0] + host.left + x + 2f,
                    viewLocation[1] + host.top + bottom,
                )
            }
            rule.waitForIdle()
        }

        setCaret(60f, criticalTop, criticalBottom, "n", listOf("你", "泥"))
        val lockedLeft = card().left
        val lockedTop = card().top
        assertEquals(host.left + 60f, lockedLeft, 1f)
        assertEquals(host.top + criticalBottom + 8f, lockedTop, 1f)
        val lockedWindowTop = reportedHistory.last().top
        val lockedWindowLeft = reportedHistory.last().left
        reportedHistory.clear()

        val steps = listOf(
            Triple("ni", 2f, listOf("你", "拟", "泥")),
            Triple("nih", 0f, listOf("你好", "拟好")),
            Triple("niha", 2f, listOf("你好", "拟好", "霓虹")),
            Triple("nihao", 0f, listOf("你好世界", "拟好世界")),
            Triple("nihaos", 2f, listOf("你好世界", "拟好世界", "你好是")),
        )
        steps.forEachIndexed { idx, (code, dy, words) ->
            setCaret(72f + idx * 14f, criticalTop + dy, criticalBottom + dy, code, words)
            assertEquals("card.left must stay steady at step $code", lockedLeft, card().left, 1f)
            assertEquals("card.top must not flip across boundary at step $code", lockedTop, card().top, 1f)
        }
        assertTrue(reportedHistory.isNotEmpty())
        reportedHistory.forEach { intermediate ->
            assertEquals("Transient horizontal jump detected in onBoundsChanged", lockedWindowLeft, intermediate.left)
            assertEquals("Transient vertical bounce detected in onBoundsChanged", lockedWindowTop, intermediate.top)
        }
        val widenedWidth = card().width

        setCaret(40f, criticalTop + 34f, criticalBottom + 34f, "nihaosh", listOf("你好世界", "拟好世界"))
        assertTrue("Real line break must reposition above new line", card().bottom <= host.top + criticalTop + 34f - 8f + 1f)

        rule.runOnIdle {
            sessionId.value = 2L
            input.value = "h"
            candidates.value = listOf("好")
            anchor.value = HardwareCursorAnchor(
                viewLocation[0] + host.left + 180f,
                viewLocation[1] + host.top + 50f,
                viewLocation[0] + host.left + 182f,
                viewLocation[1] + host.top + 80f,
            )
        }
        rule.waitForIdle()
        assertEquals(host.left + 180f, card().left, 1f)
        assertEquals(host.top + 88f, card().top, 1f)
        assertTrue("Switching editor session must release previous grown width", card().width < widenedWidth)

        rule.runOnIdle { input.value = ""; candidates.value = emptyList() }
        rule.waitForIdle()
        setCaret(95f, 70f, 100f, "z", listOf("在", "再"))
        assertEquals(host.left + 95f, card().left, 1f)
        assertEquals(host.top + 108f, card().top, 1f)
    }
}
