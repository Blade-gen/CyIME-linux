package com.kingzcheung.xime.glide

import com.kingzcheung.xime.speech.WordLanguageModel
import com.kingzcheung.xime.speech.WordNgram
import java.io.File

/**
 * 中文滑行按前文选编码用的东西（11-16：U、I、O 挨着，「一块」「愉快」划出来几乎一样，只看形状和词频分不开）：
 * 词组模型（rime/t9_ngram.lm，九键和整句共用的那份）和抬手时取哪份前文。怎么打分、怎么重排见 [GlideContextScorer]、[GlideRanking]。
 */
internal object ChineseGlideContext {
    /**
     * 抬手时用哪份前文。开着实时预览时，预览写进输入框的组合文字（拼音或词）也在光标前，抬手时再读会把它当前文，
     * 预览和抬手后就按两份前文选编码；这一笔开过预览（[previewGesture] 是这一笔）就用预览开头取的 [previewLeft]，没开过才现读。
     */
    fun leftAtRelease(gesture: Int, previewGesture: Int, previewLeft: String?, read: () -> String?): String? =
        if (gesture >= 0 && previewGesture == gesture) previewLeft else read()

    @Volatile private var cached: Pair<String, WordNgram>? = null

    /** rime/t9_ngram.lm（完整或精简版）；没装或读不了时为空。按路径、大小、修改时间缓存，换了档就重新打开。 */
    fun model(filesDir: File): WordLanguageModel? {
        val file = File(filesDir, "rime/t9_ngram.lm")
        if (!file.isFile) return null
        val key = "${file.absolutePath}:${file.length()}:${file.lastModified()}"
        cached?.let { if (it.first == key) return it.second }
        return runCatching { WordNgram.open(file) }.getOrNull()?.also { cached = key to it }
    }
}
