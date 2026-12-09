package com.kingzcheung.xime.handwriting

import com.kingzcheung.xime.handwriting.OverlappedHandwritingRecognizer.Segment

/** 停顿分割阈值（自适应基准）：笔画越多越接近写完，定型越快；起笔阶段保守防误分割。 */
const val HW_SPLIT_PAUSE_BASE_MS = 700L

/** 每多一笔，停顿阈值递减量（ms）。 */
const val HW_SPLIT_PAUSE_STEP_MS = 50L

/** 停顿分割阈值下限（ms）。 */
const val HW_SPLIT_PAUSE_MIN_MS = 500L

/** 识别窗口笔画上限：超过后固化最早段滑窗（正常分割靠停顿，此为不停顿兜底）。 */
const val HW_RECOGNIZE_WINDOW_LIMIT = 25

/**
 * 淡出的停顿门槛（ms）：段边界笔间间隔达到此值才视为"换字"，
 * 前面段笔画才变淡——连笔中途的切分抖动（如"在"=[一][丿][丨]）不触发淡出，
 * 避免单字没写完部首就消失。
 */
const val HW_FADE_GAP_MS = 400L

/**
 * 手写叠写共享常量与纯函数（主手写键盘与手写查词键盘共用）。
 */
object HandwritingStrokeFx {

    /** 窗口的笔间时间间隔（gaps[j] = 第 j 笔起笔与上一笔收笔的间隔，gaps[0]=0）。 */
    fun windowGaps(window: List<List<StrokePoint>>): List<Long> =
        window.mapIndexed { idx, stroke ->
            if (idx == 0) 0L else stroke.first().timeMs - window[idx - 1].last().timeMs
        }

}
