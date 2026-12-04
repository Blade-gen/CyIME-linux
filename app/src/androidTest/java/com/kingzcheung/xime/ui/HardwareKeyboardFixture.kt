package com.kingzcheung.xime.ui

import android.content.Context
import android.hardware.input.InputManager
import com.kingzcheung.xime.service.isTextKeyboardCandidate
import com.kingzcheung.xime.settings.HardwareKeyboardPreferences

/**
 * 实体键盘要真打过字才算（见 hasPhysicalTextKeyboard）。设备测试用注入的按键，不是从键盘本身来的，
 * 所以开始前把接着的字母键盘记成打过字；测试结束时各测试按 hardware_keyboard_ 前缀还原设置，这条也一起还原。
 */
internal fun markConnectedKeyboardsTyped(context: Context) {
    val input = context.getSystemService(InputManager::class.java)
    input.inputDeviceIds.asSequence().mapNotNull(input::getInputDevice).filter(::isTextKeyboardCandidate)
        .mapNotNull { it.descriptor }.forEach { HardwareKeyboardPreferences.noteTypedKeyboard(context, it) }
}
