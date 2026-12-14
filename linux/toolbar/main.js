// SPDX-License-Identifier: GPL-3.0-only
//
// CyIME-linux 悬浮工具栏（GJS + GTK3）。
//
// 对应 Windows「悬浮工具栏」页：桌面常驻的小浮动条，可拖动、靠边停靠、锁定、
// 空闲淡出，切到别的输入法时隐藏。
//
// 它是独立进程：卡住或崩溃不会把 IBus 引擎拖下水。位置等运行时状态放在
// toolbar-state.json，其余设置与设置面板共用 config.json。
//
// 按钮顺序照 Windows：中/英、全/半角、中/英文标点、剪贴板、设置。

import Gdk from 'gi://Gdk?version=3.0';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Gtk from 'gi://Gtk?version=3.0';

const APP_ID = 'org.cyimelinux.Toolbar';
const CONFIG_DIR = GLib.build_filenamev([GLib.get_user_config_dir(), 'cyime-linux']);
const CONFIG_PATH = GLib.build_filenamev([CONFIG_DIR, 'config.json']);
// 位置/停靠是运行时状态，单独放一个文件：面板每次保存会整份重写 config.json，
// 混在一起会被面板用旧的 x/y 覆盖掉。
const STATE_PATH = GLib.build_filenamev([CONFIG_DIR, 'toolbar-state.json']);
const HISTORY_PATH = GLib.build_filenamev([
    GLib.get_user_data_dir(), 'cyime-linux', 'clipboard-history.json',
]);
// 引擎每次更新光标位置时写这里，工具栏读它来「避开输入区域」并判断是否在打字。
const CURSOR_PATH = GLib.build_filenamev([
    GLib.get_user_cache_dir(), 'cyime-linux', 'cursor.json',
]);
const SCRIPT_PATH = GLib.filename_from_uri(import.meta.url)[0];
const BASE_DIR = GLib.path_get_dirname(SCRIPT_PATH);
const STYLE_PATH = GLib.build_filenamev([BASE_DIR, 'style.css']);

GLib.set_prgname('cyime-linux-toolbar');
GLib.set_application_name('CyIME 工具栏');

const TOOLBAR_DEFAULTS = {
    enabled: false,
    dock: true,
    locked: false,
    bottom_bar: false,
    avoid_input: true,
    opacity: 0.85,
    idle_fade_seconds: 10,
    clipboard_mode: 'cyime',
};

const ENGINE_DEFAULTS = {
    ascii_mode: false,
    full_shape: false,
    chinese_punctuation: true,
};

function decode(bytes) {
    if (!bytes)
        return '';
    try {
        return new TextDecoder().decode(bytes);
    } catch (error) {
        return '';
    }
}

const DEBUG = !!GLib.getenv('CYIME_TOOLBAR_DEBUG');

function debug(...args) {
    if (DEBUG)
        log('[toolbar] ' + args.join(' '));
}

// GJS 不支持 new Gdk.RGBA(r, g, b, a)，只能先建空对象再 parse。
function transparentRgba() {
    const rgba = new Gdk.RGBA();
    rgba.parse('rgba(0,0,0,0)');
    return rgba;
}

function readJson(path) {
    try {
        const [ok, bytes] = GLib.file_get_contents(path);
        if (!ok || !bytes)
            return null;
        return JSON.parse(decode(bytes));
    } catch (error) {
        return null;
    }
}

function writeJson(path, value) {
    try {
        GLib.mkdir_with_parents(GLib.path_get_dirname(path), 0o700);
        const text = JSON.stringify(value, null, 2) + '\n';
        const file = Gio.File.new_for_path(path);
        file.replace_contents(
            new TextEncoder().encode(text), null, false,
            Gio.FileCreateFlags.REPLACE_DESTINATION, null);
        file.set_attribute_uint32(
            'unix::mode', 0o600, Gio.FileQueryInfoFlags.NONE, null);
        return true;
    } catch (error) {
        logError(error);
        return false;
    }
}

function loadConfig() {
    const raw = readJson(CONFIG_PATH) || {};
    raw.toolbar = Object.assign({}, TOOLBAR_DEFAULTS, raw.toolbar || {});
    raw.engine = Object.assign({}, ENGINE_DEFAULTS, raw.engine || {});
    return raw;
}

function loadState() {
    const raw = readJson(STATE_PATH) || {};
    return {
        x: Number.isFinite(raw.x) ? raw.x : null,
        y: Number.isFinite(raw.y) ? raw.y : null,
        docked: raw.docked || null,
    };
}

// 只改 engine 下的字段，其余保持原样。工具栏和面板各写各的，读改写覆盖的风险
// 由「只在用户点按钮时写」降到最低。
function updateEngineConfig(mutate) {
    const raw = readJson(CONFIG_PATH) || {};
    if (!raw.engine || typeof raw.engine !== 'object')
        raw.engine = {};
    mutate(raw.engine);
    return writeJson(CONFIG_PATH, raw);
}

// 改 toolbar 段（目前只有剪贴板按钮的右键切换用）。
function updateToolbarConfig(mutate) {
    const raw = readJson(CONFIG_PATH) || {};
    if (!raw.toolbar || typeof raw.toolbar !== 'object')
        raw.toolbar = Object.assign({}, TOOLBAR_DEFAULTS);
    mutate(raw.toolbar);
    return writeJson(CONFIG_PATH, raw);
}

let config = loadConfig();
let state = loadState();
let win = null;
let root = null;
let handle = null;
let buttons = {};
let drag = null;
let idleFaded = false;
let lastActivity = GLib.get_monotonic_time();
let lastCursorMtime = 0;
let activeIsCyime = true;
let clipboardPopup = null;
let avoidApplied = false;
// GJS 的 GC 会回收没有 JS 引用的 Gio.FileMonitor，信号随之断掉（表现为「改配置
// 工具栏有时有反应有时没有」）。必须留一个长期引用。
let configMonitor = null;
let lastConfigMtime = 0;

function rectsOverlap(a, b) {
    return a.x < b.x + b.width && a.x + a.width > b.x &&
        a.y < b.y + b.height && a.y + a.height > b.y;
}

// 「避开输入区域」：引擎把光标位置和已输入文字宽度写到 cursor.json，这里
// 如果工具栏挡住了「光标 + 左侧文字」就临时挪开，挪到同一行右侧，放不下再
// 下移。临时挪动只改窗口位置、不改 state，所以不会动到保存的位置。
function avoidInput() {
    if (!win || !win.get_visible() || drag)
        return;
    const wa = monitorFor(win);
    const [ww, wh] = win.get_size();
    let baseX = state.x;
    let baseY = state.y;
    if (baseX === null || baseY === null) {
        baseX = wa.x + wa.width - ww - 16;
        baseY = wa.y + wa.height - wh - 16;
    }

    if (config.toolbar.avoid_input === false) {
        if (avoidApplied) {
            win.move(Math.round(baseX), Math.round(baseY));
            avoidApplied = false;
        }
        return;
    }

    const cursor = readJson(CURSOR_PATH);
    let overlap = false;
    if (cursor) {
        const ts = Number(cursor.ts) || 0;
        // 光标信息超过 5 秒就算过期（用户停手了 / 输入框失焦了）。
        const stale = ts > 0 && (Date.now() - ts) > 5000;
        if (!stale) {
            const cx = Number(cursor.x) || 0;
            const cy = Number(cursor.y) || 0;
            const cw = Number(cursor.w) || 0;
            const ch = Number(cursor.h) || 0;
            const left = Number(cursor.left) || 0;
            const pad = 4;
            const avoid = {
                x: cx - left - pad, y: cy - pad,
                width: left + cw + pad * 2, height: ch + pad * 2,
            };
            const base = { x: baseX, y: baseY, width: ww, height: wh };
            overlap = rectsOverlap(avoid, base);
            if (overlap) {
                // 优先同一行挪到输入区右侧，放不下才下移。
                let nx = cx + cw + 16;
                let ny = baseY;
                if (nx + ww > wa.x + wa.width) {
                    nx = Math.max(wa.x, Math.min(baseX, wa.x + wa.width - ww));
                    ny = cy + ch + 16;
                    if (ny + wh > wa.y + wa.height)
                        ny = Math.max(wa.y, cy - wh - 16);
                }
                win.move(Math.round(nx), Math.round(ny));
                avoidApplied = true;
            }
        }
    }
    if (!overlap && avoidApplied) {
        win.move(Math.round(baseX), Math.round(baseY));
        avoidApplied = false;
    }
}

function monitorFor(hmon) {
    const display = Gdk.Display.get_default();
    let monitor = null;
    try {
        if (win && win.get_window())
            monitor = display.get_monitor_at_window(win.get_window());
    } catch (error) {
        monitor = null;
    }
    if (!monitor) {
        try {
            monitor = display.get_monitor(0);
        } catch (error) {
            monitor = null;
        }
    }
    if (!monitor)
        return { x: 0, y: 0, width: 1440, height: 852 };
    return monitor.get_workarea();
}

function toolbarOpacity() {
    const opacity = Number(config.toolbar.opacity);
    if (!Number.isFinite(opacity))
        return 0.85;
    return Math.max(0.2, Math.min(1, opacity));
}

function applyOpacity() {
    if (!win)
        return;
    // 空闲淡出：淡到 20%，与 Windows 的描述一致。
    win.set_opacity(idleFaded ? 0.2 : toolbarOpacity());
}

function noteActivity() {
    lastActivity = GLib.get_monotonic_time();
    if (idleFaded) {
        idleFaded = false;
        applyOpacity();
    }
}

function labelFor(key) {
    if (key === 'ascii')
        return config.engine.ascii_mode ? '英' : '中';
    if (key === 'shape')
        return config.engine.full_shape ? '全' : '半';
    if (key === 'punct')
        return config.engine.chinese_punctuation ? '。' : '.';
    return '';
}

function refreshLabels() {
    const states = {
        ascii: !!config.engine.ascii_mode,
        shape: !!config.engine.full_shape,
        punct: !config.engine.chinese_punctuation,
    };
    debug('refreshLabels ascii=' + states.ascii + ' shape=' + states.shape +
          ' punct=' + states.punct);
    for (const [key, button] of Object.entries(buttons)) {
        if (!button)
            continue;
        const text = labelFor(key);
        if (text)
            button.set_label(text);
        // 只有切到「非默认」状态才高亮：英文、全角、英文标点。
        if (key in states) {
            if (states[key])
                button.get_style_context().add_class('state-on');
            else
                button.get_style_context().remove_class('state-on');
        }
    }
}

function buildToolbar() {
    win = new Gtk.Window();
    win.set_decorated(false);
    win.set_app_paintable(true);
    win.set_type_hint(Gdk.WindowTypeHint.UTILITY);
    win.set_skip_taskbar_hint(true);
    win.set_skip_pager_hint(true);
    win.set_keep_above(true);
    win.set_accept_focus(false);
    win.set_focus_on_map(false);
    win.set_resizable(false);
    win.set_can_focus(false);

    // RGBA visual 让圆角/半透明在合成器下生效；没有合成器时退回不透明，仍可用。
    const screen = win.get_screen();
    const visual = screen.get_rgba_visual();
    if (visual)
        win.set_visual(visual);
    win.override_background_color(Gtk.StateFlags.NORMAL, transparentRgba());

    root = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 2 });
    root.get_style_context().add_class('toolbar-root');

    handle = new Gtk.Label({ label: '⠿' });
    handle.get_style_context().add_class('toolbar-handle');
    root.pack_start(handle, false, false, 0);

    const makeButton = (key, text, onClick) => {
        const button = new Gtk.Button({ label: text });
        button.set_relief(Gtk.ReliefStyle.NONE);
        button.set_can_focus(false);
        button.get_style_context().add_class('toolbar-button');
        button.connect('clicked', () => {
            noteActivity();
            onClick();
        });
        root.pack_start(button, false, false, 0);
        buttons[key] = button;
        return button;
    };

    makeButton('ascii', '中', () => {
        updateEngineConfig(engine => {
            engine.ascii_mode = !engine.ascii_mode;
        });
    });
    makeButton('shape', '半', () => {
        updateEngineConfig(engine => {
            engine.full_shape = !engine.full_shape;
        });
    });
    makeButton('punct', '。', () => {
        updateEngineConfig(engine => {
            engine.chinese_punctuation = !engine.chinese_punctuation;
        });
    });
    makeButton('clipboard', '剪', () => openClipboard());
    // 右键剪贴板按钮切换「CyIME 浮窗 / 系统剪贴板」，与 Windows 一致。
    buttons.clipboard.add_events(Gdk.EventMask.BUTTON_PRESS_MASK);
    buttons.clipboard.connect('button-press-event', (widget, event) => {
        if (pointerButton(event) !== 3)
            return false;
        noteActivity();
        updateToolbarConfig(toolbar => {
            toolbar.clipboard_mode =
                toolbar.clipboard_mode === 'system' ? 'cyime' : 'system';
        });
        return true;
    });
    makeButton('settings', '⚙', () => {
        try {
            GLib.spawn_command_line_async('cyime-linux-settings');
        } catch (error) {
            logError(error);
        }
    });

    win.add(root);

    win.add_events(
        Gdk.EventMask.BUTTON_PRESS_MASK |
        Gdk.EventMask.BUTTON_RELEASE_MASK |
        Gdk.EventMask.POINTER_MOTION_MASK |
        Gdk.EventMask.ENTER_NOTIFY_MASK |
        Gdk.EventMask.LEAVE_NOTIFY_MASK);

    win.connect('button-press-event', onPress);
    win.connect('button-release-event', onRelease);
    win.connect('motion-notify-event', onMotion);
    win.connect('enter-notify-event', () => {
        noteActivity();
        return false;
    });
}

// GJS 1.80 的 Gdk.Event 是 union 包装，字段不再直接挂在对象上，得走 get_*()。
// get_button() 返回 [ok, button]，get_root_coords() 返回 [ok, x, y]（逻辑坐标，
// 与 win.get_position()/win.move() 同一套单位）。
function pointerButton(event) {
    const [, button] = event.get_button();
    return button;
}

function pointerRoot(event) {
    const [, x, y] = event.get_root_coords();
    return [x, y];
}

function onPress(widget, event) {
    noteActivity();
    const button = pointerButton(event);
    debug('press button=' + button + ' locked=' + config.toolbar.locked);
    if (button !== 1)
        return false;
    if (config.toolbar.locked)
        return false;
    const [wx, wy] = win.get_position();
    const [rx, ry] = pointerRoot(event);
    drag = {
        dx: Math.round(rx) - wx,
        dy: Math.round(ry) - wy,
    };
    return false;
}

function onMotion(widget, event) {
    if (!drag)
        return false;
    const [rx, ry] = pointerRoot(event);
    win.move(Math.round(rx - drag.dx), Math.round(ry - drag.dy));
    return false;
}

function onRelease(widget, event) {
    if (!drag)
        return false;
    drag = null;
    snapAfterDrag();
    return false;
}

function setDocked(docked) {
    state.docked = docked;
    const vertical = docked === 'left' || docked === 'right';
    root.set_orientation(vertical ? Gtk.Orientation.VERTICAL : Gtk.Orientation.HORIZONTAL);
    win.queue_resize();
    // 换方向后窗口尺寸要等一轮布局才更新，立刻定位会用旧尺寸（竖条的尺寸去算
    // 底边位置就会偏高）。隔一小会儿再按新尺寸定位一次。
    GLib.timeout_add(GLib.PRIORITY_DEFAULT, 150, () => {
        applyPosition();
        return GLib.SOURCE_REMOVE;
    });
}

function snapAfterDrag() {
    const [wx, wy] = win.get_position();
    const [ww, wh] = win.get_size();
    const wa = monitorFor(win);

    let docked = null;

    if (config.toolbar.bottom_bar &&
        wy + wh > wa.y + wa.height - 64) {
        docked = 'bottom';
    } else if (config.toolbar.dock) {
        if (wx < wa.x + 48)
            docked = 'left';
        else if (wx + ww > wa.x + wa.width - 48)
            docked = 'right';
    }

    if (docked !== state.docked)
        setDocked(docked);
    // 竖条/横条的尺寸不一样，等布局按新方向重新算完尺寸再定位。
    state.x = wx;
    state.y = wy;
    GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
        applyPosition();
        writeJson(STATE_PATH, state);
        return GLib.SOURCE_REMOVE;
    });
}

function applyPosition() {
    const wa = monitorFor(win);
    const [ww, wh] = win.get_size();
    let x = state.x;
    let y = state.y;
    if (x === null || y === null) {
        // 默认放在右下角，离边 16px。
        x = wa.x + wa.width - ww - 16;
        y = wa.y + wa.height - wh - 16;
    }
    // 停靠边上的位置按当前尺寸重算，换方向后不会留在屏幕外。
    // 留 6px 边距，圆角不会被屏幕边缘切掉。
    if (state.docked === 'left') {
        x = wa.x + 6;
    } else if (state.docked === 'right') {
        x = wa.x + wa.width - ww - 6;
    } else if (state.docked === 'bottom') {
        x = wa.x + Math.round((wa.width - ww) / 2);
        y = wa.y + wa.height - wh - 6;
    }
    // 夹回工作区，避免显示器变化后跑出屏幕。
    x = Math.max(wa.x, Math.min(x, wa.x + wa.width - ww));
    y = Math.max(wa.y, Math.min(y, wa.y + wa.height - wh));
    win.move(Math.round(x), Math.round(y));
    state.x = Math.round(x);
    state.y = Math.round(y);
}

function applyVisibility() {
    if (!win)
        return;
    const show = !!config.toolbar.enabled && activeIsCyime;
    if (show) {
        if (!win.get_visible()) {
            win.show_all();
            applyPosition();
        }
    } else if (win.get_visible()) {
        win.hide();
    }
    applyOpacity();
}

// 打开剪贴板浮窗：列出 clipboard-history.json 里的条目，点击后写入系统剪贴板
// 并发送 Ctrl+V 插入当前输入框。
function openClipboard() {
    if (clipboardPopup) {
        clipboardPopup.close();
        clipboardPopup = null;
        return;
    }
    if (config.toolbar.clipboard_mode === 'system') {
        // 系统剪贴板模式：直接粘贴当前剪贴板。
        try {
            GLib.spawn_command_line_async('xdotool key --clearmodifiers ctrl+v');
        } catch (error) {
            logError(error);
        }
        return;
    }

    const history = readJson(HISTORY_PATH) || {};
    const entries = Array.isArray(history.entries) ? history.entries : [];
    const popup = new Gtk.Window();
    popup.set_decorated(false);
    popup.set_type_hint(Gdk.WindowTypeHint.POPUP_MENU);
    popup.set_skip_taskbar_hint(true);
    popup.set_skip_pager_hint(true);
    popup.set_accept_focus(false);
    popup.set_focus_on_map(false);
    popup.set_app_paintable(true);
    popup.set_resizable(false);
    const popupScreen = popup.get_screen();
    const popupVisual = popupScreen.get_rgba_visual();
    if (popupVisual)
        popup.set_visual(popupVisual);
    popup.override_background_color(Gtk.StateFlags.NORMAL, transparentRgba());

    const box = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
    box.get_style_context().add_class('clipboard-popup');

    if (entries.length === 0) {
        const empty = new Gtk.Label({ label: '还没有剪贴板历史' });
        empty.get_style_context().add_class('clipboard-empty');
        box.pack_start(empty, false, false, 8);
    } else {
        for (const entry of entries.slice(0, 30)) {
            const text = String(entry.text || '').replace(/\s+/g, ' ').trim();
            if (!text)
                continue;
            const shown = text.length > 40 ? text.slice(0, 40) + '…' : text;
            const button = new Gtk.Button({ label: shown });
            button.set_relief(Gtk.ReliefStyle.NONE);
            button.set_can_focus(false);
            // Gtk.Button 没有 set_xalign（那是 Label 的），改内部标签。
            const child = button.get_child();
            if (child && child.set_xalign)
                child.set_xalign(0);
            button.get_style_context().add_class('clipboard-item');
            button.connect('clicked', () => {
                // GJS 1.80 里没有 Gdk.SELECTION_CLIPBOARD 常量，得自己 intern。
                const clipboard = Gtk.Clipboard.get(
                    Gdk.Atom.intern('CLIPBOARD', false));
                clipboard.set_text(String(entry.text || ''), -1);
                clipboard.store();
                popup.close();
                clipboardPopup = null;
                // 等浮窗关掉、焦点回到原窗口再发送 Ctrl+V。
                GLib.timeout_add(GLib.PRIORITY_DEFAULT, 200, () => {
                    try {
                        GLib.spawn_command_line_async(
                            'xdotool key --clearmodifiers ctrl+v');
                    } catch (error) {
                        logError(error);
                    }
                    return GLib.SOURCE_REMOVE;
                });
            });
            box.pack_start(button, false, false, 0);
        }
    }

    // 历史可能很多，放进滚动容器并限制最大高度，否则弹窗会长出屏幕。
    const scroller = new Gtk.ScrolledWindow();
    scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC);
    scroller.set_propagate_natural_width(true);
    scroller.set_propagate_natural_height(true);
    scroller.set_max_content_height(360);
    scroller.set_max_content_width(360);
    scroller.add(box);
    popup.add(scroller);
    popup.show_all();

    // 贴着工具栏上方/右方弹出。
    const [wx, wy] = win.get_position();
    const [ww, wh] = win.get_size();
    const wa = monitorFor(win);
    const [pw, ph] = popup.get_size();
    let px = wx;
    let py = wy - ph - 8;
    if (py < wa.y)
        py = wy + wh + 8;
    if (py + ph > wa.y + wa.height)
        py = wa.y + wa.height - ph - 6;
    if (py < wa.y)
        py = wa.y;
    px = Math.max(wa.x, Math.min(px, wa.x + wa.width - pw));
    popup.move(Math.round(px), Math.round(py));
    clipboardPopup = popup;
    popup.connect('destroy', () => {
        if (clipboardPopup === popup)
            clipboardPopup = null;
    });
    noteActivity();
}

function checkEngineScope() {
    try {
        const [ok, stdout] = GLib.spawn_command_line_sync('ibus engine');
        if (ok) {
            const name = decode(stdout).trim();
            if (name)
                activeIsCyime = name.includes('cyime');
        }
    } catch (error) {
        // ibus 没跑或没有 DISPLAY 时保持上次状态，不把工具栏藏掉。
    }
}

function watchCursor() {
    try {
        const file = Gio.File.new_for_path(CURSOR_PATH);
        const info = file.query_info(
            'time::modified', Gio.FileQueryInfoFlags.NONE, null);
        const mtime = info.get_attribute_uint64('time::modified');
        if (mtime && mtime !== lastCursorMtime) {
            lastCursorMtime = mtime;
            noteActivity();
        }
    } catch (error) {
        // 没有光标文件说明还没打过字，忽略。
    }
}

function reloadConfig() {
    config = loadConfig();
    refreshLabels();
    applyOpacity();
    applyVisibility();
}

function watchConfig() {
    try {
        const file = Gio.File.new_for_path(CONFIG_PATH);
        configMonitor = file.monitor_file(Gio.FileMonitorFlags.NONE, null);
        configMonitor.connect('changed', (m, f, other, event) => {
            debug('config changed event=' + event);
            reloadConfig();
        });
    } catch (error) {
        logError(error);
    }
}

// 文件监视器在 GJS 里可能被 GC 掉（见 configMonitor 的注释），再加一层
// mtime 轮询兜底：每秒看一眼配置文件的修改时间，变了就重读。
function pollConfig() {
    try {
        const file = Gio.File.new_for_path(CONFIG_PATH);
        const info = file.query_info(
            'time::modified', Gio.FileQueryInfoFlags.NONE, null);
        const mtime = info.get_attribute_uint64('time::modified');
        if (lastConfigMtime && mtime && mtime !== lastConfigMtime)
            reloadConfig();
        lastConfigMtime = mtime;
    } catch (error) {
        // 配置文件暂时读不到（刚被原子替换）时忽略，下一秒再试。
    }
}

const app = new Gtk.Application({
    application_id: APP_ID,
    flags: Gio.ApplicationFlags.FLAGS_NONE,
});

app.connect('activate', () => {
    if (win) {
        win.present();
        return;
    }

    const provider = new Gtk.CssProvider();
    try {
        provider.load_from_path(STYLE_PATH);
        Gtk.StyleContext.add_provider_for_screen(
            Gdk.Screen.get_default(), provider,
            Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION);
    } catch (error) {
        logError(error);
    }

    buildToolbar();
    // 窗口要挂到 Application 上，并且 hold() 住：工具栏多数时间是隐藏的，
    // Gtk.Application 在没有可见窗口时会直接退出，hold 让进程常驻等配置变化。
    app.add_window(win);
    app.hold();
    setDocked(state.docked);
    refreshLabels();
    applyVisibility();

    // 每 2 秒看一次当前输入法，切到别的输入法就隐藏。
    GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, 2, () => {
        checkEngineScope();
        applyVisibility();
        return GLib.SOURCE_CONTINUE;
    });

    // 每秒处理空闲淡出和「是否在打字」。
    GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, 1, () => {
        pollConfig();
        watchCursor();
        avoidInput();
        const seconds = Number(config.toolbar.idle_fade_seconds);
        if (seconds > 0 && !idleFaded) {
            const idle = (GLib.get_monotonic_time() - lastActivity) / 1e6;
            if (idle >= seconds) {
                idleFaded = true;
                applyOpacity();
            }
        }
        return GLib.SOURCE_CONTINUE;
    });

    watchConfig();
});

app.run([]);
