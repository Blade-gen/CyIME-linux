package com.kingzcheung.xime.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.keyboard.QuickActionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class SettingsPreferencesBottomRowTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun clean() {
        SettingsPreferences.getPrefsPublic(app).edit().clear().commit()
    }

    @Test fun firstEnableSeedsDefaultBottomButtonsAndToggleOffReEnableRestoresCustomLayout() {
        val toolbar = SettingsPreferences.getToolbarButtons(app)
        assertFalse(SettingsPreferences.isBottomRowEnabled(app))
        assertEquals(emptyList<String>(), SettingsPreferences.getBottomButtons(app))

        // First enable seeds defaults skipping toolbar entries.
        SettingsPreferences.setBottomRowEnabled(app, true)
        assertTrue(SettingsPreferences.isBottomRowEnabled(app))
        assertEquals(QuickActionLayout.seedBottom(toolbar), SettingsPreferences.getBottomButtons(app))

        // Customize bottom row with blanks and custom order (skip entries already on default toolbar).
        val customBottom = listOf("phrases", "blank1", "ocr", "symbol")
        val menuAfterCustomize = SettingsPreferences.getMenuButtons(app) - customBottom.toSet()
        SettingsPreferences.setQuickActions(app, QuickActionLayout(toolbar, menuAfterCustomize, customBottom))
        assertEquals(customBottom, SettingsPreferences.getBottomButtons(app))

        // Disable bottom row: visible list becomes empty, non-blank buttons return to menu, blanks do not leak into menu.
        SettingsPreferences.setBottomRowEnabled(app, false)
        assertFalse(SettingsPreferences.isBottomRowEnabled(app))
        assertEquals(emptyList<String>(), SettingsPreferences.getBottomButtons(app))
        val menuWhileOff = SettingsPreferences.getMenuButtons(app)
        assertTrue("phrases" in menuWhileOff)
        assertTrue("ocr" in menuWhileOff)
        assertTrue("symbol" in menuWhileOff)
        assertFalse("blank1" in menuWhileOff)

        // Re-enable bottom row: previous custom buttons and blanks are restored without duplicating in menu.
        SettingsPreferences.setBottomRowEnabled(app, true)
        assertTrue(SettingsPreferences.isBottomRowEnabled(app))
        assertEquals(customBottom, SettingsPreferences.getBottomButtons(app))
        val menuAfterReEnable = SettingsPreferences.getMenuButtons(app)
        assertFalse("phrases" in menuAfterReEnable)
        assertFalse("ocr" in menuAfterReEnable)
        assertFalse("symbol" in menuAfterReEnable)
    }

    @Test fun editingToolbarWhileBottomRowIsOffPreservesSavedBottomButtonsAndDeduplicatesOnReEnable() {
        val initialToolbar = listOf("schema", "emoji", "clipboard")
        val initialMenu = listOf("settings", "sound", "arrange")
        val customBottom = listOf("ocr", "blank1", "phrases")
        SettingsPreferences.setQuickActions(app, QuickActionLayout(initialToolbar, initialMenu))
        SettingsPreferences.setBottomRowEnabled(app, true)
        SettingsPreferences.setQuickActions(app, QuickActionLayout(initialToolbar, initialMenu, customBottom))
        SettingsPreferences.setBottomRowEnabled(app, false)

        // While bottom row is off, user rearranges toolbar/menu and moves "ocr" onto toolbar.
        val updatedToolbar = listOf("schema", "emoji", "clipboard", "ocr")
        val updatedMenu = listOf("settings", "phrases", "sound", "arrange")
        SettingsPreferences.setQuickActions(app, QuickActionLayout(updatedToolbar, updatedMenu, emptyList()))

        // Re-enable bottom row: saved custom bottom restores without "ocr" (which now lives on toolbar), and "phrases" leaves menu.
        SettingsPreferences.setBottomRowEnabled(app, true)
        assertEquals(listOf("blank1", "phrases"), SettingsPreferences.getBottomButtons(app))
        assertEquals(updatedToolbar, SettingsPreferences.getToolbarButtons(app))
        assertFalse("phrases" in SettingsPreferences.getMenuButtons(app))
    }
}
