package com.kingzcheung.xime.ui.keyboard

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.CustomKeyboardLayout
import com.kingzcheung.xime.settings.CustomKeyboardLayouts
import com.kingzcheung.xime.settings.DoublePinyinScheme
import com.kingzcheung.xime.settings.EngineProfile
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputLayout
import com.kingzcheung.xime.settings.InputProfile
import com.kingzcheung.xime.settings.InputProfiles
import com.kingzcheung.xime.settings.InputScheme
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.LayoutFeature
import com.kingzcheung.xime.settings.LayoutFeatures
import com.kingzcheung.xime.settings.LayoutKind
import com.kingzcheung.xime.settings.LayoutTraits
import com.kingzcheung.xime.settings.TapCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/**
 * 12-07 群友（自建均匀十八键 + 自然码）：长按候选不能局部修改，开关开着也没用。自建双字母合并键布局的键点按只送
 * 一个小写字母（we 送 w），和乱序十七一样能拖选改局部；改的时候按的键原样接到编码后面。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class CustomMergedSentenceEditTest {
    @Test fun customEighteenKeyLayoutGetsDragEditForPinyinAndDoublePinyin() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val board = listOf("w", "r", "y", "o", "a", "d", "j", "c")
            .fold(CustomKeyboardLayout.fresh()) { layout, key -> layout.merge(key) }
        assertEquals(18, board.typingRows().flatten().size)
        val rows = board.rows.joinToString("/") { it.joinToString(",") }
        File(app.filesDir, "custom-keyboard-layouts.json")
            .writeText("""[{"id":"${board.id}","name":"均匀十八键","rows":"$rows"}]""")
        val layout = CustomKeyboardLayouts.load(app).single { it.id == board.id }
        val keys = InputProfiles.customLayout(layout)
        assertEquals(LayoutKind.MERGED, keys.kind)
        assertTrue(KeysConfigHelper.tapsSingleLetters(layout.id))
        // 能力从键上推出来（LayoutFeatures），不看布局叫什么：we 键送 w，有合并键。
        val traits = LayoutTraits.of(keys)
        assertEquals(TapCode.LOWERCASE_LETTER, traits.tap)
        assertTrue(traits.mergedKeys)

        val pinyin = InputProfile(InputLanguage.CHINESE, InputScheme.PINYIN, keys, EngineProfile.Rime(layout.id))
        assertTrue("自建十八键全拼", usesSentenceDragEdit(pinyin))
        val natural = DoublePinyinScheme.layoutVariantId("double_pinyin_ziranma", layout.id)
        val double = InputProfile(InputLanguage.CHINESE, InputScheme.DOUBLE_PINYIN, keys, EngineProfile.Rime(natural))
        assertTrue("自建十八键双拼", usesSentenceDragEdit(double))
        assertFalse("五笔不开", usesSentenceDragEdit(double.copy(scheme = InputScheme.WUBI)))
        // 其它按布局能力开的功能也自动有，不用逐个补。
        assertTrue("左栏选读音", LayoutFeatures.supports(LayoutFeature.SYLLABLE_RAIL, pinyin))
        assertTrue("辅助码", LayoutFeatures.supports(LayoutFeature.AUX_CODE, double))

        // 改的时候点 we 键送的是 w：原样接到编码后面，不换成 14 键的大写代表字母。
        assertEquals("w", sentenceEditKey("w", merged14 = false))
        assertEquals("e", sentenceEditKey("e", merged14 = false))

        // 14 键另外处理（大写代表字母），不算这一类；没读到的布局不开。
        assertFalse(KeysConfigHelper.tapsSingleLetters("qwerty_14"))
        assertTrue(usesSentenceDragEdit(pinyin.copy(layout = InputLayout.MERGED14)))
        assertFalse(KeysConfigHelper.tapsSingleLetters("custom_pinyin_" + "0".repeat(32)))
    }
}
