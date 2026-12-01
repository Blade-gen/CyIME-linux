package com.kingzcheung.xime.ui.caption

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Speaker colours taken from the keyboard theme (user 2026-12-01: 「说话人的配色也很丑，丑的根本不像
 * 输入法本体的主体设计」). The old fixed colour-blind palette (orange, sky blue, green, yellow…) ignored
 * the theme entirely. Now the first person gets the theme's own accent hue and the others are spread
 * around the colour wheel from it, all at one lightness and one soft chroma in OKLCH, so they read as
 * one family that belongs to the theme, stay apart from each other, and keep the same contrast on a
 * light or a dark page. A grey theme (no hue of its own) starts from a quiet blue.
 */
internal object SpeakerColors {
    /** Automatic people get these hue steps from the accent; the first three are furthest apart. */
    private val STEPS = floatArrayOf(0f, 155f, 255f, 65f, 205f, 310f, 110f)
    const val COUNT = 7
    private const val LIGHT_L = .56f
    private const val DARK_L = .80f
    private const val LIGHT_C = .10f
    private const val DARK_C = .09f
    /** Accents greyer than this have no hue worth following. */
    private const val GREY_C = .03f
    private const val GREY_HUE = 250f

    /** ARGB of automatic person [index] (0 until [COUNT]) for a theme whose accent is [accent] (ARGB). */
    fun argb(accent: Int, index: Int, dark: Boolean): Int {
        val (_, c, h) = oklch(accent)
        val base = if (c < GREY_C) GREY_HUE else h
        val hue = (base + STEPS[index.mod(COUNT)]).mod(360f)
        return fromOklch(if (dark) DARK_L else LIGHT_L, if (dark) DARK_C else LIGHT_C, hue)
    }

    // ---- OKLab (Björn Ottosson, 2020) ----
    private fun toLinear(c: Float) = if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f)
    private fun toGamma(c: Float) = if (c <= .0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - .055f

    /** (L, C, h°) of an ARGB colour. */
    fun oklch(argb: Int): Triple<Float, Float, Float> {
        val r = toLinear(((argb shr 16) and 0xFF) / 255f)
        val g = toLinear(((argb shr 8) and 0xFF) / 255f)
        val b = toLinear((argb and 0xFF) / 255f)
        val l = cbrt(.4122214708f * r + .5363325363f * g + .0514459929f * b)
        val m = cbrt(.2119034982f * r + .6806995451f * g + .1073969566f * b)
        val s = cbrt(.0883024619f * r + .2817188376f * g + .6299787005f * b)
        val bigL = .2104542553f * l + .7936177850f * m - .0040720468f * s
        val a = 1.9779984951f * l - 2.4285922050f * m + .4505937099f * s
        val bb = .0259040371f * l + .7827717662f * m - .8086757660f * s
        val hue = Math.toDegrees(atan2(bb.toDouble(), a.toDouble())).toFloat().mod(360f)
        return Triple(bigL, hypot(a, bb), hue)
    }

    /** ARGB of an OKLCH colour; chroma is lowered until it fits in sRGB (the hue and lightness stay). */
    fun fromOklch(lightness: Float, chroma: Float, hue: Float): Int {
        var c = chroma
        while (true) {
            val rgb = linearRgb(lightness, c, hue)
            if (rgb.all { it in -.0001f..1.0001f } || c <= 0f) {
                val (r, g, b) = rgb.map { (toGamma(it.coerceIn(0f, 1f)) * 255f + .5f).toInt().coerceIn(0, 255) }
                return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            c = (c - .005f).coerceAtLeast(0f)
        }
    }

    private fun linearRgb(lightness: Float, chroma: Float, hue: Float): List<Float> {
        val rad = Math.toRadians(hue.toDouble())
        val a = chroma * cos(rad).toFloat()
        val b = chroma * sin(rad).toFloat()
        val l = (lightness + .3963377774f * a + .2158037573f * b).let { it * it * it }
        val m = (lightness - .1055613458f * a - .0638541728f * b).let { it * it * it }
        val s = (lightness - .0894841775f * a - 1.2914855480f * b).let { it * it * it }
        return listOf(
            4.0767416621f * l - 3.3077115913f * m + .2309699292f * s,
            -1.2684380046f * l + 2.6097574011f * m - .3413193965f * s,
            -.0041960863f * l - .7034186147f * m + 1.7076147010f * s,
        )
    }
}
