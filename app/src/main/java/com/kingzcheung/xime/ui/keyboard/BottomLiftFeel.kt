package com.kingzcheung.xime.ui.keyboard

/** 按住满这么久没动就进选字（他 11-27：稍微长一点，比如 1 秒）。 */
internal const val BOTTOM_LIFT_SELECT_MS = 1_000L

internal enum class BottomLiftPhase { IDLE, PRESSING, CURSOR, SELECT }

/** 平时那层提示（底色、短横）在滑动、选字时淡出，让位给手指下的渐变和选字的主题色。纯函数，电脑上能测。 */
internal fun bottomLiftHintAlpha(drag: Float, select: Float): Float =
    (1f - maxOf(drag, select.coerceIn(0f, 1f))).coerceIn(0f, 1f)
