package com.kingzcheung.xime.ocr

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-mdpi")
class OcrCameraPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun downloadStartsCameraInSameSizedPanelAndLeavingReleasesIt() {
        var modelReady by mutableStateOf<Boolean?>(null)
        var gallery by mutableStateOf(false)
        var active by mutableStateOf(true)
        var permission by mutableStateOf(true)
        val opened = mutableListOf<PreviewView>()
        val closed = mutableListOf<PreviewView>()
        rule.setContent {
            Box(Modifier.size(320.dp, 200.dp)) {
                OcrCameraPreview(modelReady, active, permission, gallery) { view, _ ->
                    assertTrue(view.isAttachedToWindow)
                    assertTrue(view.width > 0 && view.height > 0)
                    assertEquals(opened, closed)
                    opened += view
                    onDispose { closed += view }
                }
            }
        }
        val preview = rule.onNodeWithTag("ocr-camera-preview")
        preview.assertDoesNotExist()
        rule.runOnIdle { modelReady = false }
        preview.assertDoesNotExist()
        rule.runOnIdle {
            assertTrue(opened.isEmpty())
            modelReady = true
        }
        preview.assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(1, opened.size)
            gallery = true
        }
        preview.assertDoesNotExist()
        rule.runOnIdle {
            assertEquals(opened, closed)
            gallery = false
            permission = false
        }
        preview.assertDoesNotExist()
        rule.runOnIdle {
            permission = true
            active = false
        }
        preview.assertDoesNotExist()
        rule.runOnIdle { active = true }
        preview.assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(2, opened.size)
            assertNotSame(opened.first(), opened.last())
            active = false
        }
        preview.assertDoesNotExist()
        rule.runOnIdle { assertEquals(opened, closed) }
    }
}
