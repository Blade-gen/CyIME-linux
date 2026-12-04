package com.kingzcheung.xime.service

import android.app.Application
import android.os.VibrationEffect
import android.os.VibratorManager
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.settings.SettingsPreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PartialHapticDurationTest {
    @Test fun exposedPressAndLongPressDurationsReachTheMotor() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vibrator = app.getSystemService(VibratorManager::class.java)!!.defaultVibrator
        val motor = shadowOf(vibrator)
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        val tick = VibrationEffect.Composition.PRIMITIVE_TICK
        motor.setHasVibrator(true)
        motor.setSupportedPrimitives(listOf(click))
        assertTrue(vibrator.areAllPrimitivesSupported(click))
        assertFalse(vibrator.areAllPrimitivesSupported(click, tick))
        SettingsPreferences.setHapticMode(app, "enabled")
        SettingsPreferences.setVibrationPressDuration(app, 37)
        SettingsPreferences.setVibrationLongPressDuration(app, 63)
        val feedback = FeedbackManager(app)
        feedback.initialize()
        try {
            val view = View(app)
            feedback.hapticFeedback(view)
            assertEquals(37L, motor.milliseconds)
            feedback.hapticFeedback(view, longPress = true)
            assertEquals(63L, motor.milliseconds)
        } finally {
            feedback.release()
        }
    }

    @Test fun hardwareClickKeepsItsOwnDurationWhenBothPrimitivesExist() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vibrator = app.getSystemService(VibratorManager::class.java)!!.defaultVibrator
        val motor = shadowOf(vibrator)
        val click = VibrationEffect.Composition.PRIMITIVE_CLICK
        motor.setHasVibrator(true)
        motor.setSupportedPrimitives(listOf(click, VibrationEffect.Composition.PRIMITIVE_TICK))
        SettingsPreferences.setHapticMode(app, "enabled")
        SettingsPreferences.setVibrationPressDuration(app, 37)
        val feedback = FeedbackManager(app)
        feedback.initialize()
        try {
            feedback.hapticFeedback(View(app))
            assertEquals(click, motor.primitiveSegmentsInPrimitiveEffects.single().id)
        } finally {
            feedback.release()
        }
    }
}
