package com.kingzcheung.xime.feedback

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackReportTest {
    @Test fun recordingCapsStopManualAndContinuousSamplingSeparately() {
        val manual = FeedbackRecorder.Live("abcdef123456", Recording.Mode.MANUAL, 100)
        val ring = manual.copy(mode = Recording.Mode.ALWAYS)
        assertFalse(manual.atLimit(100, 0))
        assertTrue(manual.atLimit(100, 8L * 1024 * 1024))
        assertTrue(manual.atLimit(100 + FeedbackRecorder.MAX_MANUAL_MS, 0))
        assertFalse(ring.atLimit(100 + FeedbackRecorder.MAX_MANUAL_MS, 8L * 1024 * 1024))
        assertTrue(ring.atLimit(100 + FeedbackRecorder.MAX_ALWAYS_MS, 0))
        assertTrue(manual.copy(mode = Recording.Mode.CRASH).atLimit(100, 0))
    }

    private val part = FeedbackReport.Part("abcdef123456", Recording.Mode.MANUAL, 1_764_000_000_000, 1_764_000_060_000, "",
        "2026-11-26 17:05:01.123 I/InputLifecycle: start app=com.tencent.mm\n")
    private val report = FeedbackReport("K3F9QX", "微信里九键打着打着候选栏不见了", "", listOf("机型" to "samsung SM-S9180"),
        listOf("keyboard_theme" to "auto"), listOf(part))

    @Test fun uploadJsonHasExactlyTheAgreedFields() {
        val o = JSONObject(report.toUploadJson("0123456789abcdef", "1.16.0", 1_764_000_100_000))
        assertEquals(setOf("format", "v", "writer", "app", "id", "sent", "problem", "steps", "device", "settings", "logs"),
            o.keys().asSequence().toSet())
        assertEquals(FeedbackReport.FORMAT, o.getString("format"))
        assertEquals("K3F9QX", o.getString("id"))
        assertEquals("samsung SM-S9180", o.getJSONObject("device").getString("机型"))
        val log = o.getJSONArray("logs").getJSONObject(0)
        assertEquals(setOf("id", "mode", "start", "end", "crash", "text"), log.keys().asSequence().toSet())
        assertEquals("manual", log.getString("mode"))
        assertTrue(log.getString("start").endsWith("Z"))
    }

    @Test fun codesAvoidLookAlikeCharacters() {
        repeat(200) {
            val code = FeedbackReport.newCode()
            assertTrue(code, FeedbackReport.validCode(code))
            assertFalse(code, code.any { it in "01OIL" })
        }
    }

    @Test fun longLogsKeepTheirTail() {
        val text = (1..1000).joinToString("\n", postfix = "\n") { "2026-11-26 17:05:01.123 I/T: line $it" }
        val trimmed = FeedbackReport.trimLogs(listOf(part.copy(text = text)), 4000).single().text
        assertTrue(trimmed.length <= 4000 + 40)
        assertTrue(trimmed.startsWith("（前面 "))
        assertTrue(trimmed.trimEnd().endsWith("line 1000"))
    }

    @Test fun shareTextReadsOnItsOwn() {
        val text = report.toShareText("1.16.0", 1_764_000_100_000)
        assertTrue(text.startsWith("CyIME 问题反馈 K3F9QX"))
        assertTrue("微信里九键打着打着候选栏不见了" in text)
        assertTrue("keyboard_theme = auto" in text)
        assertTrue("start app=com.tencent.mm" in text)
    }

    @Test fun settingsSnapshotKeepsOnlyPlainValues() {
        val all = mapOf(
            "keyboard_theme" to "auto", "candidate_count" to 6, "haptic" to true, "menu_buttons" to "settings,arrange",
            "stt_corrections_text" to "teh=the", "custom_phrase" to "我的地址", "clipboard_sync_host" to "192.168.1.2",
            "plugin_note" to "我写的备注", "server_url" to "https://a.b", "deployment_hash" to "a1b2c3",
            "voice_lang" to "zh-CN", "contact_name" to "x",
        )
        val kept = SettingsSnapshot.filter("", all).toMap()
        assertEquals(setOf("candidate_count", "deployment_hash", "haptic", "keyboard_theme", "menu_buttons", "voice_lang"), kept.keys)
        assertEquals("6", kept["candidate_count"])
    }

    @Test fun processesAreMergedByTimeWithStackTracesAttached() {
        val main = listOf(
            "2026-11-26 17:05:01.100 I/A: one",
            "2026-11-26 17:05:03.000 E/A: boom",
            "java.lang.IllegalStateException",
            "\tat x.y(Z.kt:1)",
        )
        val asr = listOf("2026-11-26 17:05:02.000 W/Asr: two")
        assertEquals(listOf(
            "2026-11-26 17:05:01.100 I/A: one",
            "2026-11-26 17:05:02.000 [asr] W/Asr: two",
            "2026-11-26 17:05:03.000 E/A: boom",
            "java.lang.IllegalStateException",
            "\tat x.y(Z.kt:1)",
        ), LogMerge.merge(listOf("" to main, "asr" to asr)))
    }

    @Test fun recordingMetaRoundTrips() {
        val r = Recording("abcdef123456", Recording.Mode.CRASH, 1, 2, 3, 4, uploaded = true, crash = "闪退 NullPointerException")
        assertEquals(r, Recording.fromJson(JSONObject(r.toJson().toString())))
        assertEquals(null, Recording.fromJson(JSONObject("{\"id\":\"../x\",\"mode\":\"manual\"}")))
    }

    @Test fun liveMarkerParses() {
        val l = FeedbackRecorder.Live("abcdef123456", Recording.Mode.ALWAYS, 5)
        assertEquals(l, FeedbackRecorder.Live.parse(l.toJson()))
        assertEquals(null, FeedbackRecorder.Live.parse("{\"id\":\"abcdef123456\",\"mode\":\"crash\",\"start\":1}"))
        assertEquals(null, FeedbackRecorder.Live.parse("garbage"))
    }
}
