package com.kingzcheung.xime.plugin

import android.app.Application
import android.content.Context
import com.kingzcheung.xime.plugin.core.config.PluginConfigStore
import com.kingzcheung.xime.util.FileLogger

class PluginConfigStoreImpl(
    private val app: Application,
    private val pluginId: String,
    private val cipher: ValueCipher = SecureValueCipher
) : PluginConfigStore {

    private val prefs: android.content.SharedPreferences =
        app.getSharedPreferences("plugin_cfg_$pluginId", Context.MODE_PRIVATE)

    override fun get(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        return when (val read = cipher.read(stored)) {
            is ValueCipher.Read.Value -> read.text
            ValueCipher.Read.Broken -> {
                // 日志只记插件和键名，不记值
                FileLogger.w(TAG, "插件配置读不出（不是这台手机的钥匙加密的）：$pluginId/$key")
                null
            }
            is ValueCipher.Read.Unavailable -> {
                FileLogger.w(TAG, "插件配置这会儿读不出，值还在，不许插件覆盖：$pluginId/$key（${read.cause?.javaClass?.simpleName}）")
                null
            }
        }
    }

    override fun isUnreadable(key: String): Boolean {
        val stored = prefs.getString(key, null) ?: return false
        return cipher.read(stored) is ValueCipher.Read.Unavailable
    }

    override fun set(key: String, value: String) {
        prefs.edit().putString(key, cipher.encrypt(value)).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun keys(): Set<String> = prefs.all.keys

    private companion object {
        const val TAG = "PluginConfigStore"
    }
}
