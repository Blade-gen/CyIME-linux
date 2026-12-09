package com.kingzcheung.xime.service

import android.view.KeyEvent
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputLayout
import com.kingzcheung.xime.settings.InputProfiles
import com.kingzcheung.xime.settings.InputScheme
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.LayoutKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 注音（大千）：键盘的注音键帽、ImeKeyRouter 送的大千键码和 cyime_zhuyin 方案三者对得上。 */
class ZhuyinKeysTest {
    private fun repoFile(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            File(dir, rel).takeIf { it.exists() }?.let { return it }
            File(dir, "app/$rel").takeIf { it.exists() }?.let { return it }
            dir = dir.parentFile
        }
        error("file not found: $rel")
    }

    private val schema by lazy { repoFile("src/main/assets/rime_chinese/cyime_zhuyin.schema.yaml").readText() }

    /** 方案 preedit_format 的 xlit：大千键码 → 屏上显示的注音符号。 */
    private fun preeditMap(): Map<Char, Char> {
        val (source, target) = Regex("""xlit\|([^|]+)\|([^|]+)\|""").find(schema.substringAfter("preedit_format:"))!!.destructured
        assertEquals(source.length, target.length)
        return source.zip(target).toMap()
    }

    @Test fun `every key cap types a code of the schema that shows the same symbol`() {
        val rows = KeysConfigHelper.parseKeyboardLayoutYamlText(repoFile("src/main/assets/xime.yaml").readText(), "zhuyin")
            ?: error("xime.yaml 缺少 zhuyin rows")
        assertEquals(listOf(11, 10, 10, 10), rows.map { it.size })
        val alphabet = Regex("""alphabet: "([^"]+)"""").find(schema)!!.groupValues[1]
        val shown = preeditMap()
        val keys = rows.flatten()
        assertEquals("37 个注音符号和 4 个声调各一个键", 41, keys.toSet().size)
        for (key in keys) {
            val code = ZhuyinKeys.code(key) ?: error("$key has no 大千 code")
            assertTrue("$key → $code not in the speller alphabet", code in alphabet)
            assertEquals("$key → $code", key.single(), shown[code])
        }
        // 第一声是空格
        assertEquals('ˉ', shown[' '])
    }

    @Test fun `a tone only follows a syllable`() {
        assertFalse(ZhuyinKeys.takesTone(""))
        assertTrue(ZhuyinKeys.takesTone("su"))
        assertFalse(ZhuyinKeys.takesTone("su3"))
        assertFalse(ZhuyinKeys.takesTone("su "))
        assertFalse(ZhuyinKeys.takesTone("su'"))
        assertTrue(ZhuyinKeys.isTone(ZhuyinKeys.code("ˇ")!!))
        assertFalse(ZhuyinKeys.isTone(ZhuyinKeys.code("ㄅ")!!))
        assertNull(ZhuyinKeys.code("a"))
        assertNull(ZhuyinKeys.code("，"))
    }

    @Test fun `cyime_zhuyin is the Chinese zhuyin scheme on the 大千 layout`() {
        val profile = InputProfiles.describe("cyime_zhuyin")
        assertEquals(InputLanguage.CHINESE, profile.language)
        assertEquals(InputScheme.ZHUYIN, profile.scheme)
        assertEquals(InputLayout.ZHUYIN, profile.layout)
        assertFalse("注音没有拼音编辑", profile.capabilities.editablePinyin)
        assertEquals(LayoutKind.ZHUYIN, InputProfiles.resolveLayout("zhuyin").kind)
    }

    /** 注音用户 11-20：实体键盘打不出标点。, . 是 ㄝ ㄡ，标点在 Shift 上，Shift+, 是「，」（同 Rime 注音）。 */
    @Test fun `shifted punctuation goes to the schema punctuator`() {
        fun punct(key: String, code: Int, shift: Boolean = true, ctrl: Boolean = false) =
            isZhuyinHardwarePunctuation(key, code, shift, ctrl, alt = false, meta = false)
        assertTrue(punct("<", KeyEvent.KEYCODE_COMMA))
        assertTrue(punct(">", KeyEvent.KEYCODE_PERIOD))
        assertTrue(punct("?", KeyEvent.KEYCODE_SLASH))
        assertTrue(punct(":", KeyEvent.KEYCODE_SEMICOLON))
        assertTrue(punct("!", KeyEvent.KEYCODE_1))
        assertFalse("不按 Shift 的 , 是 ㄝ", punct(",", KeyEvent.KEYCODE_COMMA, shift = false))
        assertFalse("大写字母不是标点", punct("A", KeyEvent.KEYCODE_A))
        assertFalse("Ctrl 组合键交给应用", punct("<", KeyEvent.KEYCODE_COMMA, ctrl = true))
        assertFalse("数字小键盘照旧", punct("*", KeyEvent.KEYCODE_NUMPAD_MULTIPLY))
        // , . - 不翻页（是注音键或 Shift 标点），[ ] = 照旧翻页。
        assertFalse(zhuyinKeepsPagingKey(KeyEvent.KEYCODE_COMMA))
        assertFalse(zhuyinKeepsPagingKey(KeyEvent.KEYCODE_PERIOD))
        assertFalse(zhuyinKeepsPagingKey(KeyEvent.KEYCODE_MINUS))
        assertTrue(zhuyinKeepsPagingKey(KeyEvent.KEYCODE_LEFT_BRACKET))
        assertTrue(zhuyinKeepsPagingKey(KeyEvent.KEYCODE_EQUALS))
        val punctuator = schema.substringAfter("\npunctuator:").substringBefore("\nkey_binder:")
        assertTrue(punctuator.contains("half_shape/<: { commit: \"，\" }"))
        assertTrue(punctuator.contains("half_shape/>: { commit: \"。\" }"))
        // 全角的 < > 在 default.custom.yaml 里是列表，只能写字符串（见 ZhuyinSchemaFeaturesTest）。
        assertTrue(punctuator.contains("full_shape/<: \"，\""))
        assertTrue(punctuator.contains("full_shape/>: \"。\""))
    }

    @Test fun `enter commits the bopomofo on screen, not the key codes`() {
        assertTrue(usesMergedLetterKeys(InputLayout.ZHUYIN))
        assertEquals("ㄋㄧˇㄏㄠˇ", rawCompositionCommitText("su3cl3", "ㄋㄧˇ ㄏㄠˇ", t9 = false,
            merged14 = usesMergedLetterKeys(InputLayout.ZHUYIN)))
    }

    /** 注音用户 11-26：屏幕键盘没打声调按回车要直接上屏候选（同 Rime 注音、Gboard 注音），没有候选时才上屏注音符号。 */
    @Test fun `screen enter picks the highlighted candidate while composing zhuyin`() {
        assertTrue(ZhuyinKeys.enterSelectsCandidate(zhuyin = true, composing = true, candidateCount = 3))
        assertFalse(ZhuyinKeys.enterSelectsCandidate(zhuyin = true, composing = true, candidateCount = 0))
        assertFalse(ZhuyinKeys.enterSelectsCandidate(zhuyin = true, composing = false, candidateCount = 3))
        assertFalse(ZhuyinKeys.enterSelectsCandidate(zhuyin = false, composing = true, candidateCount = 3))
    }

    /** 注音用户 11-26：直角引号打不出来。注音键盘长按逗号出全形标点，第一个仍是逗号（手指下的默认项）。 */
    @Test fun `long press on the zhuyin comma key offers full-width punctuation`() {
        val keys = KeysConfigHelper.parseKeyboardYamlSection(repoFile("src/main/assets/xime.yaml").readText(), "zhuyin")
            ?: error("xime.yaml 缺少 zhuyin keys")
        val longPress = keys["'"]?.longPress ?: error("注音逗号键没有长按")
        assertEquals("bubble", longPress.display)
        val labels = longPress.values.map { it.label }
        assertEquals("，", labels.first())
        for (p in listOf("。", "、", "？", "！", "：", "「", "」", "『", "』")) assertTrue("缺 $p", p in labels)
        assertEquals(labels.size, labels.toSet().size)
        // 解析只取前 10 项（parseLongPress take(10)），多写的会悄悄丢掉。
        assertTrue(labels.size <= 10)
        // 空格左边的逗号键是标点键，不读按键配置：平板实测 11-26 长按只出逗号。要把配置里的这一组接到那个键上，
        // 只在注音键盘、中文状态；别的布局和英文状态没有长按气泡。
        val items = com.kingzcheung.xime.ui.keyboard.zhuyinCommaLongPressItems(zhuyin = true, ascii = false, gesture = keys["'"])
        assertEquals(labels, items)
        assertEquals(null, com.kingzcheung.xime.ui.keyboard.zhuyinCommaLongPressItems(zhuyin = false, ascii = false, gesture = keys["'"]))
        assertEquals(null, com.kingzcheung.xime.ui.keyboard.zhuyinCommaLongPressItems(zhuyin = true, ascii = true, gesture = keys["'"]))
    }

    /** 实体键盘照大千键位打（用户 11-18 jp4wu = ㄨㄣˋㄊㄧ 問題）：数字行和 , . / ; - 都是方案里的注音键码，字母不在这一组。 */
    @Test fun `hardware symbol keys are all zhuyin codes of the schema`() {
        val preedit = preeditMap()
        for (c in "1234567890,./;-") {
            assertTrue("$c", ZhuyinKeys.isHardwareSymbolCode(c.toString()))
            assertTrue("方案要认 $c", c in preedit)
        }
        assertTrue(ZhuyinKeys.isTone('4'))
        assertFalse(ZhuyinKeys.isHardwareSymbolCode("j"))
        assertFalse(ZhuyinKeys.isHardwareSymbolCode("="))
        assertFalse(ZhuyinKeys.isHardwareSymbolCode("44"))
    }

    /** 用户 11-18：轻声 ˙ 是修饰符号，以前被当标点，打 ㄉㄜ 再按 ˙ 把「ㄉㄜ˙」原样上屏。每个注音键帽都要进按键队列，不按标点上屏。 */
    @Test fun `every zhuyin key cap goes to the engine, not the punctuation path`() {
        val zhuyin = InputProfiles.describe("cyime_zhuyin")
        assertTrue(isLiteralPunctuation("˙"))
        assertTrue(zhuyinKeyIsCode("˙", false, zhuyin))
        val rows = KeysConfigHelper.parseKeyboardLayoutYamlText(repoFile("src/main/assets/xime.yaml").readText(), "zhuyin")!!
        for (key in rows.flatten()) assertTrue(key, zhuyinKeyIsCode(key, false, zhuyin))
        assertFalse(zhuyinKeyIsCode("˙", true, zhuyin))
        assertFalse(zhuyinKeyIsCode("˙", false, InputProfiles.describe("rime_ice")))
        assertFalse(zhuyinKeyIsCode("，", false, zhuyin))
    }

    /**
     * 注音邻键纠错（yuzlyn 12-01：ㄋㄢˊㄙㄥ 出不了「難用」）：按屏幕注音键盘的排法（第一排 11 键，二三排缩进半键，
     * 第四排 10 键加一键半删除键）量出的键位编成引擎的邻键表。键是大千键码，换行分隔（ㄤ 的键码是 ;），声调键不进表。
     */
    @Test fun `zhuyin neighbour map is built from the on-screen key positions, tones left out`() {
        val rows = KeysConfigHelper.parseKeyboardLayoutYamlText(repoFile("src/main/assets/xime.yaml").readText(), "zhuyin")!!
        val geometry = ZhuyinKeys.neighborGeometry
        val keys = mutableMapOf<Char, com.kingzcheung.xime.keyboard.LetterKeyRect>()
        var encoded = ""
        rows.forEachIndexed { row, caps ->
            val width = if (row == 3) 110f / 11.5f else 10f
            val start = if (row == 1 || row == 2) 5f else 0f
            caps.forEachIndexed { col, cap ->
                val code = geometry.code(cap) ?: return@forEachIndexed
                keys[code] = com.kingzcheung.xime.keyboard.LetterKeyRect(start + col * width, row * 14f, width, 14f)
                encoded = geometry.encode(keys)
            }
        }
        assertEquals("声调 ˊˇˋ˙ 不纠", 37, keys.size)
        for (tone in listOf("ˊ", "ˇ", "ˋ", "˙")) assertNull(geometry.code(tone))
        val near = encoded.split('\n').associate { it[0] to it.substring(2) }
        assertEquals(37, near.size)
        // ㄙ(n) 和 ㄩ(m) 在第四排挨着：按偏了要能互纠。
        assertTrue(near.getValue(ZhuyinKeys.code("ㄙ")!!).contains(ZhuyinKeys.code("ㄩ")!!))
        assertTrue(near.getValue(ZhuyinKeys.code("ㄩ")!!).contains(ZhuyinKeys.code("ㄙ")!!))
        assertTrue(near.getValue(';').isNotEmpty())
        assertFalse(near.values.any { list -> list.any { ZhuyinKeys.isTone(it) } })
        // 量得不全（键盘还没排完）时不交。
        assertEquals("", geometry.encode(keys.filterKeys { it != 'n' }))
        // 方案要开纠错，librime 才会用这张表。
        assertTrue(schema.contains("\n  enable_correction: true\n"))
        assertTrue(schema.contains("\n  cyime_neighbor_correction: true\n"))
        // 按偏的键不当「只打声母」读（ㄔㄘ 这类两个键原来要 0.2–0.7 秒）。
        assertTrue(schema.contains("\n  cyime_correct_into_initials: false\n"))
    }

    /** yuzlyn 12-01「碼字長一點就出現字母了」：编码条上没并进整句的尾巴是大千键码，要换回注音符号（云端实测的两处）。 */
    @Test fun `the unconverted tail shows bopomofo, not the 大千 key codes`() {
        assertEquals("ㄨㄛˇ ㄇㄣ˙ ㄒㄧㄢˋㄗ", ZhuyinKeys.displayPreedit("ㄨㄛˇ ㄇㄣ˙ ㄒㄧㄢˋy", "ji3ap7vu04y"))
        assertEquals("ㄨㄛˇ ㄇㄣ˙ ㄒㄧㄢˋ ㄗㄞˋㄑㄩˋ", ZhuyinKeys.displayPreedit("ㄨㄛˇ ㄇㄣ˙ ㄒㄧㄢˋ ㄗㄞˋfm4", "ji3ap7vu04y94fm4"))
        assertEquals("ㄅㄉˇˋㄓˊ˙ㄝㄡㄥㄤㄦ", ZhuyinKeys.displayPreedit("1234567,./;-", "1234567,./;-"))
        assertEquals("ㄋㄧˇ ㄏㄠˇ", ZhuyinKeys.displayPreedit("ㄋㄧˇ ㄏㄠˇ", "su3cl3"))
        assertEquals("", ZhuyinKeys.displayPreedit("", ""))
        // 已经选好的词里的小写字母、数字不换（T恤 3D），只换后面没转的尾巴。
        assertEquals("T恤ㄖ", ZhuyinKeys.displayPreedit("T恤b", "wu,4vu4b"))
        assertEquals("3Dㄖㄣ", ZhuyinKeys.displayPreedit("3Dbp", "zt dbp"))
    }

    /** 对齐排列（#271/#272）：四排都是 10 个注音键，同一列上下是大千同一竖排（ㄅㄆㄇㄈ…ㄢㄣㄤㄥ），ㄦ 挪去底排。 */
    @Test fun alignedRowsAreTenColumnsOfTheSameDachenColumns() {
        val rows = Regex("""(?s)\r?\n  zhuyin:.*?rows:\r?\n((?:[ \t]+- \[[^\]]*\]\r?\n){4})""").find(repoFile("src/main/assets/xime.yaml").readText())!!
            .groupValues[1].lines().filter { it.isNotBlank() }
            .map { line -> line.substringAfter("[").substringBefore("]").split(",").map { it.trim() } }
        assertEquals(11, rows[0].size)
        assertEquals(ZhuyinKeys.ALIGNED_BOTTOM_KEY, rows[0].last())
        val aligned = ZhuyinKeys.alignedRows(rows)
        assertEquals(listOf(10, 10, 10, 10), aligned.map { it.size })
        assertFalse(aligned.flatten().contains(ZhuyinKeys.ALIGNED_BOTTOM_KEY))
        assertEquals("ㄅㄆㄇㄈ", aligned.joinToString("") { it[0] })
        assertEquals("ㄢㄣㄤㄥ", aligned.joinToString("") { it[9] })
        // 每一列都是大千键盘同一竖排的四个键（键码 1qaz、2wsx … 0p;/）。
        val columns = (0 until 10).map { c -> aligned.joinToString("") { ZhuyinKeys.code(it[c])!!.toString() } }
        assertEquals(listOf("1qaz", "2wsx", "3edc", "4rfv", "5tgb", "6yhn", "7ujm", "8ik,", "9ol.", "0p;/"), columns)
        // ㄦ 在底排照样打 -。
        assertEquals('-', ZhuyinKeys.code(ZhuyinKeys.ALIGNED_BOTTOM_KEY))
    }
}
