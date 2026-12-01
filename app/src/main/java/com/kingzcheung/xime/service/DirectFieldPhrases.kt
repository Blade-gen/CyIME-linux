package com.kingzcheung.xime.service

/**
 * 直接上屏的框（登录页的手机号框、数字框：键盘强制数字，按键不经过引擎）里自己填的格。
 * 群友 suoyine 12-01：把数字键盘左栏改成手机号，在手机号框里点了没反应；普通聊天框可以。
 */
internal object DirectFieldPhrases {
    /** 多字的键是不是数字键盘左栏、数字行里自己填的一格（是就按填的字上屏，不是就是功能键）。 */
    fun isCellText(key: String, cells: List<String>): Boolean = key.length > 1 && key in cells
}
