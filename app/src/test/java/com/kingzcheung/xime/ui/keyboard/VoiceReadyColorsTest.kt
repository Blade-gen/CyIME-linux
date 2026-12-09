package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.*
import org.junit.Test

class VoiceReadyColorsTest {
    private val white = 0xFFFFFFFF.toInt()
    private val nearBlack = 0xFF202124.toInt()
    private val blueAccent = 0xFF1A73E8.toInt()
    private val pinkAccent = 0xFFE91E63.toInt()
    private val mintAccent = 0xFF3DDC84.toInt()
    private val forestText = 0xFF1B5E20.toInt()

    @Test fun `ordinary themes turn the icon a little green, keeping it as visible as before`() {
        val dark = VoiceReadyColors.look(white, blueAccent)
        assertFalse(dark.dot)
        assertTrue("white text on a dark keyboard leans light green", VoiceReadyColors.isGreenish(dark.iconTint))
        assertTrue(VoiceReadyColors.luminance(dark.iconTint) > 0.5f)
        val light = VoiceReadyColors.look(nearBlack, pinkAccent)
        assertFalse(light.dot)
        assertTrue("dark text on a light keyboard leans deep green", VoiceReadyColors.isGreenish(light.iconTint))
        assertTrue(VoiceReadyColors.luminance(light.iconTint) < 0.5f)
    }

    @Test fun `green themes keep the icon colour and add a dot instead`() {
        assertEquals(VoiceReadyColors.Look(white, dot = true), VoiceReadyColors.look(white, mintAccent))
        assertEquals(VoiceReadyColors.Look(forestText, dot = true), VoiceReadyColors.look(forestText, null))
    }

    @Test fun `only real greens count as green`() {
        listOf(mintAccent, forestText, 0xFF4CAF50.toInt(), 0xFF8BC34A.toInt(), 0xFF009688.toInt()).forEach {
            assertTrue(Integer.toHexString(it), VoiceReadyColors.isGreenish(it))
        }
        listOf(white, nearBlack, 0xFF9E9E9E.toInt(), blueAccent, pinkAccent, 0xFFFFC107.toInt(), 0xFF00BCD4.toInt(),
            0xFF0A1F0A.toInt(), 0xFFE8F0E8.toInt()).forEach {
            assertFalse(Integer.toHexString(it), VoiceReadyColors.isGreenish(it))
        }
    }

    @Test fun `mixing keeps the icon's own transparency`() {
        val menuTint = 0xB3FFFFFF.toInt()
        val mixed = VoiceReadyColors.look(menuTint, null).iconTint
        assertEquals(0xB3, mixed ushr 24)
        assertEquals(0xFF6DD58C.toInt(), VoiceReadyColors.mix(white, 0xFF6DD58C.toInt(), 1f))
        assertEquals(white, VoiceReadyColors.mix(white, 0xFF6DD58C.toInt(), 0f))
    }
}
