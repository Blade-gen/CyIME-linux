package com.kingzcheung.xime.speech

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 语音起不来时说清原因；模型类问题点提示能去设置下载（11-25 用户）。 */
class SpeechStartProblemsTest {
    @Test fun modelProblemsPointToSettings() {
        assertTrue(SpeechStartProblems.opensSettings(SpeechStartProblems.modelMissing("中文")))
        assertTrue(SpeechStartProblems.modelMissing("中文").contains("没下载"))
        assertTrue(SpeechStartProblems.opensSettings(SpeechStartProblems.languageUnsupported("日语")))
        assertTrue(SpeechStartProblems.opensSettings(SpeechStartProblems.loadFailed("bad file")))
        assertTrue(SpeechStartProblems.opensSettings(SpeechStartProblems.PROCESS_DIED))
        assertTrue(SpeechStartProblems.opensSettings(SpeechStartProblems.NOT_READY))
        assertTrue(SpeechStartProblems.opensSettings(SpeechStartProblems.UNKNOWN))
    }

    @Test fun otherProblemsSayWhatToDoWithoutTheSettingsLink() {
        assertFalse(SpeechStartProblems.opensSettings(SpeechStartProblems.SERVICE_UNAVAILABLE))
        assertFalse(SpeechStartProblems.opensSettings(SpeechStartProblems.runtimeMissing("x")))
        assertFalse(SpeechStartProblems.opensSettings("录音已停止：麦克风被占用"))
        assertFalse(SpeechStartProblems.UNKNOWN.contains("启动语音引擎失败"))
    }
}
