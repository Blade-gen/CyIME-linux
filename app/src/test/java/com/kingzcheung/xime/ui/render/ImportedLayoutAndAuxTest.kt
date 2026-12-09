package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.service.AuxCodeController
import com.kingzcheung.xime.service.CustomMergedSwipe
import com.kingzcheung.xime.service.InputUIState
import com.kingzcheung.xime.settings.*
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.CandidateBar
import com.kingzcheung.xime.ui.keyboard.CandidateBarCallbacks
import com.kingzcheung.xime.ui.keyboard.CandidateBarState
import com.kingzcheung.xime.ui.keyboard.CandidateBarVisuals
import com.kingzcheung.xime.ui.settings.AuxCodeSettingsContent
import com.kingzcheung.xime.ui.settings.InputProfileSelectors
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w390dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportedLayoutAndAuxTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun clear() {
        InputProfiles.updateInstalled(emptyList())
        LetterLayouts.setForTest(InputLanguage.CHINESE, null)
        KeysConfigHelper.clearSchemaBindingsForTest()
    }

    @Test fun directSwitchPreservesTheSelectedTableAndOldPreference() {
        val app = rule.activity.application
        val prefs = SettingsPreferences.getPrefsPublic(app)
        prefs.edit().putString(SpellingPatches.AUX_CODE_KEY, "flypy")
            .putBoolean(AuxCodeController.AUTO_KEY, true).commit()
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        rule.setContent { XimeTheme(darkTheme = false) { AuxCodeSettingsContent {} } }
        fun choose() = rule.onNodeWithText("双拼直接辅助").performScrollTo().performClick()
        rule.onNodeWithText("直接辅助 · 拼音后直接接形码（仅开此项时隐藏「辅」键）").performScrollTo().assertIsDisplayed()
        shot("direct")
        choose()
        rule.onNodeWithText("间接辅助 · 点候选栏右侧「辅」再补码").assertIsDisplayed()
        assertFalse(prefs.getBoolean(AuxCodeController.AUTO_KEY, true))
        shot("indirect")
        choose()
        assertTrue(prefs.getBoolean(AuxCodeController.AUTO_KEY, false))
        assertEquals("flypy", prefs.getString(SpellingPatches.AUX_CODE_KEY, null))
    }

    @Test fun candidateBarAuxButtonMatchesEdgeStyleAndActiveState() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        var open by mutableStateOf(false)
        val state = CandidateBarState.ChineseCandidates(
            inputText = "dv",
            candidates = listOf("对", "队", "堆", "兑", "怼"),
            comments = listOf("", "", "", "", ""),
            hasMore = true,
        )
        rule.setContent {
            XimeTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        CandidateBar(
                            state = state,
                            auxCodeShown = true,
                            auxCodeOpen = open,
                            onAuxCode = { open = !open },
                            visuals = CandidateBarVisuals(
                                backgroundColor = androidx.compose.ui.graphics.Color(0xFF1E1E1E),
                                textColor = androidx.compose.ui.graphics.Color(0xFFEAEAEA),
                                dividerColor = androidx.compose.ui.graphics.Color(0xFF3A3A3A),
                                isDarkTheme = true,
                            ),
                            callbacks = CandidateBarCallbacks(
                                onCandidateSelect = {},
                                onCancelInput = {},
                                onShowMoreCandidates = {},
                            ),
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag("candidate-aux-code").assertIsDisplayed()
        shot("aux-bar-closed")
        rule.onNodeWithTag("candidate-aux-code").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("candidate-aux-code-open").assertIsDisplayed()
        shot("aux-bar-open")
    }

    @Test fun sameNameCannotStealAnImportedSchemesLayout() {
        val app = rule.activity.application
        val id = "custom_pinyin_" + "3".repeat(32)
        File(app.filesDir, "custom-keyboard-layouts.json").writeText("""[
            {"formatVersion":3,"id":"$id","name":"首道19","rows":"qw,er,ty,ui,o,p/as,d,f,gh,jk,l/z,x,c,v,b,n,m"}
        ]""")
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        fun imported(base: String, variant: Boolean) = SchemaMeta(
            if (variant) DoublePinyinScheme.layoutVariantId(base, id) else base, "万象拼音PRO",
            language = InputLanguage.CHINESE, scheme = InputScheme.EXTERNAL, generatedLayout = variant)
        // 真实文件发现和生成流程。用户只导入了自己的方案，目录里没有内置小鹤模板。
        val dir = SchemaManager.getRimeDir(app).apply { mkdirs() }
        val source = File(dir, "wanxiang_pro.schema.yaml")
        source.writeText("""
            schema:
              schema_id: wanxiang_pro
              name: 万象拼音PRO
            engine:
              translators: [script_translator]
            translator:
              dictionary: wanxiang_pro
            speller:
              alphabet: abcdefghijklmnopqrstuvwxyz
        """.trimIndent())
        DoublePinyinSchemes.install(app, dir)
        val discovered = SchemaManager.discoverSchemas(app)
        val original = discovered.single { it.schemaId == "wanxiang_pro" }
        val merged = discovered.single { it.generatedLayout }
        assertEquals(InputScheme.EXTERNAL, merged.scheme)
        assertEquals(InputLanguage.CHINESE, merged.language)
        val meta = listOf(imported("other", false), imported("other", true), original, merged, SchemaMeta(id, "首道19"))
        InputProfiles.updateInstalled(meta)
        val installed = meta.map { it.toSchemaInfo() }
        val both = SchemaPicking.offered(installed, listOf("other", "wanxiang_pro", id))
        var selected by mutableStateOf(original.toSchemaInfo())
        assertNull(InputProfileSelection.changeLayout(both.filterNot { it.schemaId == merged.schemaId }, selected, id))
        assertEquals(InputProfileSelection.LayoutSwitch(merged.toSchemaInfo(), true),
            InputProfileSelection.switchLayout(both, selected, id))
        val entries = SchemaPicking.offered(installed, listOf("wanxiang_pro", id))
        rule.setContent {
            XimeTheme(darkTheme = true) {
                Surface(Modifier.fillMaxSize()) {
                    Column { InputProfileSelectors(entries, selected) { selected = it } }
                }
            }
        }
        fun pick(layout: String) {
            rule.onNodeWithTag("layout-choice:${InputLanguage.CHINESE.id}:option:$layout", true).performClick()
            rule.waitForIdle()
        }
        pick(id)
        assertEquals(merged.schemaId, selected.schemaId)
        assertEquals(id, KeysConfigHelper.letterLayout(selected.schemaId, false)?.id)
        assertEquals(InputScheme.EXTERNAL, selected.profile.scheme)
        assertTrue(SchemaPicking.schemeRow(entries, selected).any { it.schemaId == merged.schemaId })
        shot("imported19")
        CustomMergedSwipe.dispatch(CustomKeyboardLayouts.find(id), "ty", "t") {
            val swipe = checkNotNull(CustomMergedSwipe.take())
            assertNotNull(swipe.exactKeyCode(it, false, InputUIState(currentSchemaId = selected.schemaId)))
            assertNull(swipe.exactKeyCode(it, false, InputUIState(currentSchemaId = original.schemaId)))
        }
        pick(InputLayout.QWERTY.id)
        assertEquals(original.schemaId, selected.schemaId)
    }

    private fun shot(name: String) {
        val dir = System.getenv("CYIME_RENDER_OUT") ?: return
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { view.draw(android.graphics.Canvas(image)) }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
