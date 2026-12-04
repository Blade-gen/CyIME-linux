package com.kingzcheung.xime.translate

import com.kingzcheung.xime.model.BuiltinModelCatalog
import com.kingzcheung.xime.model.DownloadMirrors
import com.kingzcheung.xime.plugin.core.lua.OfflineTranslateHostApi
import com.kingzcheung.xime.translate.OfflineTranslation.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTranslationTest {
    @Test fun routesShareExistingEnglishModels() {
        fun ids(from: String, to: String) = OfflineTranslation.route(from, to)?.map { it.modelId }
        assertEquals(listOf("translate-zh-en", "translate-en-ja"), ids("ZH", "ja"))
        assertEquals(listOf("translate-ja-en", "translate-en-zh"), ids("ja", "zh"))
        assertEquals(listOf("translate-zh-en"), ids("zh", "en"))
        assertEquals(listOf("translate-en-zh"), ids("en", "zh"))
        assertNull(ids("ja", "JA"))
        assertNull(ids("ko", "zh"))
    }

    @Test fun secondEngineReceivesIntermediateTextAndOnlyFinalOutputIsReturned() {
        val calls = mutableListOf<Pair<String, String>>()
        val route = OfflineTranslation.route("ja", "zh")!!
        val result = OfflineTranslation.runRoute(route, "明日会いましょう。") { step, text ->
            calls.add(step.modelId to text)
            if (step.from == "ja") "See you tomorrow." else "明天见。"
        }
        assertEquals(listOf("translate-ja-en" to "明日会いましょう。", "translate-en-zh" to "See you tomorrow."), calls)
        assertEquals("明天见。", result)
        var runs = 0
        assertTrue(runCatching { OfflineTranslation.runRoute(route, "明日") { _, _ -> runs++; " " } }.isFailure)
        assertEquals(1, runs)
    }

    @Test fun aPartialDownloadCanNeverReportReady() {
        val installed = Part(50L shl 20, true, null)
        val missing = Part(48L shl 20, false, null)
        val busy = missing.copy(progress = .5f)
        fun status(vararg parts: Part) = OfflineTranslation.routeStatus(parts.toList())
        assertEquals(OfflineTranslateHostApi.STATE_MISSING, status(installed, missing).state)
        assertEquals(48, status(installed, missing).sizeMb)
        assertEquals(OfflineTranslateHostApi.STATE_MISSING, status(busy, missing).state)
        assertEquals(OfflineTranslateHostApi.STATE_DOWNLOADING, status(installed, busy).state)
        assertEquals(75, status(installed, busy).progress)
        assertEquals(OfflineTranslateHostApi.STATE_READY, status(installed, installed).state)
    }

    @Test fun eachRuntimeFileHasBothRegionalSourcesAndIntegrityMetadata() {
        for (leg in OfflineTranslation.directions) {
            val files = BuiltinModelCatalog.models.single { it.id == leg.modelId }.files
            assertEquals(setOf(leg.model, leg.sourceVocabulary, leg.targetVocabulary, leg.shortlist), files.map { it.name }.toSet())
            for (file in files) {
                assertTrue(file.sha256.matches(Regex("[a-f0-9]{64}")))
                assertTrue(file.sizeBytes > 0)
                for (domestic in listOf(true, false)) {
                    val urls = DownloadMirrors.candidates(file.downloadUrl, file.mirrors, domestic)
                    assertEquals(domestic, DownloadMirrors.isDomestic(urls.first()))
                    assertEquals(!domestic, DownloadMirrors.isDomestic(urls.last()))
                }
            }
        }
    }
}
