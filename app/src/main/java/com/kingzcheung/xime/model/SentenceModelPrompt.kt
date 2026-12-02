package com.kingzcheung.xime.model

import android.content.Context
import com.kingzcheung.xime.settings.SettingsPreferences
import java.io.File

/**
 * 轻量版不带整句模型（106–109 下载量 46%）。新装的人在推荐配置里选（[SetupGuidePlanner.asksSentenceModel]），
 * 已经装着的人升级后看不到推荐配置，所以设置首页问一次：小模型（强烈推荐）、完整模型，或者以后再说（12-02 他）。
 * 答过就不再问，以后在模型管理里随时能下。
 */
object SentenceModelPrompt {
    private const val KEY_SHOWN = "sentence_model_prompt_shown"

    fun shouldShow(context: Context): Boolean {
        if (com.kingzcheung.xime.BuildConfig.BUNDLED_MODELS || com.kingzcheung.xime.BuildConfig.ELDER) return false
        if (SettingsPreferences.getPrefsPublic(context).getBoolean(KEY_SHOWN, false)) return false
        // 新装、还没做完首次设置的人先看推荐配置，那里有同一个选择。
        if (!SetupGuide.isShown(context) && !SettingsPreferences.isSetupCompleted(context)) return false
        if (File(context.filesDir, "rime/t9_ngram.lm").isFile) return false
        // 在模型管理里删掉或停用过整句模型，是用户自己的选择。
        if (CandidateModelAssets.isDisabledAsset(context, "t9_ngram.lm")) return false
        return CandidateModelCatalog.NGRAM_TIERS.none { id ->
            ModelManager.isModelDownloaded(context, id) || DefaultModelInstaller.isPendingDefault(context, id)
        }
    }

    /** 这一档要下载多少（字节），没有这个模型时为 0。 */
    fun bytes(id: String): Long = ModelManager.getModel(id)?.files?.sumOf { it.sizeBytes } ?: 0L

    /** [id] 是要下的那一档；null 是「以后再说」。和推荐配置选好的模型一样排队：移动数据下等 Wi-Fi，失败重试。 */
    fun answer(context: Context, id: String?) {
        SettingsPreferences.getPrefsPublic(context).edit().putBoolean(KEY_SHOWN, true).apply()
        if (id != null) DefaultModelInstaller.requestGuided(context, setOf(id), allowMetered = false)
    }
}
