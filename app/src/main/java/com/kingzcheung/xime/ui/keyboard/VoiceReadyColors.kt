package com.kingzcheung.xime.ui.keyboard

/**
 * 语音图标「离线模型已在内存，按下就能说」怎么画（用户 12-07）。颜色都是 ARGB Int，不依赖 Compose，好单测；
 * 画法见 [voiceReadyMark]。
 *
 * - 一般主题：图标稍微变绿（往绿色靠 [TINT_MIX]）。字是浅色（深色键盘）时靠向浅绿，字是深色时靠向深绿，
 *   和原来的图标一样醒目，不会变淡看不清。
 * - 主题本身就是绿的（强调色或文字色是绿色系）：变绿看不出来，还会和「语音开着」（强调色）混在一起，
 *   所以图标颜色不变，改在右上角加一个和图标同色的小圆点，用形状区分。自动判断，不用设置。
 */
internal object VoiceReadyColors {
    /** 浅色字（深色键盘）往这个绿靠。 */
    const val GREEN_ON_DARK: Int = 0xFF6DD58C.toInt()
    /** 深色字（浅色键盘）往这个绿靠。 */
    const val GREEN_ON_LIGHT: Int = 0xFF188038.toInt()
    /** 「稍微变绿」：一眼看得出，又不像开着的按钮那样抢眼。 */
    const val TINT_MIX = 0.75f

    /** [dot] 为 true 时图标颜色不变（[iconTint] 即原色），右上角加小圆点。 */
    data class Look(val iconTint: Int, val dot: Boolean)

    fun look(tint: Int, accent: Int?): Look =
        if (isGreenish(tint) || accent != null && isGreenish(accent)) Look(tint, dot = true)
        else Look(mix(tint, if (luminance(tint) > 0.5f) GREEN_ON_DARK else GREEN_ON_LIGHT, TINT_MIX), dot = false)

    /** 绿色系：色相 65°–175°（黄绿到青绿），颜色够鲜（饱和度 ≥ 0.3），不是近黑。灰、白、黑都不算。 */
    fun isGreenish(argb: Int): Boolean {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        if (max < 0.2f || delta / max < 0.3f) return false
        val hue = when (max) {
            r -> 60f * (((g - b) / delta) % 6f)
            g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return hue in 65f..175f
    }

    /** 相对亮度（WCAG），只用来分浅色字和深色字。 */
    fun luminance(argb: Int): Float {
        fun channel(c: Int): Float {
            val v = c / 255f
            return if (v <= 0.03928f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * channel(argb shr 16 and 0xFF) + 0.7152f * channel(argb shr 8 and 0xFF) + 0.0722f * channel(argb and 0xFF)
    }

    /** RGB 按 [amount] 往 [to] 靠；透明度保持 [from] 的（菜单里图标本来就淡一点）。 */
    fun mix(from: Int, to: Int, amount: Float): Int {
        fun ch(shift: Int): Int {
            val a = from shr shift and 0xFF
            val b = to shr shift and 0xFF
            return (a + (b - a) * amount + 0.5f).toInt().coerceIn(0, 255)
        }
        return (from and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
