package com.kingzcheung.xime.plugin.core.config

interface PluginConfigStore {
    fun get(key: String): String?
    fun set(key: String, value: String)
    fun remove(key: String)
    fun keys(): Set<String>

    /**
     * 这个键存着值，但这会儿读不出（[get] 给的是 null）：系统钥匙一时取不到，过一会儿还能读。
     * 插件见 null 会当成「没填」写默认值，盖掉用户填的，所以这时不许插件改它（见 LuaHostApiImpl.configSet）。
     */
    fun isUnreadable(key: String): Boolean = false
}

object NoopPluginConfigStore : PluginConfigStore {
    override fun get(key: String): String? = null
    override fun set(key: String, value: String) {}
    override fun remove(key: String) {}
    override fun keys(): Set<String> = emptySet()
}
