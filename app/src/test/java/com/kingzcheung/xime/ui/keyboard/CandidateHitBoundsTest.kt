package com.kingzcheung.xime.ui.keyboard

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class CandidateHitBoundsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun scrollingDefersHitTestingAndTheNextHitUsesTheNewPosition() {
        val offset = mutableIntStateOf(0)
        val shown = mutableStateOf(true)
        var measurements = 0
        var placements = 0
        val bounds = CandidateHitBounds {
            measurements++
            it.boundsInRoot()
        }
        rule.setContent {
            Box(Modifier.size(240.dp)) {
                if (shown.value) Box(Modifier.offset { IntOffset(offset.intValue, 0) }
                    .size(40.dp).onGloballyPositioned { placements++; bounds.placed(it) })
            }
        }
        val first = rule.runOnIdle { requireNotNull(bounds.read()) }
        for (step in 1..24) {
            rule.runOnIdle { offset.intValue = step * 2 }
        }
        rule.runOnIdle {
            assertTrue(placements >= 25)
            assertEquals(1, measurements)
            val after = requireNotNull(bounds.read())
            assertNotEquals(first, after)
            assertEquals(48f, after.left - first.left, 0.01f)
            assertEquals(after, bounds.read())
            assertEquals(2, measurements)
            shown.value = false
        }
        rule.runOnIdle { assertNull(bounds.read()) }
    }
}
