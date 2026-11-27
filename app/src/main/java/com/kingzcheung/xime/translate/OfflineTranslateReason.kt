package com.kingzcheung.xime.translate

/** 离线翻译引擎加载不了的原因，一句人话（设置页「中译英：用不了离线翻译，…」）。只看这几个事实，单测不用 Android。 */
internal fun offlineTranslateUnsupportedReason(supports64: Boolean, is64: Boolean, libraryPresent: Boolean, error: Throwable?): String = when {
    !supports64 -> "这台手机是 32 位系统，离线翻译只有 64 位的"
    !is64 -> "装的是 32 位安装包，请装 arm64-v8a 安装包"
    !libraryPresent && error is UnsatisfiedLinkError && error.message.orEmpty().contains("couldn't find") ->
        "安装后缺少离线翻译引擎文件，请重装安装包"
    else -> "引擎加载失败（" + (error?.message ?: error?.javaClass?.simpleName ?: "原因不明")
        .lineSequence().first().trim().take(120) + "）"
}
