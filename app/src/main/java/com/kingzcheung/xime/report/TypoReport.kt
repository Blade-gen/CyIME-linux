package com.kingzcheung.xime.report

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条「打错的句子」：打的键、出来的错句、想打的句子（可以没有）。
 *
 * 只存在这台手机上（[TypoReports]），用户在「打错的句子」页看过、点上传才发出去。
 * 不记输入框前后的文字、不记在哪个应用里打的、不记几点钟，只记哪一天。
 * 上传格式见 docs：`cyime-typo-report` 第 [VERSION] 版，一行一条 JSON。
 */
data class TypoReport(
    val id: String,
    val kind: Kind,
    /** 哪一天（yyyy-MM-dd），不记几点。 */
    val day: String,
    /** 输入方式（打字统计的「语言 · 方案 · 布局」id，如 kb/zh_hans/pinyin/qwerty）。 */
    val method: String,
    val methodName: String,
    /** 引擎收到的按键（全拼、双拼是字母，九键是数字）；拿不到时为空。 */
    val keys: String,
    /** 打完这串键时候选栏前几个（最多 [MAX_SHOWN] 个），第一个就是当时的首选。 */
    val shown: List<String>,
    /** 出来的错句：删了重打的是上屏又删掉的那句，其余是首选。 */
    val wrong: String,
    /** 想打的句子；不知道时为空，电脑上再猜（见 tools/typo_reports）。 */
    val right: String = "",
    val rightFrom: RightFrom = RightFrom.NONE,
    /** 打对的那次的按键（删了重打时）；和 [keys] 一样说明对的句子本来就在候选里。 */
    val rightKeys: String = "",
) {
    enum class Kind(val id: String, val label: String) {
        /** 正在打，候选里没有想要的，点了「打错了」。 */
        STUCK("stuck", "打不出来"),
        /** 上屏后整段删掉，接着打了别的。 */
        RETYPED("retyped", "删了重打"),
        /** 首选不对，手动选了别的（四个字以上）。 */
        PICKED("picked", "首选不对");

        companion object { fun of(id: String) = entries.firstOrNull { it.id == id } }
    }

    enum class RightFrom(val id: String) {
        NONE("none"),
        /** 删掉后重打的。 */
        RETYPED("retyped"),
        /** 用户在候选栏里选出来的。 */
        PICKED("picked"),
        /** 用户在「打错的句子」页从候选里点的。 */
        CHOSEN("chosen"),
        /** 用户在「打错的句子」页自己写的。 */
        TYPED("typed");

        companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: NONE }
    }

    /** 在页面上改了想打的句子；清空就回到「不知道」。 */
    fun withRight(text: String, from: RightFrom): TypoReport {
        val clean = text.trim()
        return copy(right = clean, rightFrom = if (clean.isEmpty()) RightFrom.NONE else from,
            rightKeys = if (clean == right) rightKeys else "")
    }

    /** 本机存的那一行（比上传的多不了什么，少了编号和版本）。 */
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("kind", kind.id)
        .put("day", day)
        .put("method", method)
        .put("method_name", methodName)
        .put("keys", keys)
        .put("shown", JSONArray(shown))
        .put("wrong", wrong)
        .put("right", right)
        .put("right_from", rightFrom.id)
        .put("right_keys", rightKeys)

    /** 上传的一行：加上格式、版本、随机编号、应用版本。[writer] 是本机随机生成的编号，不含账号或设备标识。 */
    fun toUploadJson(writer: String, app: String): String = toJson()
        .put("format", FORMAT)
        .put("v", VERSION)
        .put("writer", writer)
        .put("app", app)
        .toString()

    companion object {
        const val FORMAT = "cyime-typo-report"
        const val VERSION = 1
        const val MAX_SHOWN = 5

        fun fromJson(o: JSONObject): TypoReport? {
            val kind = Kind.of(o.optString("kind")) ?: return null
            val wrong = o.optString("wrong")
            if (wrong.isEmpty()) return null
            val shown = o.optJSONArray("shown")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
            return TypoReport(
                id = o.optString("id").ifEmpty { return null },
                kind = kind,
                day = o.optString("day"),
                method = o.optString("method"),
                methodName = o.optString("method_name"),
                keys = o.optString("keys"),
                shown = shown.take(MAX_SHOWN),
                wrong = wrong,
                right = o.optString("right"),
                rightFrom = RightFrom.of(o.optString("right_from")),
                rightKeys = o.optString("right_keys"),
            )
        }
    }
}
