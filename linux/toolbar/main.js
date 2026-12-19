// SPDX-License-Identifier: GPL-3.0-only
//
// CyIME-linux 悬浮工具栏（GJS + GTK3）。
//
// 对应 Windows「悬浮工具栏」页：桌面常驻的小浮动条，可拖动、靠边停靠、锁定、
// 空闲淡出，只在输入框有焦点时显示。
//
// 按钮顺序与图标对齐 Windows（见 `docs/architecture.md` 的「悬浮工具栏」）：
//   ⠿ 中/英  ☾(半角/全角)  。(中文/英文标点)  ☺(表情)  🎤(语音)  📋(剪贴板)
//   ⚙(设置)  ‹(收起)
// 收起后只留 ⠿ 中/英 🎤 ⋯；右键中/英打开输入方案菜单；切开关后上方弹状态提示
// 「拼音 · 全角 · 中文标点」。
//
// 它是独立进程：卡住或崩溃不会把 IBus 引擎拖下水。位置等运行时状态放在
// toolbar-state.json，其余设置与设置面板共用 config.json。

import Gdk from 'gi://Gdk?version=3.0';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Gtk from 'gi://Gtk?version=3.0';
import Pango from 'gi://Pango';
import PangoCairo from 'gi://PangoCairo';

const APP_ID = 'org.cyimelinux.Toolbar';
const CONFIG_DIR = GLib.build_filenamev([GLib.get_user_config_dir(), 'cyime-linux']);
const CONFIG_PATH = GLib.build_filenamev([CONFIG_DIR, 'config.json']);
// 位置/停靠是运行时状态，单独放一个文件：面板每次保存会整份重写 config.json，
// 混在一起会被面板用旧的 x/y 覆盖掉。
const STATE_PATH = GLib.build_filenamev([CONFIG_DIR, 'toolbar-state.json']);
// 引擎每次焦点变化/按键/光标更新时写这里：光标位置、左侧已输入文字的近似宽度、
// 是否聚焦、当前方案。工具栏读它来「避开输入区域」「只在输入时显示」、显示状态
// 提示，并判断是否在打字（消除空闲淡出）。
const CURSOR_PATH = GLib.build_filenamev([
    GLib.get_user_cache_dir(), 'cyime-linux', 'cursor.json',
]);
const SCRIPT_PATH = GLib.filename_from_uri(import.meta.url)[0];
const BASE_DIR = GLib.path_get_dirname(SCRIPT_PATH);
const STYLE_PATH = GLib.build_filenamev([BASE_DIR, 'style.css']);
// 表情面板的候选 emoji 来自 opencc 随附的词表（形如「开心 开心 😄 😆」）。
const EMOJI_PATH = GLib.build_filenamev([
    BASE_DIR, '..', 'schemes', 'rime_chinese', 'opencc', 'cyime_emoji.txt',
]);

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
    expanded: true,
};

const ENGINE_DEFAULTS = {
    ascii_mode: false,
    full_shape: false,
    chinese_punctuation: true,
    traditional: false,
    numpad_t9: false,
    schema: 'cyime_pinyin_5',
};

// 右键方案菜单与状态提示用的名字。顺序对齐 Windows 的工具栏菜单。
const SCHEME_MENU = [
    ['pinyin', '全拼'],
    ['double', '小鹤双拼'],
    ['ziranma', '自然码'],
    ['znabc', '智能ABC双拼'],
    ['jiajia', '拼音加加'],
    ['shoudao', '首道双拼'],
    ['microsoft', '微软双拼'],
    ['wubi', '五笔86'],
    ['cangjie', '仓颉五代'],
    ['quick', '仓颉速成'],
];

// 状态提示里方案的名字（Windows 对全拼显示「拼音」）。
const SCHEME_TOAST = {
    pinyin: '拼音',
    double: '小鹤双拼',
    ziranma: '自然码',
    znabc: '智能ABC双拼',
    jiajia: '拼音加加',
    shoudao: '首道双拼',
    microsoft: '微软双拼',
    wubi: '五笔86',
    cangjie: '仓颉五代',
    quick: '仓颉速成',
    nine: '九键',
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
// 由「只在用户点按钮时写」降到最低（面板那边另外有三路合并）。
function updateEngineConfig(mutate) {
    const raw = readJson(CONFIG_PATH) || {};
    if (!raw.engine || typeof raw.engine !== 'object')
        raw.engine = {};
    mutate(raw.engine);
    return writeJson(CONFIG_PATH, raw);
}

// 改 toolbar 段（剪贴板右键切换、收起/展开状态用）。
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
let inputFocused = false;
let currentScheme = '';
let cursorState = null;
let clipboardPopup = null;
let emojiPopup = null;
let avoidApplied = false;
// GJS 的 GC 会回收没有 JS 引用的 Gio.FileMonitor，信号随之断掉（表现为「改配置
// 工具栏有时有反应有时没有」）。必须留一个长期引用。
let configMonitor = null;
let lastConfigMtime = 0;
let schemeMenu = null;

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
        baseX = wa.x + Math.round((wa.width - ww) / 2);
        baseY = wa.y + wa.height - wh - 6;
    }

    if (config.toolbar.avoid_input === false) {
        if (avoidApplied) {
            win.move(Math.round(baseX), Math.round(baseY));
            avoidApplied = false;
        }
        return;
    }

    let overlap = false;
    if (cursorState) {
        const ts = Number(cursorState.ts) || 0;
        // 光标信息超过 5 秒就算过期（用户停手了 / 输入框失焦了）。
        const stale = ts > 0 && (Date.now() - ts) > 5000;
        if (!stale) {
            const cx = Number(cursorState.x) || 0;
            const cy = Number(cursorState.y) || 0;
            const cw = Number(cursorState.w) || 0;
            const ch = Number(cursorState.h) || 0;
            const left = Number(cursorState.left) || 0;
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

// ── 方案名 / 状态提示 ───────────────────────────────────────────────────────

function schemeBase(id) {
    return String(id || '')
        .replace(/^cyime_/, '')
        .replace(/_\d+$/, '');
}

function currentSchemeText() {
    const id = currentScheme || (config && config.engine && config.engine.schema) || '';
    const base = schemeBase(id);
    return SCHEME_TOAST[base] || base || '输入法';
}

function statusText() {
    const width = config.engine.full_shape ? '全角' : '半角';
    const punct = config.engine.chinese_punctuation ? '中文标点' : '英文标点';
    return `${currentSchemeText()} · ${width} · ${punct}`;
}

let toastWin = null;
let toastLabel = null;
let toastTimer = 0;

function showStatusToast() {
    const text = statusText();
    if (!toastWin) {
        toastWin = new Gtk.Window();
        toastWin.set_decorated(false);
        toastWin.set_app_paintable(true);
        toastWin.set_type_hint(Gdk.WindowTypeHint.POPUP_MENU);
        toastWin.set_skip_taskbar_hint(true);
        toastWin.set_skip_pager_hint(true);
        toastWin.set_accept_focus(false);
        toastWin.set_focus_on_map(false);
        toastWin.set_resizable(false);
        const screen = toastWin.get_screen();
        const visual = screen.get_rgba_visual();
        if (visual)
            toastWin.set_visual(visual);
        toastWin.override_background_color(Gtk.StateFlags.NORMAL, transparentRgba());
        toastLabel = new Gtk.Label({ label: text });
        toastLabel.get_style_context().add_class('toolbar-toast');
        toastWin.add(toastLabel);
    } else {
        toastLabel.set_label(text);
    }
    toastWin.show_all();

    // 贴在工具栏正上方居中。
    const [wx, wy] = win.get_position();
    const [ww] = win.get_size();
    const wa = monitorFor(win);
    const [tw, th] = toastWin.get_size();
    let tx = wx + Math.round((ww - tw) / 2);
    let ty = wy - th - 8;
    if (ty < wa.y)
        ty = wy + win.get_size()[1] + 8;
    tx = Math.max(wa.x, Math.min(tx, wa.x + wa.width - tw));
    toastWin.move(Math.round(tx), Math.round(ty));

    if (toastTimer) {
        GLib.source_remove(toastTimer);
        toastTimer = 0;
    }
    toastTimer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 1600, () => {
        toastTimer = 0;
        if (toastWin)
            toastWin.hide();
        return GLib.SOURCE_REMOVE;
    });
}

function hideStatusToast() {
    if (toastTimer) {
        GLib.source_remove(toastTimer);
        toastTimer = 0;
    }
    if (toastWin)
        toastWin.hide();
}

// ── 按钮渲染 ────────────────────────────────────────────────────────────────

function refreshLabels() {
    if (!win)
        return;
    if (buttons.ascii)
        buttons.ascii.set_label(config.engine.ascii_mode ? '英' : '中');
    if (buttons.shape) {
        // 图标（moon/ring）由绘制回调按 full_shape 现取，状态变了重绘即可。
        const child = buttons.shape.get_child();
        if (child && child.queue_draw)
            child.queue_draw();
        else
            buttons.shape.queue_draw();
    }
    if (buttons.punct) {
        // 标点文字由 makePunctIcon 的绘制回调按 chinese_punctuation 现取，重绘即可。
        const child = buttons.punct.get_child();
        if (child && child.queue_draw)
            child.queue_draw();
        else
            buttons.punct.queue_draw();
    }
    // 切到非默认状态时高亮：英文、全角、英文标点。
    const states = {
        ascii: !!config.engine.ascii_mode,
        shape: !!config.engine.full_shape,
        punct: !config.engine.chinese_punctuation,
    };
    for (const [key, on] of Object.entries(states)) {
        const button = buttons[key];
        if (!button)
            continue;
        if (on)
            button.get_style_context().add_class('state-on');
        else
            button.get_style_context().remove_class('state-on');
    }
    applyExpanded();
}

// 按配置设置按钮可见性。只开关按钮，不动窗口尺寸（不触发 resize）。
// 显示窗口之前要先按这个状态布局——不能靠 win.show_all()，它会把之前
// 收起的按钮全部重新显示，窗口瞬间变宽，在屏幕边上会被 WM 挤到别处，
// 等 applyExpanded() 收回又跳回来，看起来就是「聚焦时工具栏闪一下」。
function syncExpandedButtons() {
    const expanded = config.toolbar.expanded !== false;
    for (const key of ['shape', 'punct', 'emoji', 'clipboard', 'settings', 'collapse'])
        if (buttons[key])
            buttons[key].set_visible(expanded);
    if (buttons.expand)
        buttons.expand.set_visible(!expanded);
}

// 收起/展开：收起后只留 ⠿ 中/英 🎤 ⋯，与 Windows 一致。
function applyExpanded() {
    if (!win)
        return;
    syncExpandedButtons();
    win.queue_resize();
    // 尺寸变了，稍后按新尺寸重新定位（贴底时居中）。
    GLib.timeout_add(GLib.PRIORITY_DEFAULT, 150, () => {
        applyPosition();
        return GLib.SOURCE_REMOVE;
    });
}

function toggleEngine(field) {
    updateEngineConfig(engine => {
        engine[field] = !engine[field];
    });
    reloadConfig();
    showStatusToast();
}

// ── 图标绘制 ────────────────────────────────────────────────────────────────
//
// 图标形状直接取自 Windows 版：笑/剪贴板/圆环是 CyIME.Settings.dll 里的 Path
// 几何，月牙/麦克风/齿轮/箭头是 Segoe MDL2 字形的轮廓。都已展平成 24×24 坐标
// 的多边形，存在 icons.json（stroke=true 的描边，其余按 winding 填充）。
// 这样和 Windows 的图标是同一套形状，不依赖系统图标主题。

const ICONS_PATH = GLib.build_filenamev([BASE_DIR, 'icons.json']);
let toolbarIcons = null;

function loadIcons() {
    if (!toolbarIcons)
        toolbarIcons = readJson(ICONS_PATH) || {};
    return toolbarIcons;
}

function drawPolygons(cr, icon) {
    cr.newPath();
    for (const poly of icon.polys || []) {
        if (!poly || poly.length < 4)
            continue;
        cr.moveTo(poly[0], poly[1]);
        for (let i = 2; i < poly.length; i += 2)
            cr.lineTo(poly[i], poly[i + 1]);
        cr.closePath();
    }
    if (icon.stroke)
        cr.stroke();
    else
        cr.fill();
}

// 拖动柄：2 列 × 3 行小圆点（Windows 的 ⠿ 样式）。
function drawHandle(cr) {
    cr.newPath();
    for (const x of [8, 16]) {
        for (const y of [5.5, 12, 18.5]) {
            cr.newSubPath();
            cr.arc(x, y, 1.35, 0, Math.PI * 2);
        }
    }
    cr.fill();
}

function makeCairoIcon(name, size) {
    const area = new Gtk.DrawingArea();
    area.set_size_request(size, size);
    // 按钮内容区比 16px 高时，默认的 fill 会把图标画在左上角；显式居中。
    area.set_valign(Gtk.Align.CENTER);
    area.set_halign(Gtk.Align.CENTER);
    area.connect('draw', (widget, cr) => {
        // name 可以是字符串或函数（全/半角按钮在 moon 和 ring 之间切换）。
        const iconName = typeof name === 'function' ? name() : name;
        cr.save();
        cr.scale(size / 24, size / 24);
        cr.setSourceRGB(0x20 / 255, 0x20 / 255, 0x20 / 255);
        if (iconName === 'handle') {
            drawHandle(cr);
        } else {
            const icon = loadIcons()[iconName];
            if (icon) {
                if (icon.stroke) {
                    cr.setLineWidth(1.9);
                    cr.setLineCap(1);
                    cr.setLineJoin(1);
                }
                drawPolygons(cr, icon);
            }
        }
        cr.restore();
        return false;
    });
    return area;
}

// 标点按钮（。 , / . ,）。用 Pango 画文字、按墨迹中心对齐：直接用 Gtk.Label
// 时「。」「，」贴在基线上，视觉上比旁边的图标低半格；而用 Pango rise 抬上去会
// 把行高一起撑大（工具栏会变矮胖）。这里按墨迹包围盒居中，高度不变。
function makePunctIcon(width, height) {
    const area = new Gtk.DrawingArea();
    area.set_size_request(width, height);
    area.set_valign(Gtk.Align.CENTER);
    area.set_halign(Gtk.Align.CENTER);
    area.connect('draw', (widget, cr) => {
        const text = config.engine.chinese_punctuation ? '。,' : '.,';
        const layout = PangoCairo.create_layout(cr);
        const desc = Pango.FontDescription.from_string('Sans');
        desc.set_absolute_size(15 * Pango.SCALE);
        layout.set_font_description(desc);
        layout.set_text(text, -1);
        const [ink] = layout.get_pixel_extents();
        cr.setSourceRGB(0x20 / 255, 0x20 / 255, 0x20 / 255);
        // 用 15px 的「。,」墨迹约 15.5px 宽，16×16 方框刚好贴边、竖排时容易被裁；
        // 给宽一点的框（22px），在框中居中。
        cr.moveTo((width - ink.width) / 2 - ink.x,
                  (height - ink.height) / 2 - ink.y);
        PangoCairo.show_layout(cr, layout);
        return false;
    });
    return area;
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

    handle = makeCairoIcon('handle', 16);
    handle.get_style_context().add_class('toolbar-handle');
    root.pack_start(handle, false, false, 0);

    const baseButton = () => {
        const button = new Gtk.Button();
        button.set_relief(Gtk.ReliefStyle.NONE);
        button.set_can_focus(false);
        button.set_valign(Gtk.Align.CENTER);
        button.set_halign(Gtk.Align.CENTER);
        button.get_style_context().add_class('toolbar-button');
        return button;
    };

    const makeLabelButton = (key, text, onClick) => {
        const button = baseButton();
        button.set_label(text);
        button.connect('clicked', () => {
            noteActivity();
            onClick();
        });
        root.pack_start(button, false, false, 0);
        buttons[key] = button;
        return button;
    };

    const makeCairoButton = (key, iconName, onClick) => {
        const button = baseButton();
        button.add(makeCairoIcon(iconName, 16));
        button.connect('clicked', () => {
            noteActivity();
            onClick();
        });
        root.pack_start(button, false, false, 0);
        buttons[key] = button;
        return button;
    };

    // 中 / 英：单击切换；右键打开输入方案菜单。
    makeLabelButton('ascii', '中', () => toggleEngine('ascii_mode'));
    buttons.ascii.add_events(Gdk.EventMask.BUTTON_PRESS_MASK);
    buttons.ascii.connect('button-press-event', (widget, event) => {
        if (pointerButton(event) !== 3)
            return false;
        noteActivity();
        showSchemeMenu();
        return true;
    });

    // 全/半角：半角是 Fluent Weather Moon，全角是 Fluent Circle（都是 16px 图标，
    // 和别的按钮同一套，不再用文字字形 ☾/○——它们比图标细、小一截）。
    makeCairoButton('shape', () => (config.engine.full_shape ? 'ring' : 'moon'),
        () => toggleEngine('full_shape'));
    // 中文/英文标点：「。 ,」/「.,」，用 Cairo 画（见 makePunctIcon）。
    {
        const button = baseButton();
        button.add(makePunctIcon(22, 16));
        button.connect('clicked', () => {
            noteActivity();
            toggleEngine('chinese_punctuation');
        });
        root.pack_start(button, false, false, 0);
        buttons.punct = button;
    }

    makeCairoButton('emoji', 'smile', () => openEmoji());
    // 语音：Linux 端语音转文本尚未移植，按钮先保留（对齐图标），点按给提示。
    makeCairoButton('mic', 'mic', () => {
        showToastText('语音转文本尚未移植');
    });
    makeCairoButton('clipboard', 'clipboard', () => openClipboard());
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
    makeCairoButton('settings', 'gear', () => {
        try {
            GLib.spawn_command_line_async('cyime-linux-settings');
        } catch (error) {
            logError(error);
        }
    });

    // 收起：Fluent Chevron Left（展开时）；展开：Fluent More Horizontal（收起时）。
    makeCairoButton('collapse', 'chevron', () => {
        updateToolbarConfig(toolbar => {
            toolbar.expanded = false;
        });
        reloadConfig();
    });
    makeCairoButton('expand', 'more', () => {
        updateToolbarConfig(toolbar => {
            toolbar.expanded = true;
        });
        reloadConfig();
    });

    win.add(root);
    // 子控件只 show_all 一次（窗口仍隐藏，不会闪）。之后显示窗口只用 win.show(),
    // 不再 show_all，否则会把 set_visible(false) 的按钮重新亮出来。
    root.show_all();
    syncExpandedButtons();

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
    // 窗口尺寸一变（收起/展开、竖条/横条切换）就重定位。工具栏显示时尺寸还是
    // 默认值，等布局算完才是真实尺寸，靠这个信号补一次定位。
    win.connect('size-allocate', () => {
        if (!win.get_visible() || drag)
            return;
        schedulePosition();
    });
}

// 任意文本的临时提示（语音按钮「尚未移植」等）。
function showToastText(text) {
    if (!toastWin) {
        showStatusToast();
    }
    if (!toastWin)
        return;
    toastLabel.set_label(text);
    toastWin.show_all();
    const [wx, wy] = win.get_position();
    const [ww] = win.get_size();
    const wa = monitorFor(win);
    const [tw, th] = toastWin.get_size();
    let tx = wx + Math.round((ww - tw) / 2);
    let ty = wy - th - 8;
    if (ty < wa.y)
        ty = wy + win.get_size()[1] + 8;
    tx = Math.max(wa.x, Math.min(tx, wa.x + wa.width - tw));
    toastWin.move(Math.round(tx), Math.round(ty));
    if (toastTimer) {
        GLib.source_remove(toastTimer);
        toastTimer = 0;
    }
    toastTimer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 1600, () => {
        toastTimer = 0;
        if (toastWin)
            toastWin.hide();
        return GLib.SOURCE_REMOVE;
    });
}

// 右键「中」：方案菜单（对齐 Windows：10 种方案 + 小键盘九宫格 + 繁体输出）。
function showSchemeMenu() {
    if (schemeMenu) {
        schemeMenu.popup_at_pointer(null);
        return;
    }
    schemeMenu = new Gtk.Menu();
    const pageSize = Math.max(3, Math.min(9, Number(config.candidate && config.candidate.page_size) || 5));
    const currentBase = schemeBase(config.engine.schema);

    for (const [base, name] of SCHEME_MENU) {
        const item = new Gtk.MenuItem({
            label: base === currentBase ? '✓ ' + name : name,
        });
        item.connect('activate', () => {
            updateEngineConfig(engine => {
                engine.schema = 'cyime_' + base + '_' + pageSize;
            });
            reloadConfig();
            showStatusToast();
        });
        schemeMenu.append(item);
    }
    schemeMenu.append(new Gtk.SeparatorMenuItem());

    const nineItem = new Gtk.MenuItem({
        label: config.engine.numpad_t9 ? '✓ 小键盘九宫格' : '小键盘九宫格',
    });
    nineItem.connect('activate', () => {
        toggleEngine('numpad_t9');
    });
    schemeMenu.append(nineItem);

    const tradItem = new Gtk.MenuItem({
        label: config.engine.traditional ? '✓ 繁体输出' : '繁体输出',
    });
    tradItem.connect('activate', () => {
        toggleEngine('traditional');
    });
    schemeMenu.append(tradItem);

    schemeMenu.show_all();
    schemeMenu.popup_at_pointer(null);
}

// 表情面板：列出 opencc 词表里的 emoji，点击插入当前输入框。
function loadEmojiList() {
    try {
        const [ok, bytes] = GLib.file_get_contents(EMOJI_PATH);
        if (!ok || !bytes)
            return [];
        const text = decode(bytes);
        const set = new Set();
        for (const ch of text) {
            const code = ch.codePointAt(0);
            if ((code >= 0x1f000 && code <= 0x1faff) ||
                (code >= 0x2600 && code <= 0x27bf)) {
                set.add(ch);
                if (set.size >= 260)
                    break;
            }
        }
        return [...set];
    } catch (error) {
        return [];
    }
}

function openEmoji() {
    if (emojiPopup) {
        emojiPopup.close();
        emojiPopup = null;
        return;
    }
    const list = loadEmojiList();
    const popup = new Gtk.Window();
    popup.set_decorated(false);
    popup.set_type_hint(Gdk.WindowTypeHint.POPUP_MENU);
    popup.set_skip_taskbar_hint(true);
    popup.set_skip_pager_hint(true);
    popup.set_accept_focus(false);
    popup.set_focus_on_map(false);
    popup.set_app_paintable(true);
    popup.set_resizable(false);
    const screen = popup.get_screen();
    const visual = screen.get_rgba_visual();
    if (visual)
        popup.set_visual(visual);
    popup.override_background_color(Gtk.StateFlags.NORMAL, transparentRgba());

    const grid = new Gtk.Grid();
    grid.set_row_spacing(2);
    grid.set_column_spacing(2);
    grid.get_style_context().add_class('emoji-popup');
    let index = 0;
    for (const ch of list) {
        const button = new Gtk.Button({ label: ch });
        button.set_relief(Gtk.ReliefStyle.NONE);
        button.set_can_focus(false);
        button.get_style_context().add_class('emoji-item');
        button.connect('clicked', () => {
            popup.close();
            emojiPopup = null;
            insertText(ch);
        });
        grid.attach(button, index % 10, Math.floor(index / 10), 1, 1);
        index++;
    }
    const scroller = new Gtk.ScrolledWindow();
    scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC);
    scroller.set_max_content_height(280);
    scroller.set_max_content_width(360);
    scroller.set_propagate_natural_width(true);
    scroller.set_propagate_natural_height(true);
    scroller.add(grid);
    popup.add(scroller);
    popup.show_all();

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
    emojiPopup = popup;
    popup.connect('destroy', () => {
        if (emojiPopup === popup)
            emojiPopup = null;
    });
    noteActivity();
}

// 写入系统剪贴板并发送 Ctrl+V。剪贴板和表情面板共用。
function insertText(text) {
    // GJS 1.80 里没有 Gdk.SELECTION_CLIPBOARD 常量，得自己 intern。
    const clipboard = Gtk.Clipboard.get(Gdk.Atom.intern('CLIPBOARD', false));
    clipboard.set_text(text, -1);
    clipboard.store();
    // 等浮窗关掉、焦点回到原窗口再发送 Ctrl+V。
    GLib.timeout_add(GLib.PRIORITY_DEFAULT, 200, () => {
        try {
            GLib.spawn_command_line_async('xdotool key --clearmodifiers ctrl+v');
        } catch (error) {
            logError(error);
        }
        return GLib.SOURCE_REMOVE;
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

// ── 靠边吸附预览 ────────────────────────────────────────────────────────────
//
// Windows 拖动靠近左右边时会显示蓝色轮廓，松手后变竖条（贴底同理）。这里用一个
// 透明窗口画同样的蓝色轮廓，只在拖动期间显示。

let dockPreview = null;

function ensureDockPreview() {
    if (dockPreview)
        return dockPreview;
    const w = new Gtk.Window();
    w.set_decorated(false);
    w.set_app_paintable(true);
    w.set_type_hint(Gdk.WindowTypeHint.POPUP_MENU);
    w.set_skip_taskbar_hint(true);
    w.set_skip_pager_hint(true);
    w.set_accept_focus(false);
    w.set_focus_on_map(false);
    w.set_resizable(false);
    const screen = w.get_screen();
    const visual = screen.get_rgba_visual();
    if (visual)
        w.set_visual(visual);
    w.override_background_color(Gtk.StateFlags.NORMAL, transparentRgba());
    const box = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    box.get_style_context().add_class('dock-preview');
    w.add(box);
    dockPreview = w;
    return w;
}

function showDockPreview(x, y, w, h) {
    const preview = ensureDockPreview();
    preview.set_size_request(w, h);
    preview.resize(w, h);
    preview.move(Math.round(x), Math.round(y));
    if (!preview.get_visible())
        preview.show_all();
}

function hideDockPreview() {
    if (dockPreview && dockPreview.get_visible())
        dockPreview.hide();
}

// 根据当前窗口位置算出「松手会吸附到哪里」，显示对应轮廓。
function updateDockPreview(x, y) {
    if (!drag) {
        hideDockPreview();
        return;
    }
    const [ww, wh] = win.get_size();
    const wa = monitorFor(win);

    if (config.toolbar.bottom_bar && y + wh > wa.y + wa.height - 64) {
        showDockPreview(wa.x + Math.round((wa.width - ww) / 2),
                        wa.y + wa.height - wh - 6, ww, wh);
        return;
    }
    if (config.toolbar.dock) {
        // 竖条大约 44×176（展开时的按钮总高）；位置贴边，y 跟随当前窗口。
        const width = 44;
        const height = 176;
        const py = Math.max(wa.y, Math.min(y, wa.y + wa.height - height));
        if (x < wa.x + 48) {
            showDockPreview(wa.x + 6, py, width, height);
            return;
        }
        if (x + ww > wa.x + wa.width - 48) {
            showDockPreview(wa.x + wa.width - width - 6, py, width, height);
            return;
        }
    }
    hideDockPreview();
}

function onMotion(widget, event) {
    if (!drag)
        return false;
    const [rx, ry] = pointerRoot(event);
    const nx = Math.round(rx - drag.dx);
    const ny = Math.round(ry - drag.dy);
    win.move(nx, ny);
    updateDockPreview(nx, ny);
    return false;
}

function onRelease(widget, event) {
    if (!drag)
        return false;
    const [rx, ry] = pointerRoot(event);
    const x = Math.round(rx - drag.dx);
    const y = Math.round(ry - drag.dy);
    drag = null;
    hideDockPreview();
    // 用松手时的指针坐标反推窗口位置，不用 win.get_position()：窗口刚 move 完，
    // get_position() 可能还是上一帧的旧位置，松手会跳一小段。
    snapAfterDrag(x, y);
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

function snapAfterDrag(wx, wy) {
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
    // applyPosition 用 state.x/y 作为基准（未停靠时直接用它）。松手时如果还留着
    // 拖动前的旧坐标，applyPosition 会把窗口拉回原位——表现就是「松手后跳一下」。
    // 先把松手时的位置写进 state，再让 applyPosition 按停靠规则微调。
    state.x = wx;
    state.y = wy;
    // 竖条/横条的尺寸不一样，等布局按新方向重新算完尺寸再定位，再把实际位置落盘。
    GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
        applyPosition();
        const [px, py] = win.get_position();
        state.x = px;
        state.y = py;
        writeJson(STATE_PATH, state);
        return GLib.SOURCE_REMOVE;
    });
}

function applyPosition() {
    const wa = monitorFor(win);
    let [ww, wh] = win.get_size();
    // 窗口还没映射时 get_size() 是 GtkWindow 的默认 200×200（不是真实布局尺寸），
    // 按它夹位置会算错坐标，所以未映射时用子控件的首选尺寸。
    if (!win.get_mapped()) {
        try {
            const [, natural] = win.get_preferred_size();
            if (natural.width > 1 && natural.height > 1) {
                ww = natural.width;
                wh = natural.height;
            }
        } catch (error) {
            // 保持 get_size() 的结果
        }
    }
    let x = state.x;
    let y = state.y;
    if (x === null || y === null) {
        // 默认放在底部居中，与 Windows 的工具栏默认位置一致。
        x = wa.x + Math.round((wa.width - ww) / 2);
        y = wa.y + wa.height - wh - 6;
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
    debug('applyPosition x=' + Math.round(x) + ' y=' + Math.round(y) +
          ' size=' + ww + 'x' + wh + ' docked=' + state.docked);
    win.move(Math.round(x), Math.round(y));
    // 不在这里回写 state：窗口刚显示时尺寸还是默认的 200×200，按那个尺寸夹一次
    // 会把 state.y 永久改成 652（之后尺寸正常了也不会恢复）。state 只在拖动结束
    // 时（snapAfterDrag）落盘。
}

// 窗口尺寸变化（收起/展开、停靠变竖条）后延迟重定位，避免连续多次 resize 时
// 反复 move。
let positionTimer = 0;

function schedulePosition() {
    if (positionTimer)
        return;
    positionTimer = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 80, () => {
        positionTimer = 0;
        applyPosition();
        return GLib.SOURCE_REMOVE;
    });
}

function applyVisibility() {
    if (!win)
        return;
    // 只在这个输入框用 CyIME 时显示（对齐 Windows「显示范围」）：引擎在
    // focus_in/focus_out 时把 focused 写进 cursor.json。
    const show = !!config.toolbar.enabled && activeIsCyime && inputFocused;
    if (show) {
        if (!win.get_visible()) {
            // 先按展开状态设好按钮可见性、在隐藏状态下摆到最终位置，再 show()。
            // 不要用 show_all()：它会重新显示已收起的按钮，窗口先变宽再变窄，
            // 位置还会被 WM 夹一下，用户看到的就是「闪一下」。
            syncExpandedButtons();
            applyPosition();
            win.show();
        }
    } else {
        if (win.get_visible())
            win.hide();
        hideStatusToast();
        hideDockPreview();
        if (clipboardPopup) {
            clipboardPopup.close();
            clipboardPopup = null;
        }
        if (emojiPopup) {
            emojiPopup.close();
            emojiPopup = null;
        }
        if (schemeMenu)
            schemeMenu.hide();
    }
    applyOpacity();
}

// 打开剪贴板浮窗。结构对齐 Windows 的「CyIME 浮窗」：
//   标题「剪贴板」+ 全部 / 已固定 两个筛选 + Windows 剪贴板 / 管理 / 关闭 三个按钮
//   列表：每条一行，主文本 + 时间（MM-DD HH:MM）
//   底部提示「点击插入到当前输入框 · 右键更多操作」
//   右键菜单：插入到输入框 / 仅复制 / 固定（取消固定）/ 删除
//
// 数据走引擎的 CLI（--clipboard-history list|pin|remove），引擎那边有锁，
// 直接读写 JSON 会和它的轮询线程打架。

const ENGINE_CLI = '/usr/libexec/cyime-linux/cyime-linux-engine';

function historyCli(args) {
    try {
        const [ok, stdout] = GLib.spawn_sync(
            null, [ENGINE_CLI, '--clipboard-history', ...args], null,
            GLib.SpawnFlags.NONE, null);
        if (!ok || !stdout)
            return null;
        return decode(stdout).trim();
    } catch (error) {
        logError(error);
        return null;
    }
}

function loadHistoryEntries(query, pinnedOnly) {
    const raw = historyCli(['list', query || '', pinnedOnly ? '1' : '0']);
    try {
        const parsed = raw ? JSON.parse(raw) : null;
        return Array.isArray(parsed) ? parsed : [];
    } catch (error) {
        return [];
    }
}

function formatStamp(stamp) {
    const when = new Date(Number(stamp) || Date.now());
    const pad = (n) => String(n).padStart(2, '0');
    return pad(when.getMonth() + 1) + '-' + pad(when.getDate()) +
        ' ' + pad(when.getHours()) + ':' + pad(when.getMinutes());
}

// Windows 剪贴板模式：把系统剪贴板的内容粘贴到当前输入框。
//
// 之前这里只发一条 xdotool ctrl+v 就结束了：剪贴板为空、或者点按钮时焦点已经
// 不在输入框（工具栏本身不抢焦点，但点一下仍可能落到别的窗口），粘贴会静默
// 失败，看起来就是「点了没反应」。所以先确认剪贴板非空，粘贴后再核对一次。
function pasteSystemClipboard() {
    // 读剪贴板用 Gtk.Clipboard，不用 xclip：xclip -o 依赖 owner 进程还活着，
    // 很多程序把内容交出去之后就退出了，这时 xclip 直接报「target STRING not
    // available」，看起来像剪贴板是空的。Gtk 这边走 X 的 selection 请求，
    // 只要 owner 还在就能拿到。
    const clipboard = Gtk.Clipboard.get(Gdk.Atom.intern('CLIPBOARD', false));
    const text = clipboard.wait_for_text() || '';
    if (!text) {
        showToastText('剪贴板为空');
        return;
    }
    try {
        GLib.spawn_command_line_async('xdotool key --clearmodifiers ctrl+v');
    } catch (error) {
        logError(error);
        showToastText('粘贴失败');
        return;
    }
    // 只给一个短提示：真正是否粘上取决于当前焦点，无法在这里判断。
    const preview = text.replace(/\s+/g, ' ').trim();
    showToastText('已粘贴 ' + (preview.length > 12 ? preview.slice(0, 12) + '…' : preview));
}

function openClipboard() {
    if (clipboardPopup) {
        clipboardPopup.close();
        clipboardPopup = null;
        return;
    }
    if (config.toolbar.clipboard_mode === 'system') {
        pasteSystemClipboard();
        return;
    }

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

    const outer = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    outer.get_style_context().add_class('clipboard-popup');

    // 筛选状态存在闭包里，重建列表时不丢。
    let pinnedOnly = false;
    const listBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });

    const rebuild = () => {
        while (listBox.get_children().length > 0)
            listBox.remove(listBox.get_children()[0]);
        const entries = loadHistoryEntries('', pinnedOnly);
        if (entries.length === 0) {
            const empty = new Gtk.Label({
                label: pinnedOnly ? '还没有固定的文字。' : '复制文字后会出现在这里。',
            });
            empty.get_style_context().add_class('clipboard-empty');
            empty.set_xalign(0);
            listBox.pack_start(empty, false, false, 0);
        } else {
            for (const entry of entries.slice(0, 50)) {
                listBox.pack_start(makeClipboardRow(entry, rebuild), false, false, 0);
            }
        }
        listBox.show_all();
    };

    // 标题栏：标题 + 筛选 + 右侧按钮。
    const header = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 4 });
    header.get_style_context().add_class('clipboard-header');
    const title = new Gtk.Label({ label: '剪贴板' });
    title.get_style_context().add_class('clipboard-title');
    title.set_xalign(0);
    header.pack_start(title, false, false, 4);

    const makeFilter = (text, pinned) => {
        const button = new Gtk.Button({ label: text });
        button.set_relief(Gtk.ReliefStyle.NONE);
        button.set_can_focus(false);
        button.get_style_context().add_class('clipboard-filter');
        button.connect('clicked', () => {
            pinnedOnly = pinned;
            for (const other of filterButtons)
                other.get_style_context().remove_class('state-on');
            button.get_style_context().add_class('state-on');
            rebuild();
        });
        return button;
    };
    const filterAll = makeFilter('全部', false);
    const filterPinned = makeFilter('已固定', true);
    const filterButtons = [filterAll, filterPinned];
    filterAll.get_style_context().add_class('state-on');
    header.pack_start(filterAll, false, false, 0);
    header.pack_start(filterPinned, false, false, 0);

    const makeHeaderButton = (iconName, tooltip, onClick) => {
        const button = new Gtk.Button();
        button.set_relief(Gtk.ReliefStyle.NONE);
        button.set_can_focus(false);
        button.set_valign(Gtk.Align.CENTER);
        button.get_style_context().add_class('clipboard-header-button');
        button.add(makeCairoIcon(iconName, 16));
        button.set_tooltip_text(tooltip);
        button.connect('clicked', () => {
            noteActivity();
            onClick();
        });
        return button;
    };
    // Windows 剪贴板（Win+V）：切到系统剪贴板并粘贴。
    header.pack_end(makeHeaderButton('clipboard', 'Windows 剪贴板（Win+V）', () => {
        popup.close();
        clipboardPopup = null;
        pasteSystemClipboard();
    }), false, false, 0);
    header.pack_end(makeHeaderButton('gear', '管理剪贴板历史', () => {
        popup.close();
        clipboardPopup = null;
        try {
            GLib.spawn_command_line_async('cyime-linux-settings');
        } catch (error) {
            logError(error);
        }
    }), false, false, 0);
    header.pack_end(makeHeaderButton('more', '关闭', () => {
        popup.close();
        clipboardPopup = null;
    }), false, false, 0);

    outer.pack_start(header, false, false, 0);

    // 列表放进滚动容器，限制高度免得弹出屏幕。
    // 宽度固定成 Windows 那样的窄浮窗（372px）。不设死宽度的话，一条长 URL
    // 会把 natural width 撑到屏幕宽，浮窗变成一大片。
    const scroller = new Gtk.ScrolledWindow();
    scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC);
    // 固定高度 + 固定宽度：让浮窗和 Windows 一样是个窄长条。只设
    // max_content_height 在 propagate_natural_height 打开时会被内容撑开。
    scroller.set_size_request(360, 340);
    scroller.set_propagate_natural_height(false);
    scroller.add(listBox);
    outer.pack_start(scroller, true, true, 0);
    outer.set_size_request(372, -1);

    const hint = new Gtk.Label({ label: '点击插入到当前输入框 · 右键更多操作' });
    hint.get_style_context().add_class('clipboard-hint');
    hint.set_xalign(0);
    outer.pack_start(hint, false, false, 0);

    popup.add(outer);
    rebuild();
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

// 一条历史：主文本 + 时间，左键插入、右键弹菜单（对齐 Windows）。
function makeClipboardRow(entry, refresh) {
    const text = String(entry.text || '');
    const preview = text.replace(/\s+/g, ' ').trim();
    const button = new Gtk.Button();
    button.set_relief(Gtk.ReliefStyle.NONE);
    button.set_can_focus(false);
    button.get_style_context().add_class('clipboard-item');

    const row = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 1 });
    const main = new Gtk.Label({ label: preview.length > 60 ? preview.slice(0, 60) + '…' : preview });
    main.set_xalign(0);
    main.set_ellipsize(3);  // Pango.EllipsizeMode.END
    main.get_style_context().add_class('clipboard-text');
    row.pack_start(main, false, false, 0);
    const meta = new Gtk.Label({ label: formatStamp(entry.stamp) });
    meta.set_xalign(0);
    meta.get_style_context().add_class('clipboard-time');
    row.pack_start(meta, false, false, 0);
    button.add(row);

    button.connect('clicked', () => {
        if (clipboardPopup) {
            clipboardPopup.close();
            clipboardPopup = null;
        }
        insertText(text);
    });
    button.add_events(Gdk.EventMask.BUTTON_PRESS_MASK);
    button.connect('button-press-event', (widget, event) => {
        if (pointerButton(event) !== 3)
            return false;
        noteActivity();
        const menu = new Gtk.Menu();
        const addItem = (label, action) => {
            const item = new Gtk.MenuItem({ label });
            item.connect('activate', action);
            menu.append(item);
        };
        addItem('插入到输入框', () => {
            if (clipboardPopup) {
                clipboardPopup.close();
                clipboardPopup = null;
            }
            insertText(text);
        });
        addItem('仅复制', () => {
            const clipboard = Gtk.Clipboard.get(Gdk.Atom.intern('CLIPBOARD', false));
            clipboard.set_text(text, -1);
            clipboard.store();
        });
        addItem(entry.pinned ? '取消固定' : '固定', () => {
            historyCli(['pin', String(entry.hash), entry.pinned ? '0' : '1']);
            refresh();
        });
        addItem('删除', () => {
            historyCli(['remove', String(entry.hash)]);
            refresh();
        });
        menu.show_all();
        menu.popup_at_pointer(event);
        return true;
    });
    return button;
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

// 读 cursor.json：光标位置、左侧文字宽度、焦点与当前方案。文件变动时更新状态
// 并当作「用户在打字」，用来消除空闲淡出。
function watchCursor() {
    try {
        const file = Gio.File.new_for_path(CURSOR_PATH);
        const info = file.query_info(
            'time::modified', Gio.FileQueryInfoFlags.NONE, null);
        const mtime = info.get_attribute_uint64('time::modified');
        if (mtime && mtime !== lastCursorMtime) {
            lastCursorMtime = mtime;
            const state_ = readJson(CURSOR_PATH);
            if (state_) {
                cursorState = state_;
                // 只有在输入框里才显示：IBus 对任何窗口焦点都会 focus_in，GTK 的
                // 非文本窗口也会报一个 0×0 的光标；真正的文本行会带行高（h>0）。
                inputFocused = state_.focused === true &&
                    state_.has_cursor === true &&
                    Number(state_.h) > 0;
                if (state_.scheme)
                    currentScheme = String(state_.scheme);
                noteActivity();
            }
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

    // 每秒处理空闲淡出、配置轮询和「是否在打字」。
    GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, 1, () => {
        pollConfig();
        watchCursor();
        applyVisibility();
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
