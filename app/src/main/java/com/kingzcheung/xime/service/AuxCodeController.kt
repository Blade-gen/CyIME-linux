package com.kingzcheung.xime.service

import android.view.KeyEvent
import com.kingzcheung.xime.rime.AuxCodeSession
import com.kingzcheung.xime.rime.AuxCodeTables
import com.kingzcheung.xime.rime.RimeProcessResult
import com.kingzcheung.xime.settings.InputScheme
import com.kingzcheung.xime.settings.LayoutKind
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.settings.SpellingPatches

/**
 * 统一辅助码的按键（用户 12-01：进 1.16）。四种键盘都是“打完一个字的拼音，按「辅」，补这个字的码”：
 *
 * - 26 键选了形码表（双拼方案 › 辅助码）：「辅」后打两个形码字母自动收起，数字 1–5 是声调。
 * - 26 键没选形码表、九键、14 键：「辅」后键区换成 笔画 + 声调 小键盘（AuxCodePad），点「完成」或再按「辅」收起。
 * - 实体键盘：` 当「辅」，后面字母是形码（没选形码表时 h s p n z 是笔画），1–5 是声调；
 *   开了「数字键直接打声调」时，打字中直接按 1–5 给刚打完的字补声调。
 *
 * 只在按键队列里调用（[handle]、[onResult]），会话不跨线程改；界面只读 [label]。
 * 辅助码没开时 [handle] 第一行就返回，[onResult] 也是，打字一点不多做（延迟门禁）。
 */
internal class AuxCodeController(private val service: XimeInputMethodService) {
    private val session = AuxCodeSession()
    private var tables: AuxCodeTables? = null
    private var tablesShape: String? = null
    private val allowedCache = HashMap<String, String?>()

    /** 候选栏拼音后面显示的辅助码（“辅 ky·ˋ_”）；没有时为空。 */
    @Volatile var label: String = ""
        private set

    /** 「辅」开着、正在补码（九键 / 14 键 / 没选形码表的 26 键这时显示笔画声调小键盘）。 */
    @Volatile var open: Boolean = false
        private set

    /** 开着时是不是用小键盘（不是字母形码）。 */
    @Volatile var padOpen: Boolean = false
        private set

    companion object {
        /** 屏幕上「辅」键送的键。 */
        const val KEY = "aux_code"
        const val PAD_PREFIX = "aux_"
        const val DONE = "aux_done"
        const val CANCEL = "aux_cancel"
        const val BACK = "aux_back"
        /** 辅助码总开关（声调、笔画；形码另看双拼方案 › 辅助码选没选表），默认关。 */
        const val ENABLED_KEY = "aux_code_enabled"
        /** 实体键盘「数字键直接打声调」，默认关：开了以后打字中 1–5 是声调，不再选第几个候选。 */
        const val TONE_DIGITS_KEY = "aux_code_tone_digits"
        /** 双拼自动识别，默认关：选了形码表时，双拼 26 键不按「辅」直接在拼音后面打两个形码字母也认。 */
        const val AUTO_KEY = "aux_code_auto"

        fun enabled(prefs: android.content.SharedPreferences): Boolean =
            prefs.getBoolean(ENABLED_KEY, false) ||
                SpellingPatches.AuxCode.of(prefs.getString(SpellingPatches.AUX_CODE_KEY, null)) != null

        /** 这个键盘、这个方案能用辅助码：中文拼音 / 双拼的 26 键、九键、14 键。 */
        fun layoutSupports(scheme: InputScheme, kind: LayoutKind): Boolean =
            scheme in setOf(InputScheme.PINYIN, InputScheme.DOUBLE_PINYIN) &&
                kind in setOf(LayoutKind.ALPHABETIC, LayoutKind.T9, LayoutKind.MERGED)
    }

    private fun prefs() = SettingsPreferences.getPrefsPublic(service)

    private fun available(): Boolean {
        val state = service.uiState.value
        return !state.isAsciiMode && layoutSupports(state.inputProfile.scheme, state.inputProfile.layout.kind) &&
            enabled(prefs())
    }

    private fun shapeSchema(): String? = SpellingPatches.auxCode(service)?.schemaId

    @Synchronized private fun tables(): AuxCodeTables {
        val shape = shapeSchema()
        tables?.let { if (tablesShape == shape) return it }
        return AuxCodeTables.load(service, shape).also { tables = it; tablesShape = shape; allowedCache.clear() }
    }

    @Synchronized private fun allowed(codes: String): String? = allowedCache.getOrPut(codes) { tables().allowed(codes) }

    @Volatile private var warmed = false

    /** 开着辅助码时，第一次打字就在后台读字表，第一次按「辅」不用等（读一遍约几百毫秒）。 */
    private fun warm() {
        if (warmed) return
        warmed = true
        // 没开时不读表（以后打开了，第一次按「辅」时再读）；每次打字都不再来问。
        if (!available()) return
        Thread({ runCatching { tables() } }, "aux-code-tables").apply { isDaemon = true; start() }
    }

    /** 「辅」后用小键盘：九键、14 键，或 26 键没选形码表。实体键盘从不用。 */
    private fun usesPad(hardware: Boolean): Boolean {
        if (hardware) return false
        val kind = service.uiState.value.inputProfile.layout.kind
        return kind != LayoutKind.ALPHABETIC || shapeSchema() == null
    }

    private fun toneDigitsOn(): Boolean = prefs().getBoolean(TONE_DIGITS_KEY, false)

    /** 实体键盘的 1–5 要不要交给辅助码（主线程，按键还没排队时问）：补码开着，或开了「数字键直接打声调」且正在打字。 */
    fun takesHardwareDigit(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode !in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_5 || event.isShiftPressed || event.isCtrlPressed ||
            event.isAltPressed || event.isMetaPressed) return false
        if (open) return true
        return toneDigitsOn() && service.candidateState.value.isComposing && available()
    }

    /**
     * 按键队列里每个键先问这里；返回 true 表示辅助码用掉了这个键，[publish] 已经交出了新候选。
     * 没开辅助码、也没在补码时只比几个字符串就返回 false。
     */
    fun handle(key: String, hardwareEvent: KeyEvent?, publish: (RimeProcessResult?) -> Unit): Boolean {
        val hardware = hardwareEvent != null
        val digit = key.singleOrNull()?.takeIf { it in '1'..'5' }
        val candidate = key == KEY || key.startsWith(PAD_PREFIX) || (key == SpellingPatches.AUX_CODE_TRIGGER && hardware) ||
            (digit != null && hardware && toneDigitsOn()) || !session.isEmpty
        if (!candidate) return false
        if (!available()) {
            if (!session.isEmpty) reset()
            return key == KEY || key.startsWith(PAD_PREFIX)
        }
        if (!service.candidateState.value.isComposing && session.isEmpty) return key == KEY || key.startsWith(PAD_PREFIX)
        var consumed = false
        var closeAfter = false
        val result = service.rimeEngine.editAuxCode { input ->
            consumed = operate(key, digit, hardware, input)
            if (!consumed) {
                // 补码时按了别的键（空格、回车、标点、候选）：先收起，键照常处理。
                if (session.isOpen) { session.close(); closeAfter = true }
                return@editAuxCode null
            }
            session.spec(::allowed)
        }
        if (consumed || closeAfter) refreshState()
        if (consumed) publish(result)
        return consumed
    }

    private fun operate(key: String, digit: Char?, hardware: Boolean, input: String): Boolean {
        session.prune(input)
        when {
            key == KEY || key == SpellingPatches.AUX_CODE_TRIGGER -> {
                if (!session.toggle(input)) return input.isEmpty() && key == KEY
                padOpen = session.isOpen && usesPad(hardware)
                return true
            }
            key == DONE -> { session.close(); return true }
            key == CANCEL -> {
                while (session.isOpen && session.backspace(input)) { /* 退到收起 */ }
                return true
            }
            key == BACK -> { session.backspace(input); return true }
            key.startsWith(PAD_PREFIX) -> {
                val code = key.removePrefix(PAD_PREFIX).singleOrNull() ?: return true
                if (!session.isOpen) session.toggle(input)
                when (code) {
                    in "hspnz" -> session.add(code.uppercaseChar())
                    in '1'..'5' -> session.add(code)
                }
                return true
            }
            key == "delete" || key == "backspace" -> return session.backspace(input)
            session.isOpen -> {
                val c = key.singleOrNull() ?: return false
                val letter = c.lowercaseChar()
                when {
                    c in '1'..'5' -> {
                        session.add(c)
                        if (!padOpen && (!tables().hasShapes || session.shapeCount() >= 2)) session.close()
                        return true
                    }
                    c.isDigit() -> return true
                    letter in 'a'..'z' && !padOpen -> {
                        if (tables().hasShapes) {
                            session.add(letter)
                            if (session.shapeCount() >= 2) session.close()
                            return true
                        }
                        if (letter in "hspnz") { session.add(letter.uppercaseChar()); return true }
                        // 没选形码表时别的字母：收起，照常打拼音。
                        session.close()
                        return false
                    }
                    else -> return false
                }
            }
            digit != null && hardware && toneDigitsOn() && input.isNotEmpty() -> return session.addToneAtEnd(input, digit)
            else -> return false
        }
    }

    private fun refreshState() {
        open = session.isOpen
        if (!open) padOpen = false
        label = session.label()
        val shown = label
        val padShown = padOpen
        val openShown = open
        service.mainHandler.post {
            val current = service.candidateState.value
            if (current.auxCodeLabel != shown || current.auxCodePad != padShown || current.auxCodeOpen != openShown)
                service.candidateState.value = current.copy(auxCodeLabel = shown, auxCodePad = padShown, auxCodeOpen = openShown)
        }
    }

    /** 已经交给引擎的自动识别形码表（形码表 id）；null = 没交（关着）。 */
    @Volatile private var autoSent: String? = null

    /**
     * 双拼自动识别（开关默认关）：每段输入的第一个字母时看一次要不要把形码表交给引擎，之后每键不再问。
     * 读表放后台；表到之前照常打字，只是还没有形码读法。
     */
    private fun syncAuto() {
        val state = service.uiState.value
        val want = if (!state.isAsciiMode && state.inputProfile.scheme == InputScheme.DOUBLE_PINYIN &&
            state.inputProfile.layout.kind == LayoutKind.ALPHABETIC && prefs().getBoolean(AUTO_KEY, false))
            shapeSchema() else null
        if (want == autoSent) return
        autoSent = want
        if (want == null) { service.rimeEngine.setAuxAuto(ByteArray(0)); return }
        Thread({
            runCatching {
                val table = tables().takeIf { tablesShape == want }?.autoTable().orEmpty()
                if (autoSent == want) service.rimeEngine.setAuxAuto(table.toByteArray(Charsets.UTF_8))
            }
        }, "aux-code-auto").apply { isDaemon = true; start() }
    }

    /** 每次交出候选前（按键队列里）：输入变了就同步，删到条件前面或上屏了就去掉。没在用辅助码时什么都不做。 */
    fun onResult(result: RimeProcessResult) {
        if (result.inputText.length == 1) syncAuto()
        if (session.isEmpty) {
            if (!warmed && result.inputText.isNotEmpty()) warm()
            return
        }
        if (session.prune(result.inputText)) refreshState()
    }

    fun reset() {
        if (session.isEmpty && label.isEmpty() && !open) return
        session.reset()
        service.rimeEngine.clearAuxCode()
        refreshState()
    }
}
