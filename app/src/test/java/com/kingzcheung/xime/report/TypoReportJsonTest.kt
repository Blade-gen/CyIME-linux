package com.kingzcheung.xime.report

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TypoReportJsonTest {
    private val report = TypoReport(
        id = "a1b2c3d4", kind = TypoReport.Kind.RETYPED, day = "2026-11-23",
        method = "kb/zh_hans/pinyin/qwerty", methodName = "中文 · 全拼 · 26键",
        keys = "zhezhoudezhoubaowoyigezidouhaimeixiezenmeban",
        shown = listOf("这周德州抱我一个字都还没写怎么办", "这周"),
        wrong = "这周德州抱我一个字都还没写怎么办", right = "这周的周报我一个字都还没写怎么办",
        rightFrom = TypoReport.RightFrom.RETYPED, rightKeys = "zhezhoudezhoubao",
    )

    @Test fun localRoundTrip() {
        assertEquals(report, TypoReport.fromJson(JSONObject(report.toJson().toString())))
    }

    @Test fun uploadLineHasFormatAndNoTime() {
        val o = JSONObject(report.toUploadJson("0123456789abcdef", "1.16.0"))
        assertEquals(TypoReport.FORMAT, o.getString("format"))
        assertEquals(1, o.getInt("v"))
        assertEquals("0123456789abcdef", o.getString("writer"))
        assertEquals("2026-11-23", o.getString("day"))
        assertEquals(setOf("format", "v", "writer", "app", "id", "kind", "day", "method", "method_name", "keys",
            "shown", "wrong", "right", "right_from", "right_keys"), o.keys().asSequence().toSet())
    }

    @Test fun brokenLineIsSkipped() {
        assertEquals(null, TypoReport.fromJson(JSONObject("{\"kind\":\"retyped\"}")))
    }
}
