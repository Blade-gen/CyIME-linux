package com.kingzcheung.xime.speech

import android.content.Context
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputModes
import com.kingzcheung.xime.settings.SettingsPreferences

/**
 * ASR 后端工厂。优先使用本地 sherpa-onnx 离线后端（[AsrSupport]），
 * 不可用时由调用方回退到在线插件。
 */
object AsrBackendFactory {
    internal var testFactoryOverride: ((Context) -> AsrBackend?)? = null

    fun create(context: Context): AsrBackend? {
        val override = testFactoryOverride
        return if (override != null) override(context) else AsrSupport.create(context)
    }

    /** 本地引擎显示名。 */
    fun getLocalName(): String? = AsrSupport.getLocalName()

    /** 预热本地模型并保持常驻（打开"本地识别"开关时调用）。 */
    fun warmup(context: Context, language: InputLanguage =
        InputModes.languageOf(SettingsPreferences.getCurrentSchema(context))) {
        if (language != InputLanguage.UNSPECIFIED) AsrSupport.warmup(context, language)
    }

    /** 卸载常驻模型（关闭"本地识别"开关时调用）。 */
    fun releaseModel() = AsrSupport.releaseModel()

    fun updateRetention() = AsrSupport.updateRetention()

    /** 键盘收起：系统缺内存时卸掉空闲的语音模型。 */
    fun keyboardHidden() = AsrSupport.keyboardHidden()
}
