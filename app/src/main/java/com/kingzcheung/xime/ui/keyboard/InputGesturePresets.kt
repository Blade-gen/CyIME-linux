package com.kingzcheung.xime.ui.keyboard

/**
 * 设置页把原来互锁的几对开关合成一个选择（用户 11-01「脱裤子放屁的设置项」）。
 * 只换设置页的写法：存的还是原来那几个值，键盘读法不变；旧值组合按 [of] 换算，效果和以前一样。
 * 原「手势预设」（滑动／长按／英文滑行）只是「角标输入方式」和「滑行输入」的组合，已去掉。
 */
enum class CornerInputChoice(val label: String) {
    /** 滑动出角标，长按没有反应。 */
    SWIPE("滑动输入"),
    /** 滑动出角标，长按弹出字母气泡（大小写、带声调的字母）。原「长按弹出字母气泡」开关。 */
    SWIPE_BUBBLE("滑动＋字母气泡"),
    /** 长按出上方角标，另一个方向滑动出下方角标。 */
    LONG_PRESS("长按输入");

    /** 选它时写回的值；选「长按输入」照旧顺带打开九键拂动（[InputGestureLocks.withSymbolInputMode]）。 */
    fun applyTo(settings: KeyboardInputPreferences): KeyboardInputPreferences = when (this) {
        SWIPE -> InputGestureLocks.withSymbolInputMode(settings, SymbolInputMode.SWIPE_UP).copy(letterLongPressMenu = false)
        SWIPE_BUBBLE -> InputGestureLocks.withSymbolInputMode(settings, SymbolInputMode.SWIPE_UP).copy(letterLongPressMenu = true)
        LONG_PRESS -> InputGestureLocks.withSymbolInputMode(settings, SymbolInputMode.LONG_PRESS).copy(letterLongPressMenu = false)
    }

    companion object {
        /** 角标“长按”时长按总是出角标，气泡出不来；加锁以前两个都开着的，照实际效果认作「长按输入」。 */
        fun of(settings: KeyboardInputPreferences): CornerInputChoice = when {
            // 开着 26 键滑行时字母键的滑动都给了滑行，角标只能长按出（键盘也按长按处理，见 KeyButton）。
            InputGestureLocks.glideCornerLock(settings) != null -> LONG_PRESS
            settings.symbolInputMode == SymbolInputMode.LONG_PRESS -> LONG_PRESS
            settings.letterLongPressMenu -> SWIPE_BUBBLE
            else -> SWIPE
        }
    }
}

/**
 * 字母键上滑动做什么（用户 12-04「上下角标滑动输入符号、滑行输入、键盘手写三选一，不能什么都加，加了就相互干涉」）。
 * 26 键字母键上的一次拖动只能给其中一个：角标上下滑、滑行、在键盘上手写。存的仍是原来的开关
 * （英文/中文滑行 glide_typing_v2、glide_typing_chinese，键盘上手写 keyboard_handwriting），这里只换算和写回：
 * - 角标符号：两个滑行和键盘上手写都关，字母键照「按键角标的符号和数字」那三张卡上下滑。
 * - 滑行输入：键盘上手写关；两个滑行都关着时一起打开（只开着一个的照旧），角标改长按（原有规则）。
 * - 键盘上手写：两个滑行关，角标改长按（同滑行，[InputGestureLocks]）。
 * 九键滑行管的是九键，不在这三项里。整个键盘滑动移光标同样占拖动：开着它时滑行、键盘上手写都被锁（原有规则）。
 */
enum class LetterDragChoice(val label: String) {
    SYMBOLS("角标符号"),
    GLIDE("滑行输入"),
    HANDWRITING("键盘上手写");

    fun applyTo(settings: KeyboardInputPreferences): KeyboardInputPreferences = when (this) {
        SYMBOLS -> settings.copy(glideTyping = false, chineseGlideTyping = false, keyboardHandwriting = false)
        GLIDE -> settings.copy(keyboardHandwriting = false).let {
            if (it.glideTyping || it.chineseGlideTyping) it else it.copy(glideTyping = true, chineseGlideTyping = true)
        }
        HANDWRITING -> settings.copy(glideTyping = false, chineseGlideTyping = false, keyboardHandwriting = true)
    }

    companion object {
        /** 加这个选择以前（或备份恢复）滑行和键盘上手写都开着时，键盘上起作用的是滑行（[keyboardHandwritingActive]）。 */
        fun of(settings: KeyboardInputPreferences): LetterDragChoice = when {
            settings.glideTyping || settings.chineseGlideTyping -> GLIDE
            settings.keyboardHandwriting -> HANDWRITING
            else -> SYMBOLS
        }

        /** 这一项现在选不了的原因（整个键盘滑动移光标占着拖动）；角标符号总能选。 */
        fun lockFor(settings: KeyboardInputPreferences, choice: LetterDragChoice): InputGestureLock? = when (choice) {
            SYMBOLS -> null
            GLIDE -> InputGestureLocks.lockFor(settings, InputGestureLock.Option.GLIDE_TYPING, true)
            HANDWRITING -> InputGestureLocks.lockFor(settings, InputGestureLock.Option.KEYBOARD_HANDWRITING, true)
        }
    }
}

/**
 * 键盘上手写真在起作用：开着，没有开 26 键滑行（滑行先占了拖动），也没有开整个键盘滑动移光标。
 * 只在中文 26 键（全拼、双拼）上手写，见 KeyboardLayout。
 */
val KeyboardInputPreferences.keyboardHandwritingActive: Boolean
    get() = keyboardHandwriting && !glideTyping && !chineseGlideTyping && cursorGesture != CursorGestureMode.KEYBOARD

/** 键帽上的字母：原「字母键显示大写」「中文键盘字母显示大写」两个互锁开关。 */
enum class KeyLabelCaseChoice(val label: String) {
    LOWER("小写"),
    UPPER("大写"),
    /** 中文时大写、英文时小写（按 Shift 才大写），像搜狗。 */
    CHINESE_UPPER("中文大写");

    fun applyTo(settings: KeyboardInputPreferences): KeyboardInputPreferences = settings.copy(
        uppercaseKeyLabels = this == UPPER, chineseUppercaseKeyLabels = this == CHINESE_UPPER)

    companion object {
        /** 两个都开着（加锁以前）时键盘按「一律大写」画，见 QwertyRowOptions。 */
        fun of(settings: KeyboardInputPreferences): KeyLabelCaseChoice = when {
            settings.uppercaseKeyLabels -> UPPER
            settings.chineseUppercaseKeyLabels -> CHINESE_UPPER
            else -> LOWER
        }
    }
}

/**
 * 空格长按和整个键盘滑动移光标：原「滑动移动光标」（长按空格／键盘滑动／关闭）和「长按空格」两处都能选
 * “长按空格移动光标”。现在长按空格是一个三选一，整个键盘滑动是一个开关；存的仍是 cursorGesture 和 spaceHold。
 * 长按空格=移动光标 ↔ cursorGesture=SPACE；开关开 ↔ KEYBOARD；其余 ↔ NONE。
 */
object CursorChoices {
    val spaceHoldChoices = listOf(SpaceHoldAction.CURSOR, SpaceHoldAction.REPEAT, SpaceHoldAction.VOICE_TOGGLE)

    fun spaceHold(settings: KeyboardInputPreferences): SpaceHoldAction = settings.effectiveSpaceHold

    /** 选「移动光标」：整个键盘滑动随之关掉（两个都要占手指拖动）；选另两项沿用 [KeyboardInputPreferences.withSpaceHold]。 */
    fun withSpaceHold(settings: KeyboardInputPreferences, action: SpaceHoldAction): KeyboardInputPreferences =
        if (action == SpaceHoldAction.CURSOR) settings.copy(cursorGesture = CursorGestureMode.SPACE)
        else settings.withSpaceHold(action)

    fun keyboardSwipe(settings: KeyboardInputPreferences): Boolean = settings.cursorGesture == CursorGestureMode.KEYBOARD

    /** 开关不能开的原因：长按空格正在移动光标，或被滑行输入锁住。 */
    fun keyboardSwipeLock(settings: KeyboardInputPreferences): String? = when {
        keyboardSwipe(settings) -> null
        settings.cursorGesture == CursorGestureMode.SPACE -> "长按空格已经用来移动光标，上面换成连续空格或语音才能开"
        else -> InputGestureLocks.lockFor(settings, InputGestureLock.Option.CURSOR_GESTURE, CursorGestureMode.KEYBOARD)?.message
    }

    fun withKeyboardSwipe(settings: KeyboardInputPreferences, on: Boolean): KeyboardInputPreferences =
        settings.copy(cursorGesture = if (on) CursorGestureMode.KEYBOARD else CursorGestureMode.NONE)
}

/** 一个被锁住的选项值：[option] 不能设成 [lockedValue]，原因是 [by] 这个设置。 */
data class InputGestureLock(val option: Option, val lockedValue: Any, val by: String) {
    enum class Option {
        SYMBOL_INPUT_MODE, LETTER_LONG_PRESS_MENU, GLIDE_TYPING, CURSOR_GESTURE, T9_FLICK_LETTERS,
        /** 双拼键位提示 ↔ 上方/下方角标提示（两个开关都用 [CORNER_HINTS]）。 */
        DOUBLE_PINYIN_KEY_HINTS, CORNER_HINTS,
        /** Shift 键分词 ↔ ing 放在 Shift 键上；Shift 键分词 ↔ 双拼辅助码（打字时 Shift 键变成「辅」）。 */
        SHIFT_SYLLABLE_SPLIT, SEMICOLON_ON_SHIFT, DOUBLE_PINYIN_AUX_CODE,
        /** 字母键显示大写 ↔ 中文键盘字母显示大写。 */
        UPPERCASE_KEY_LABELS, CHINESE_UPPERCASE_KEY_LABELS,
        /** 九键空格上滑输入 0 ↔ 按住空格说话时上滑取消：都用空格往上滑。 */
        VOICE_SWIPE_CANCEL, T9_SPACE_UP_ZERO,
        /** 键盘上手写 ↔ 整个键盘滑动移光标：都在字母上拖动。 */
        KEYBOARD_HANDWRITING,
    }

    /** 设置页在被锁的那一项下面显示这句。 */
    val message: String get() = "已被「$by」锁定"
}

/**
 * 明显冲突的设置互相加锁（用户 10-20 要求）：先设好的那一项把冲突的选项锁死，并说明是谁锁的。
 * - 英文、中文、九键滑行输入 ↔ 整个键盘滑动移光标：都是在字母上拖动。
 * - 角标“长按”时九键拂动必须开：长按被数字占了，不开拂动就没法指定字母。
 * - Shift 键分词 ↔ ing 放在 Shift 键上：打字时都把 Shift 键换成别的键。
 * - Shift 键分词 ↔ 双拼辅助码：辅助码打字时把 Shift 键换成「辅」（ing 只占声母后等韵母那一下，和「辅」不冲突）。
 * 11-01 起这几对不再靠锁，设置页合成了一个选择（[CornerInputChoice]、[KeyLabelCaseChoice]）或自动处理：
 * 角标“长按” ↔ 字母气泡；字母键大写 ↔ 中文键盘大写；双拼键位提示 ↔ 上下角标提示（两个都开时自动分层显示，
 * 见 KeyButton 的 dpWithCorners）。对应的 [InputGestureLock.Option] 留着不删，旧代码引用照常编译，只是不再产生锁。
 * 两项都已开着（加锁以前开的）时都不锁，关掉哪个都行；设置页只在被锁的一项关着时置灰它。
 */
object InputGestureLocks {
    /** 九键滑行锁角标时写的名字；设置页据此只说九键的事（26 键字母键不受它影响，照自己的滑行开关）。 */
    const val T9_GLIDE_LOCK = "九键滑行"
    /** 键盘上手写锁角标、键盘滑动光标时写的名字（12-04）。 */
    const val KEYBOARD_HANDWRITING_LOCK = "键盘上手写"
    /** 锁定提示里写的两项设置名：「」里的名字点一下跳过去（见 SettingsJumps），改名时同步改设置页和搜索索引。 */
    const val T9_SPACE_UP_ZERO_LOCK = "九键与 14 键 › 空格上滑输入 0"
    const val VOICE_SWIPE_CANCEL_LOCK = "长按空格 › 上滑取消"

    /** 「上滑取消」真在起作用：开着，并且长按空格是语音（只有按住说话时才有上滑取消）。 */
    fun voiceSwipeCancelActive(settings: KeyboardInputPreferences): Boolean =
        settings.voiceSwipeCancel && settings.effectiveSpaceHold == SpaceHoldAction.VOICE_TOGGLE

    fun of(settings: KeyboardInputPreferences): List<InputGestureLock> = buildList {
        if (settings.t9GlideTyping && settings.cursorGesture != CursorGestureMode.KEYBOARD) {
            add(InputGestureLock(InputGestureLock.Option.T9_FLICK_LETTERS, true, "九键滑行"))
        } else if (settings.symbolInputMode == SymbolInputMode.LONG_PRESS) {
            add(InputGestureLock(InputGestureLock.Option.T9_FLICK_LETTERS, false, "按键角标的符号和数字：长按输入"))
        }
        // 26 键滑行开着时字母键往任何方向滑都是滑行，角标的滑动输入用不了：锁在「长按输入」，写明是哪个滑行锁的（11-08）。
        // 九键滑行同样占了 2～9 键的滑动（上滑出数字也滑不出来）：一样锁成长按（用户 11-11「只有九键不会跳转」）。
        when {
            settings.glideTyping -> add(InputGestureLock(InputGestureLock.Option.SYMBOL_INPUT_MODE, SymbolInputMode.SWIPE_UP, "英文滑行"))
            settings.chineseGlideTyping -> add(InputGestureLock(InputGestureLock.Option.SYMBOL_INPUT_MODE, SymbolInputMode.SWIPE_UP, "中文滑行"))
            // 键盘上手写同样把字母键的拖动都拿走（12-04 三选一）：角标改长按，和滑行一样。
            settings.keyboardHandwritingActive ->
                add(InputGestureLock(InputGestureLock.Option.SYMBOL_INPUT_MODE, SymbolInputMode.SWIPE_UP, KEYBOARD_HANDWRITING_LOCK))
            settings.t9GlideTyping && settings.cursorGesture != CursorGestureMode.KEYBOARD ->
                add(InputGestureLock(InputGestureLock.Option.SYMBOL_INPUT_MODE, SymbolInputMode.SWIPE_UP, T9_GLIDE_LOCK))
        }
        if (settings.glideTyping) {
            add(InputGestureLock(InputGestureLock.Option.CURSOR_GESTURE, CursorGestureMode.KEYBOARD, "英文滑行"))
        } else if (settings.chineseGlideTyping) {
            add(InputGestureLock(InputGestureLock.Option.CURSOR_GESTURE, CursorGestureMode.KEYBOARD, "中文滑行"))
        } else if (settings.t9GlideTyping) {
            add(InputGestureLock(InputGestureLock.Option.CURSOR_GESTURE, CursorGestureMode.KEYBOARD, "九键滑行"))
        } else if (settings.keyboardHandwritingActive) {
            add(InputGestureLock(InputGestureLock.Option.CURSOR_GESTURE, CursorGestureMode.KEYBOARD, KEYBOARD_HANDWRITING_LOCK))
        }
        if (settings.cursorGesture == CursorGestureMode.KEYBOARD) {
            add(InputGestureLock(InputGestureLock.Option.GLIDE_TYPING, true, "键盘面板滑动光标"))
            add(InputGestureLock(InputGestureLock.Option.KEYBOARD_HANDWRITING, true, "键盘面板滑动光标"))
        }
        if (settings.doublePinyinSemicolonOnShift) {
            add(InputGestureLock(InputGestureLock.Option.SHIFT_SYLLABLE_SPLIT, true, "ing 放在 Shift 键上"))
        } else if (settings.shiftSyllableSplit) {
            add(InputGestureLock(InputGestureLock.Option.SEMICOLON_ON_SHIFT, true, "Shift 键分词"))
        }
        // 九键空格上滑输入 0 ↔ 按住说话上滑取消（他 11-22：上滑设成 0 了，上滑就不能再做别的）：先开的锁住另一个。
        // 两个都开着（加锁以前、备份恢复）时都不锁，关哪个都行。
        val voiceCancel = voiceSwipeCancelActive(settings)
        if (settings.t9SpaceSwipeUpZero && !voiceCancel) {
            add(InputGestureLock(InputGestureLock.Option.VOICE_SWIPE_CANCEL, true, T9_SPACE_UP_ZERO_LOCK))
        } else if (voiceCancel && !settings.t9SpaceSwipeUpZero) {
            add(InputGestureLock(InputGestureLock.Option.T9_SPACE_UP_ZERO, true, VOICE_SWIPE_CANCEL_LOCK))
        }
        // 辅助码开着时打字中的 Shift 是「辅」（全拼、双拼 26 键和 14 键），和「Shift 键分词」只能开一个。
        if (settings.auxCodeEnabled) {
            add(InputGestureLock(InputGestureLock.Option.SHIFT_SYLLABLE_SPLIT, true, "辅助码"))
        } else if (settings.shiftSyllableSplit) {
            add(InputGestureLock(InputGestureLock.Option.DOUBLE_PINYIN_AUX_CODE, true, "Shift 键分词"))
        }
    }

    /** 选“长按”角标时顺带打开九键拂动（否则九键没法选字母）；设置页改角标方式时用它代替直接 copy。 */
    fun withSymbolInputMode(settings: KeyboardInputPreferences, mode: SymbolInputMode): KeyboardInputPreferences =
        settings.copy(symbolInputMode = mode,
            t9FlickLetters = settings.t9FlickLetters || mode == SymbolInputMode.LONG_PRESS)

    /** 角标的滑动输入被 26 键滑行锁住时返回那把锁（设置页置灰「滑动输入」两张卡并说明原因）。 */
    fun glideCornerLock(settings: KeyboardInputPreferences): InputGestureLock? =
        lockFor(settings, InputGestureLock.Option.SYMBOL_INPUT_MODE, SymbolInputMode.SWIPE_UP)

    /** 这个值能不能选；不能选时返回锁的原因，设置页据此置灰并显示 [InputGestureLock.message]。 */
    fun lockFor(settings: KeyboardInputPreferences, option: InputGestureLock.Option, value: Any): InputGestureLock? =
        of(settings).firstOrNull { it.option == option && it.lockedValue == value }
}
