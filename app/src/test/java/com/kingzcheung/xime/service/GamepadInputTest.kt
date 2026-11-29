package com.kingzcheung.xime.service

import android.view.InputDevice
import android.view.KeyEvent
import com.kingzcheung.xime.ui.keyboard.GamepadDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 手柄键位（Xbox 习惯，用户 11-29 定）和哪些设备算手柄。 */
class GamepadInputTest {
    @Test fun `xbox layout`() {
        assertEquals(GamepadAction.PRESS, gamepadAction(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(GamepadAction.PRESS, gamepadAction(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(GamepadAction.DELETE, gamepadAction(KeyEvent.KEYCODE_BUTTON_X))
        assertEquals(GamepadAction.SPACE, gamepadAction(KeyEvent.KEYCODE_BUTTON_Y))
        assertEquals(GamepadAction.BACK, gamepadAction(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(GamepadAction.PAGE_PREV, gamepadAction(KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals(GamepadAction.PAGE_NEXT, gamepadAction(KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(GamepadAction.SHIFT, gamepadAction(KeyEvent.KEYCODE_BUTTON_L2))
        assertEquals(GamepadAction.LANGUAGE, gamepadAction(KeyEvent.KEYCODE_BUTTON_R2))
        assertEquals(GamepadAction.ENTER, gamepadAction(KeyEvent.KEYCODE_BUTTON_START))
        assertEquals(GamepadAction.SYMBOLS, gamepadAction(KeyEvent.KEYCODE_BUTTON_SELECT))
        assertEquals(GamepadDirection.UP, gamepadAction(KeyEvent.KEYCODE_DPAD_UP)?.direction())
        assertEquals(GamepadDirection.LEFT, gamepadAction(KeyEvent.KEYCODE_DPAD_LEFT)?.direction())
        // Home 键、摇杆按下、普通键照旧交给系统。
        for (key in listOf(KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_VOLUME_UP))
            assertNull("keycode $key", gamepadAction(key))
    }

    @Test fun `gamepads remotes and car dpads count but a typing keyboard does not`() {
        assertTrue(isGamepadSource(InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD, typingKeyboard = false))
        assertTrue(isGamepadSource(InputDevice.SOURCE_JOYSTICK, typingKeyboard = false))
        // 电视遥控器、车机方向控制器：只有方向键和确认键。
        assertTrue(isGamepadSource(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD, typingKeyboard = false))
        // 实体键盘也报方向键：真打过字的不算，方向键照旧移光标、选候选。
        assertFalse(isGamepadSource(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD, typingKeyboard = true))
        assertFalse(isGamepadSource(InputDevice.SOURCE_KEYBOARD, typingKeyboard = false))
        assertFalse(isGamepadSource(InputDevice.SOURCE_TOUCHSCREEN, typingKeyboard = false))
        assertFalse(isGamepadSource(InputDevice.SOURCE_MOUSE, typingKeyboard = false))
    }

    @Test fun `stick needs half a push and releases inside thirty percent`() {
        assertNull(stickDirection(0.4f, 0f, null))
        assertEquals(GamepadDirection.RIGHT, stickDirection(0.6f, 0.2f, null))
        assertEquals(GamepadDirection.UP, stickDirection(0.1f, -0.9f, null))
        assertEquals(GamepadDirection.RIGHT, stickDirection(0.35f, 0f, GamepadDirection.RIGHT))
        assertNull(stickDirection(0.25f, 0.1f, GamepadDirection.RIGHT))
    }
}
