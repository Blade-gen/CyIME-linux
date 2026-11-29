package com.kingzcheung.xime.service

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.kingzcheung.xime.clipboard.ClipboardNavigation
import com.kingzcheung.xime.ui.keyboard.GamepadDirection
import com.kingzcheung.xime.ui.keyboard.GamepadFocus
import kotlin.math.abs

/*
 * 手柄打字（1.16，用户 11-29）：键盘显示着时接手柄的键和摇杆，键盘收起时全部照旧交给应用和游戏。
 * 键位按 Xbox 手柄（安卓的标准手柄键名就是 Xbox 的）：
 *   十字键 / 左摇杆 挪焦点，A 按下焦点所在的键（按住 = 长按），X 删除，Y 空格，B 返回，
 *   LB / RB 打字中翻候选、没在打字时移光标，LT Shift，RT 换语言，Start 回车，Select 符号页。
 * 实体键盘的方向键不受影响：只认手柄、摇杆，和不是打字键盘的方向键设备（电视遥控器、车机方向控制器）。
 */

/** 手柄上的一个键是什么意思；null 是不接（Home 键、摇杆按下等），照旧交给系统。 */
internal enum class GamepadAction { UP, DOWN, LEFT, RIGHT, PRESS, DELETE, SPACE, BACK, PAGE_PREV, PAGE_NEXT, SHIFT, LANGUAGE, ENTER, SYMBOLS }

internal fun gamepadAction(keyCode: Int): GamepadAction? = when (keyCode) {
    KeyEvent.KEYCODE_DPAD_UP -> GamepadAction.UP
    KeyEvent.KEYCODE_DPAD_DOWN -> GamepadAction.DOWN
    KeyEvent.KEYCODE_DPAD_LEFT -> GamepadAction.LEFT
    KeyEvent.KEYCODE_DPAD_RIGHT -> GamepadAction.RIGHT
    KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> GamepadAction.PRESS
    KeyEvent.KEYCODE_BUTTON_X -> GamepadAction.DELETE
    KeyEvent.KEYCODE_BUTTON_Y -> GamepadAction.SPACE
    KeyEvent.KEYCODE_BUTTON_B -> GamepadAction.BACK
    KeyEvent.KEYCODE_BUTTON_L1 -> GamepadAction.PAGE_PREV
    KeyEvent.KEYCODE_BUTTON_R1 -> GamepadAction.PAGE_NEXT
    KeyEvent.KEYCODE_BUTTON_L2 -> GamepadAction.SHIFT
    KeyEvent.KEYCODE_BUTTON_R2 -> GamepadAction.LANGUAGE
    KeyEvent.KEYCODE_BUTTON_START -> GamepadAction.ENTER
    KeyEvent.KEYCODE_BUTTON_SELECT -> GamepadAction.SYMBOLS
    else -> null
}

internal fun GamepadAction.direction(): GamepadDirection? = when (this) {
    GamepadAction.UP -> GamepadDirection.UP
    GamepadAction.DOWN -> GamepadDirection.DOWN
    GamepadAction.LEFT -> GamepadDirection.LEFT
    GamepadAction.RIGHT -> GamepadDirection.RIGHT
    else -> null
}

private fun Int.hasSource(source: Int) = this and source == source

/**
 * 这个键来自手柄类设备吗。手柄、摇杆一律算；只有方向键的设备（电视遥控器、车机）算，
 * 但真打过字的实体键盘（[typingKeyboard]）不算——它的方向键照旧移光标、选候选。
 */
internal fun isGamepadSource(sources: Int, typingKeyboard: Boolean): Boolean =
    sources.hasSource(InputDevice.SOURCE_GAMEPAD) || sources.hasSource(InputDevice.SOURCE_JOYSTICK) ||
        (sources.hasSource(InputDevice.SOURCE_DPAD) && !typingKeyboard)

/** 摇杆推过一半才算按下，回到三成以内才算松开，免得在边上抖。 */
internal fun stickDirection(x: Float, y: Float, previous: GamepadDirection?): GamepadDirection? {
    val threshold = if (previous == null) 0.5f else 0.3f
    if (abs(x) < threshold && abs(y) < threshold) return null
    return if (abs(x) >= abs(y)) { if (x < 0) GamepadDirection.LEFT else GamepadDirection.RIGHT }
    else { if (y < 0) GamepadDirection.UP else GamepadDirection.DOWN }
}

internal interface GamepadHost {
    /** 设置「手柄操作」开着。 */
    val gamepadEnabled: Boolean
    /** 屏幕键盘显示着（不是实体键盘的小工具条）。 */
    val screenKeyboardShown: Boolean
    /** 这个设备是真打过字的实体键盘。 */
    fun typingKeyboard(device: InputDevice?): Boolean
    /** 模拟触摸送到哪个视图（键盘最外层容器）。 */
    fun touchView(): View?
    fun clipboardOpen(): Boolean
    fun clipboard(action: ClipboardNavigation)
    /** 和屏幕上按那个键一样（delete、space、enter）。 */
    fun key(key: String)
    fun composing(): Boolean
    fun moveCursor(right: Boolean)
    fun shift(lock: Boolean)
    fun switchLanguage()
    fun toggleSymbols()
    /** 和系统返回键一样：先关最上层的东西，都没开时收起键盘。 */
    fun back()
}

internal class GamepadInput(private val host: GamepadHost) {
    private val handler = Handler(Looper.getMainLooper())

    /** 正在送模拟触摸：键盘容器看到的按下不是手指，不退出手柄模式。 */
    var injecting = false
        private set

    // A 按着时的模拟手指。
    private var touchDownTime = -1L
    private var touchX = 0f
    private var touchY = 0f
    private var touchView: View? = null
    /** 这次 A 按的是候选栏里的候选：上屏后不打字了就回到键盘上。 */
    private var pressedCandidate = false

    // 方向：按住连走（先停 0.4 秒，之后每 0.08 秒一格）。键、帽子轴、摇杆各记各的。
    private var keyDirection: GamepadDirection? = null
    private var hatDirection: GamepadDirection? = null
    private var stickHeld: GamepadDirection? = null
    private var repeating: GamepadDirection? = null
    private val repeat = object : Runnable {
        override fun run() {
            val direction = repeating ?: return
            step(direction)
            handler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    // 扳机：有的手柄报按键，有的报轴，有的两样都报。两样都报时只算一次。
    private var leftTriggerDown = false
    private var rightTriggerDown = false
    /** 这个手柄的扳机报轴：按下、松开以轴为准，按键只在没报轴时管松开。 */
    private var leftTriggerAxis = false
    private var rightTriggerAxis = false
    private var lastShiftAt = 0L
    private var lastLanguageAt = 0L
    private var lastShiftTapAt = 0L
    /** 按下时接了的键：松开也吞掉，不让一半漏给应用。 */
    private val consumedKeys = mutableSetOf<Int>()

    private fun handles(event: KeyEvent?): Boolean {
        if (event == null || !host.gamepadEnabled || !host.screenKeyboardShown) return false
        return isGamepadSource(event.source, host.typingKeyboard(event.device))
    }

    fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val action = gamepadAction(keyCode) ?: return false
        if (!handles(event) || event == null) return false
        consumedKeys += keyCode
        if (host.clipboardOpen()) { clipboard(action, event.repeatCount); return true }
        val direction = action.direction()
        if (direction != null) {
            if (event.repeatCount == 0) { keyDirection = direction; directionDown(direction) }
            return true
        }
        // 第一次按手柄的键就出焦点框（删除、空格这些照样生效）。
        if (action != GamepadAction.PRESS && !GamepadFocus.active) GamepadFocus.activate()
        when (action) {
            GamepadAction.PRESS -> if (event.repeatCount == 0) pressDown()
            // 按住 X 连删：系统给的重复按下每次删一个。
            GamepadAction.DELETE -> host.key("delete")
            GamepadAction.SPACE -> if (event.repeatCount == 0) host.key("space")
            GamepadAction.BACK -> if (event.repeatCount == 0) back()
            GamepadAction.PAGE_PREV, GamepadAction.PAGE_NEXT -> page(action == GamepadAction.PAGE_NEXT)
            GamepadAction.SHIFT -> if (event.repeatCount == 0 && !leftTriggerDown) { leftTriggerDown = true; shift() }
            GamepadAction.LANGUAGE -> if (event.repeatCount == 0 && !rightTriggerDown) { rightTriggerDown = true; language() }
            GamepadAction.ENTER -> if (event.repeatCount == 0) host.key("enter")
            GamepadAction.SYMBOLS -> if (event.repeatCount == 0) host.toggleSymbols()
            else -> Unit
        }
        return true
    }

    fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (!consumedKeys.remove(keyCode)) return false
        when (gamepadAction(keyCode)) {
            GamepadAction.PRESS -> pressUp()
            GamepadAction.UP, GamepadAction.DOWN, GamepadAction.LEFT, GamepadAction.RIGHT -> {
                keyDirection = null
                directionChanged()
            }
            GamepadAction.SHIFT -> if (!leftTriggerAxis) leftTriggerDown = false
            GamepadAction.LANGUAGE -> if (!rightTriggerAxis) rightTriggerDown = false
            else -> Unit
        }
        return true
    }

    /** 十字键（帽子轴）、左摇杆、扳机轴。键盘收起时不接，交给游戏。 */
    fun onGenericMotionEvent(event: MotionEvent?): Boolean {
        if (event == null || event.actionMasked != MotionEvent.ACTION_MOVE) return false
        if (!host.gamepadEnabled || !host.screenKeyboardShown) return false
        if (!event.source.hasSource(InputDevice.SOURCE_JOYSTICK) && !event.source.hasSource(InputDevice.SOURCE_GAMEPAD)) return false
        val clipboard = host.clipboardOpen()
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val hat = when {
            hatX < -0.5f -> GamepadDirection.LEFT
            hatX > 0.5f -> GamepadDirection.RIGHT
            hatY < -0.5f -> GamepadDirection.UP
            hatY > 0.5f -> GamepadDirection.DOWN
            else -> null
        }
        val stick = stickDirection(event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y), stickHeld)
        if (hat != hatDirection) {
            hatDirection = hat
            if (hat != null) { if (clipboard) host.clipboard(hat.toClipboard()) else directionDown(hat) } else directionChanged()
        }
        if (stick != stickHeld) {
            stickHeld = stick
            if (stick != null) { if (clipboard) host.clipboard(stick.toClipboard()) else directionDown(stick) } else directionChanged()
        }
        val left = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val right = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        if (left > 0f) leftTriggerAxis = true
        if (right > 0f) rightTriggerAxis = true
        if (!leftTriggerDown && left > 0.5f) { leftTriggerDown = true; if (!clipboard) shift() }
        else if (leftTriggerDown && leftTriggerAxis && left < 0.2f) leftTriggerDown = false
        if (!rightTriggerDown && right > 0.5f) { rightTriggerDown = true; if (!clipboard) language() }
        else if (rightTriggerDown && rightTriggerAxis && right < 0.2f) rightTriggerDown = false
        return true
    }

    /** 手指碰了键盘：回到触屏，焦点框消失。 */
    fun onFingerDown() {
        if (injecting) return
        GamepadFocus.deactivate()
    }

    /** 键盘收起、换了输入框：松开模拟手指，停掉连走。 */
    fun reset() {
        if (touchDownTime >= 0) dispatchTouch(MotionEvent.ACTION_CANCEL)
        touchDownTime = -1L
        touchView = null
        keyDirection = null; hatDirection = null; stickHeld = null
        stopRepeat()
        consumedKeys.clear()
        leftTriggerDown = false; rightTriggerDown = false
        GamepadFocus.deactivate()
    }

    private fun directionDown(direction: GamepadDirection) {
        // A 按着（长按菜单、九键上滑）：方向键挪手指，不挪焦点。
        if (touchDownTime >= 0) { slideTouch(direction); return }
        step(direction)
        stopRepeat()
        repeating = direction
        handler.postDelayed(repeat, REPEAT_DELAY_MS)
    }

    /** 松开了一个方向：还有别的方向按着就接着走那个，都松开就停。 */
    private fun directionChanged() {
        val still = keyDirection ?: hatDirection ?: stickHeld
        if (still == null) stopRepeat()
        else if (still != repeating) { stopRepeat(); repeating = still; handler.postDelayed(repeat, REPEAT_DELAY_MS) }
    }

    private fun stopRepeat() {
        repeating = null
        handler.removeCallbacks(repeat)
    }

    private fun step(direction: GamepadDirection) {
        if (GamepadFocus.move(direction)) return
        // 候选栏里再往上走：打开展开页（等于点栏右边的展开箭头）。
        if (direction == GamepadDirection.UP && !GamepadFocus.panelOpen &&
            GamepadFocus.focusedKind() == com.kingzcheung.xime.ui.keyboard.GamepadTargetKind.CANDIDATE) {
            GamepadFocus.roleBox(com.kingzcheung.xime.ui.keyboard.GamepadRole.EXPAND)?.let { box ->
                stopRepeat()
                tap(box.cx, box.cy)
            }
        }
    }

    /** 在窗口坐标这一点点一下（按下马上松开）。 */
    private fun tap(windowX: Float, windowY: Float) {
        if (touchDownTime >= 0) return
        val view = host.touchView() ?: return
        val origin = IntArray(2)
        view.getLocationInWindow(origin)
        touchView = view
        touchX = windowX - origin[0]
        touchY = windowY - origin[1]
        touchDownTime = SystemClock.uptimeMillis()
        dispatchTouch(MotionEvent.ACTION_DOWN)
        dispatchTouch(MotionEvent.ACTION_UP)
        touchDownTime = -1L
        touchView = null
    }

    private fun clipboard(action: GamepadAction, repeatCount: Int) {
        GamepadFocus.deactivate()
        val navigation = action.direction()?.toClipboard() ?: when (action) {
            GamepadAction.PRESS -> ClipboardNavigation.CONFIRM
            GamepadAction.BACK -> ClipboardNavigation.CANCEL
            GamepadAction.DELETE -> ClipboardNavigation.DELETE
            GamepadAction.SPACE -> ClipboardNavigation.MENU
            else -> null
        } ?: return
        if (repeatCount == 0 || action.direction() != null) host.clipboard(navigation)
    }

    private fun GamepadDirection.toClipboard() = when (this) {
        GamepadDirection.LEFT -> ClipboardNavigation.LEFT
        GamepadDirection.RIGHT -> ClipboardNavigation.RIGHT
        GamepadDirection.UP -> ClipboardNavigation.UP
        GamepadDirection.DOWN -> ClipboardNavigation.DOWN
    }

    private fun pressDown() {
        if (!GamepadFocus.active) { GamepadFocus.activate(); return }
        val box = GamepadFocus.focusedBox() ?: return
        val view = host.touchView() ?: return
        val origin = IntArray(2)
        view.getLocationInWindow(origin)
        touchView = view
        touchX = box.cx - origin[0]
        touchY = box.cy - origin[1]
        touchDownTime = SystemClock.uptimeMillis()
        pressedCandidate = GamepadFocus.focusedKind() == com.kingzcheung.xime.ui.keyboard.GamepadTargetKind.CANDIDATE &&
            !GamepadFocus.panelOpen
        dispatchTouch(MotionEvent.ACTION_DOWN)
    }

    private fun pressUp() {
        if (touchDownTime < 0) return
        dispatchTouch(MotionEvent.ACTION_UP)
        touchDownTime = -1L
        touchView = null
        if (pressedCandidate) {
            pressedCandidate = false
            // 选完一段还在打字（长句分段选）就留在候选栏；打完了回到键盘上原来那个键。
            handler.postDelayed({ if (!host.composing()) GamepadFocus.returnToKeys() }, CANDIDATE_SETTLE_MS)
        }
    }

    /** A 按着时方向键挪一个键宽：长按菜单里左右选，九键键上往上滑出数字。 */
    private fun slideTouch(direction: GamepadDirection) {
        val box = GamepadFocus.focusedBox() ?: return
        touchX += direction.dx * box.width
        touchY += direction.dy * box.height
        dispatchTouch(MotionEvent.ACTION_MOVE)
    }

    private fun dispatchTouch(action: Int) {
        val view = touchView ?: return
        val properties = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val coords = MotionEvent.PointerCoords().apply { x = touchX; y = touchY; pressure = 1f; size = 1f }
        val event = MotionEvent.obtain(touchDownTime, SystemClock.uptimeMillis(), action, 1, arrayOf(properties),
            arrayOf(coords), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
        injecting = true
        try { view.dispatchTouchEvent(event) } finally { injecting = false; event.recycle() }
    }

    private fun back() {
        // A 还按着（长按菜单开着）：B 取消这次按键，什么都不打。
        if (touchDownTime >= 0) {
            dispatchTouch(MotionEvent.ACTION_CANCEL)
            touchDownTime = -1L
            touchView = null
            return
        }
        // 焦点在候选栏里：先回到键盘上，不收键盘。
        if (GamepadFocus.focusedKind() == com.kingzcheung.xime.ui.keyboard.GamepadTargetKind.CANDIDATE &&
            !GamepadFocus.panelOpen && GamepadFocus.active) {
            GamepadFocus.returnToKeys()
            return
        }
        host.back()
    }

    private fun page(next: Boolean) {
        if (host.composing() || GamepadFocus.panelOpen) { GamepadFocus.page(next); return }
        host.moveCursor(next)
    }

    private fun shift() {
        val now = SystemClock.uptimeMillis()
        if (now - lastShiftAt < TRIGGER_DEDUP_MS) return
        lastShiftAt = now
        // 按两下锁定大写，和点两下 Shift 一样。
        val lock = now - lastShiftTapAt < SHIFT_DOUBLE_TAP_MS
        lastShiftTapAt = if (lock) 0L else now
        host.shift(lock)
    }

    private fun language() {
        val now = SystemClock.uptimeMillis()
        if (now - lastLanguageAt < TRIGGER_DEDUP_MS) return
        lastLanguageAt = now
        host.switchLanguage()
    }

    private companion object {
        const val REPEAT_DELAY_MS = 400L
        const val REPEAT_INTERVAL_MS = 80L
        const val TRIGGER_DEDUP_MS = 150L
        const val SHIFT_DOUBLE_TAP_MS = 400L
        const val CANDIDATE_SETTLE_MS = 120L
    }
}
