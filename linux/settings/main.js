// SPDX-License-Identifier: GPL-3.0-only
//
// CyIME-linux settings panel (GJS + GTK3).
// Visual and menu structure intentionally follow CyIME Windows settings.
// The stylesheet lives in style.css next to this file.

import Gdk from 'gi://Gdk?version=3.0';
import GdkPixbuf from 'gi://GdkPixbuf?version=2.0';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Gtk from 'gi://Gtk?version=3.0';

const APP_ID = 'org.cyimelinux.Settings';
const CONFIG_DIR = GLib.build_filenamev([GLib.get_user_config_dir(), 'cyime-linux']);
const CONFIG_PATH = GLib.build_filenamev([CONFIG_DIR, 'config.json']);
const SCRIPT_PATH = GLib.filename_from_uri(import.meta.url)[0];
const BASE_DIR = GLib.path_get_dirname(SCRIPT_PATH);
const ICON_DIR = GLib.build_filenamev([BASE_DIR, 'icons']);

// Must run before any Gtk.Application exists. Gtk.Application creates a hidden
// group-leader window whose WM_CLASS is taken from the program name at that
// moment; if this is set later (as it used to be, inside buildWindow), that
// leader keeps advertising "gjs" and Mint's taskbar matches it instead of the
// real window, showing a blank placeholder instead of our icon.
GLib.set_prgname('cyime-linux-settings');
GLib.set_application_name('CyIME 设置');
// Same reason: the default icon is what the group leader and any un-mapped
// helper window inherit.
try {
    Gtk.Window.set_default_icon_list([16, 24, 32, 48, 64, 128].map((size) =>
        GdkPixbuf.Pixbuf.new_from_file(
            GLib.build_filenamev([ICON_DIR, `logo-${size}.png`]))));
} catch (error) {
    logError(error);
}
// The settings tree is <datadir>/cyime-linux/settings, so the helper scripts
// installed alongside it resolve as <datadir>/cyime-linux/scripts.
const SETTINGS_DIR = BASE_DIR;
const DATA_HOME = GLib.build_filenamev([GLib.get_user_data_dir(), 'cyime-linux']);
const STYLE_PATH = GLib.build_filenamev([BASE_DIR, 'style.css']);

const DEFAULT_CONFIG = {
    version: 1,
    engine: {
        schema: 'luna_pinyin',
        ascii_mode: false,
        chinese_punctuation: true,
        // These two have to be listed even though older config files lack them:
        // the panel reads straight from the merged object, so a missing key made
        // Boolean(undefined) render the switch as off while the engine was running
        // with its own default (true) — the switch disagreed with reality.
        // Keep these in sync with AppConfig in linux/engine/src/config.h.
        full_shape: false,
        paired_punctuation: true,
        numpad_t9: false,
        // 中文输出（语言与输入方案页）。都是 Rime option，改开关即时生效；
        // 当前方案没有对应 simplifier/filter 时设了也无害。
        traditional: false,
        symbol_names: false,
        emoji: false,
        greek_letters: false,
        date_time_candidates: true,
        v_mode: true,
    },
    candidate: {
        font_size: 18,
        show_preedit: true,
        // 注释三态：auto（按宽度）/ show / hide。show_comment 是旧字段，
        // 保留给老配置读，新逻辑用 comment_mode。
        comment_mode: 'hide',
        show_comment: false,
        comment_content: 'pinyin',
        comment_position: 'below',
        background: '#e8e8ea',
        selected_background: '#ffffff',
        text_color: '#202020',
        show_created_badge: false,
        // 候选排列：horizontal / auto / vertical。与 Windows 的三个取值一致。
        candidate_layout: 'auto',
        candidate_max_width: 240,
        page_size: 5,
        show_action_hint: true,
    },
    appearance: {
        mode: 'light',
        preset: 'pure_black',
        accent: '#454545',
    },
    // 悬浮工具栏（桌面常驻浮动条），字段对齐 Windows「悬浮工具栏」页。
    // 位置/停靠是运行时状态，由工具栏自己存在 toolbar-state.json，不在配置里。
    toolbar: {
        enabled: false,
        dock: true,
        locked: false,
        bottom_bar: false,
        avoid_input: true,
        opacity: 0.85,
        idle_fade_seconds: 10,
        clipboard_mode: 'cyime',
        // 工具栏收起/展开（Windows 的 ‹ / ⋯ 按钮），由工具栏自己改，面板只兜底。
        expanded: true,
    },
    backup: {
        include_personal: true,
    },
};

// Names and order mirror the Windows settings sidebar.
const NAV_ITEMS = [
    { id: 'home', label: '设置首页', icon: 'home' },
    { id: 'keyboard', label: '键盘与输入', icon: 'keyboard' },
    { id: 'compat', label: '系统与游戏兼容', icon: 'compatibility' },
    { id: 'theme', label: '主题与定制', icon: 'theme' },
    { id: 'layout', label: '布局与显示', icon: 'layout' },
    { id: 'toolbar', label: '悬浮工具栏', icon: 'toolbar' },
    { id: 'language', label: '语言与输入方案', icon: 'languages' },
    { id: 'dictionary', label: '词库管理', icon: 'dictionary' },
    { id: 'smart', label: '智能联想', icon: 'prediction' },
    { id: 'models', label: '模型管理', icon: 'models' },
    { id: 'speech', label: '语音转文本', icon: 'speech' },
    { id: 'devices', label: '手机与电脑互联', icon: 'devices' },
    { id: 'clipboard', label: '剪贴板', icon: 'clipboard' },
    { id: 'backup', label: '备份与恢复', icon: 'backup' },
    { id: 'extensions', label: '扩展与插件', icon: 'plugins' },
    { id: 'about', label: '关于 CyIME', icon: 'about' },
];

// Windows exposes a fixed set of color schemes. Values are the accent and
// preview surfaces used by the Linux settings panel; keep names identical.
const PRESETS = [
    {
        id: 'pure_black', name: '黑白',
        light: { surface: '#e8e8ea', card: '#ffffff', inset: '#d4d4d8', text: '#202020', muted: '#707070', line: '#cdcdcd', selected: '#d4d4d8', accent: '#454545' },
        dark: { surface: '#000000', card: '#1c1c1e', inset: '#29292b', text: '#ffffff', muted: '#999999', line: '#353535', selected: '#29292b', accent: '#e0e0e0' },
    },
    {
        id: 'sakura_pink', name: '樱花粉黛',
        light: { surface: '#ffdce0', card: '#fffafb', inset: '#f9bdc5', text: '#3e1820', muted: '#8b666c', line: '#deccce', selected: '#f9bdc5', accent: '#8b173b' },
        dark: { surface: '#250b10', card: '#4b2d31', inset: '#3b191f', text: '#fcebed', muted: '#a69194', line: '#372a2c', selected: '#3b191f', accent: '#ffbdc6' },
    },
    {
        id: 'mint_green', name: '薄荷浅绿',
        light: { surface: '#d3f0d2', card: '#f6fef6', inset: '#b4dcb3', text: '#112e12', muted: '#5e7b5e', line: '#c9d5c9', selected: '#b4dcb3', accent: '#015e11' },
        dark: { surface: '#071a07', card: '#283d28', inset: '#132c13', text: '#e9f4e9', muted: '#8e9c8e', line: '#283128', selected: '#132c13', accent: '#98e898' },
    },
    {
        id: 'cream_beige', name: '奶油米白',
        light: { surface: '#f7e1d9', card: '#fffbf9', inset: '#e6c8bd', text: '#34211a', muted: '#826d66', line: '#d8cfcc', selected: '#e6c8bd', accent: '#62453b' },
        dark: { surface: '#1e110c', card: '#42332d', inset: '#32201a', text: '#f6eeeb', muted: '#9f9591', line: '#332c2a', selected: '#32201a', accent: '#ebc8bc' },
    },
    {
        id: 'olivcelso_desert', name: '大漠流金',
        light: { surface: '#f4ecdd', card: '#fffdfa', inset: '#e0d5bc', text: '#271e0a', muted: '#79705e', line: '#d7d0c3', selected: '#e0d5bc', accent: '#624800' },
        dark: { surface: '#130d03', card: '#373125', inset: '#271f10', text: '#f3f0e9', muted: '#99958d', line: '#322d22', selected: '#271f10', accent: '#f5cb70' },
    },
    {
        id: 'sunset_gradient', name: '落日余晖',
        light: { surface: '#fbe8e2', card: '#fffdfc', inset: '#eccfc6', text: '#2e1913', muted: '#806b65', line: '#decdc8', selected: '#eccfc6', accent: '#882700' },
        dark: { surface: '#180a07', card: '#3c2e2a', inset: '#2c1c17', text: '#f7eeeb', muted: '#9d928f', line: '#372a27', selected: '#2c1c17', accent: '#ffc0ad' },
    },
    {
        id: 'aurora_gradient', name: '极光青蓝',
        light: { surface: '#ddf2f0', card: '#f9fffe', inset: '#bddeda', text: '#072523', muted: '#5c7775', line: '#c3d5d3', selected: '#bddeda', accent: '#005955' },
        dark: { surface: '#021210', card: '#253534', inset: '#0f2523', text: '#e9f2f1', muted: '#8c9897', line: '#223130', selected: '#0f2523', accent: '#60eae1' },
    },
    {
        id: 'system', name: '跟随系统强调色',
        light: { surface: '#f3f3f3', card: '#ffffff', inset: '#e5e5e5', text: '#1f1f1f', muted: '#6b6b6b', line: '#d6d6d6', selected: '#e5e5e5', accent: '#0067c0' },
        dark: { surface: '#202020', card: '#2d2d2d', inset: '#383838', text: '#ffffff', muted: '#b8b8b8', line: '#3a3a3a', selected: '#383838', accent: '#4c9fef' },
    },
    {
        id: 'lavender', name: '薰衣草紫',
        light: { surface: '#eee8f4', card: '#fffbff', inset: '#e8def8', text: '#25212c', muted: '#75707c', line: '#dadce0', selected: '#e8def8', accent: '#8f73e2' },
        dark: { surface: '#211e28', card: '#38333f', inset: '#5c5a71', text: '#f0eaf5', muted: '#9d98a3', line: '#3c4043', selected: '#5c5a71', accent: '#d0bcff' },
    },
    {
        id: 'blue', name: '柔和蓝',
        light: { surface: '#eaeef5', card: '#ffffff', inset: '#dce6fa', text: '#20242c', muted: '#70747c', line: '#d4dbe7', selected: '#dce6fa', accent: '#42639c' },
        dark: { surface: '#191c22', card: '#2e323a', inset: '#495a7d', text: '#e9edf5', muted: '#9599a0', line: '#454c5b', selected: '#495a7d', accent: '#b4cafa' },
    },
    {
        id: 'purple_gray', name: '紫灰',
        light: { surface: '#f7f4fa', card: '#ffffff', inset: '#eee8f4', text: '#25212c', muted: '#746b80', line: '#e5ddea', selected: '#e8def8', accent: '#8f73e2' },
        dark: { surface: '#211e27', card: '#2c2833', inset: '#39333f', text: '#f0eaf5', muted: '#ada3b9', line: '#403a49', selected: '#59576d', accent: '#d0bcff' },
    },
];
// Exact order from CyIME Windows Theme.Accents (the ComboBox scrolls to the
// active item, so this order is observable when the dropdown is opened).
const PRESET_ORDER = ['lavender', 'blue', 'pure_black', 'sakura_pink',
    'mint_green', 'cream_beige', 'olivcelso_desert', 'sunset_gradient',
    'aurora_gradient', 'system', 'purple_gray'];
PRESETS.sort((a, b) => PRESET_ORDER.indexOf(a.id) - PRESET_ORDER.indexOf(b.id));

function findPreset(id) {
    return PRESETS.find(preset => preset.id === id) || PRESETS[0];
}
function isDarkMode(config) {
    if (!config)
        return false;
    if (config.appearance.mode === 'dark')
        return true;
    if (config.appearance.mode !== 'system')
        return false;
    const settings = Gtk.Settings.get_default();
    return Boolean(settings && settings.gtk_application_prefer_dark_theme);
}

function activePalette(config) {
    const preset = findPreset(config.appearance.preset);
    return isDarkMode(config) ? preset.dark : preset.light;
}

function syncAppearance(config) {
    const palette = activePalette(config);
    config.appearance.accent = palette.accent;
    config.candidate.background = palette.surface;
    config.candidate.selected_background = palette.card;
    config.candidate.text_color = palette.text;
}

function mergeConfig(base, incoming) {
    if (!incoming || typeof incoming !== 'object')
        return base;
    for (const key of Object.keys(base)) {
        if (!(key in incoming))
            continue;
        if (base[key] && typeof base[key] === 'object' && !Array.isArray(base[key]))
            mergeConfig(base[key], incoming[key]);
        else if (typeof base[key] === typeof incoming[key])
            base[key] = incoming[key];
    }
    return base;
}

function loadConfig() {
    const config = JSON.parse(JSON.stringify(DEFAULT_CONFIG));
    try {
        const file = Gio.File.new_for_path(CONFIG_PATH);
        const [, contents] = file.load_contents(null);
        mergeConfig(config, JSON.parse(new TextDecoder().decode(contents)));
    } catch (error) {
        // Missing or malformed config: use defaults.
    }

    config.candidate.font_size = Math.max(10, Math.min(40, Number(config.candidate.font_size) || 18));
    if (!['light', 'dark', 'system'].includes(config.appearance.mode))
        config.appearance.mode = 'light';
    if (!PRESETS.some(preset => preset.id === config.appearance.preset))
        config.appearance.preset = 'pure_black';
    syncAppearance(config);
    return config;
}

let lastSaveError = null;
// Status-bar wording; a failed config write and a failed install are different
// problems and should not both read "settings failed to save".
let lastErrorTitle = '设置保存失败';

// 面板保存时工具栏可能刚改过同一份 config.json（例如在工具栏上切了中/英）。
// 直接写内存里的整份配置会把那些改动覆盖回旧值。这里做三路合并：以面板上次
// 读到/写出的内容为基线，只把面板真正改过的字段写回去，其余保留磁盘当前值。
let baselineConfig = null;

function cloneJson(value) {
    return JSON.parse(JSON.stringify(value));
}

function isPlainObject(value) {
    return !!value && typeof value === 'object' && !Array.isArray(value);
}

function threeWayMerge(base, mine, theirs) {
    if (!isPlainObject(mine) || !isPlainObject(theirs))
        return JSON.stringify(mine) === JSON.stringify(base) ? theirs : mine;
    const result = {};
    const keys = new Set([
        ...Object.keys(base || {}), ...Object.keys(mine), ...Object.keys(theirs),
    ]);
    for (const key of keys) {
        const baseVal = base ? base[key] : undefined;
        if (isPlainObject(mine[key]) && isPlainObject(theirs[key]) &&
            (isPlainObject(baseVal) || baseVal === undefined)) {
            result[key] = threeWayMerge(baseVal, mine[key], theirs[key]);
        } else if (JSON.stringify(mine[key]) === JSON.stringify(baseVal)) {
            // 面板没动这个字段：用磁盘上的当前值。
            result[key] = key in theirs ? theirs[key] : mine[key];
        } else {
            result[key] = mine[key];
        }
    }
    return result;
}

function saveConfig(config) {
    try {
        GLib.mkdir_with_parents(CONFIG_DIR, 0o700);
        let merged = config;
        try {
            const diskFile = Gio.File.new_for_path(CONFIG_PATH);
            const [, contents] = diskFile.load_contents(null);
            const disk = JSON.parse(new TextDecoder().decode(contents));
            if (isPlainObject(disk) && baselineConfig) {
                merged = threeWayMerge(baselineConfig, config, disk);
                // 把合并结果同步回内存，下一次保存的基线才不会把磁盘上的
                // 外来改动当成「我改的」再写一遍。
                for (const key of Object.keys(merged))
                    config[key] = merged[key];
                baselineConfig = cloneJson(merged);
            }
        } catch (error) {
            // 磁盘上没有/读不了配置文件时按面板内容写。
        }
        const text = JSON.stringify(merged, null, 2) + '\n';
        const file = Gio.File.new_for_path(CONFIG_PATH);
        file.replace_contents(
            new TextEncoder().encode(text),
            null,
            false,
            Gio.FileCreateFlags.REPLACE_DESTINATION,
            null);
        file.set_attribute_uint32('unix::mode', 0o600, Gio.FileQueryInfoFlags.NONE, null);
        lastSaveError = null;
        return true;
    } catch (error) {
        // The engine also watches this file, so a silent failure means "my
        // change did nothing" with no explanation. Keep the message for the
        // status bar and still log it.
        lastSaveError = error.message || String(error);
        lastErrorTitle = '设置保存失败';
        logError(error);
        return false;
    }
}

// Runs the engine with the given CLI arguments and returns stdout, or null.
// The engine owns all Rime knowledge, so the panel never parses Rime configs
// itself.
function runEngine(args, timeout = 30000) {
    const engine = GLib.getenv('CYIME_ENGINE') || 'cyime-linux-engine';
    try {
        const [, stdout] = GLib.spawn_sync(
            null,
            [engine, ...args],
            null,
            GLib.SpawnFlags.SEARCH_PATH,
            null);
        return stdout || null;
    } catch (error) {
        logError(error);
        return null;
    }
}

function parseEngineJson(stdout) {
    if (!stdout)
        return null;
    try {
        return JSON.parse(new TextDecoder().decode(stdout));
    } catch (error) {
        logError(error);
        return null;
    }
}

// 异步跑引擎 CLI，用于耗时几秒到十几秒的部署（词库应用）。回调
// (ok, stdout, stderr)；引擎退出码非 0 视为失败。
function runEngineAsync(args, callback) {
    const engine = GLib.getenv('CYIME_ENGINE') || 'cyime-linux-engine';
    try {
        const proc = Gio.Subprocess.new(
            [engine, ...args],
            Gio.SubprocessFlags.STDOUT_PIPE | Gio.SubprocessFlags.STDERR_PIPE);
        proc.communicate_utf8_async(null, null, (p, res) => {
            let ok = false;
            let stdout = '';
            let stderr = '';
            try {
                [, stdout, stderr] = p.communicate_utf8_finish(res);
                ok = p.get_exit_status() === 0;
            } catch (error) {
                stderr = String(error);
            }
            callback(ok, stdout || '', stderr || '');
        });
    } catch (error) {
        callback(false, '', String(error));
    }
}

// Enabled scheme ids in default.yaml order. Cheap: the engine reads the file,
// it does not initialise Rime (which would block on dictionary rebuilds).
function loadEnabledOrder() {
    const ids = parseEngineJson(runEngine(['--enabled-schemas']));
    return Array.isArray(ids) ? ids : [];
}

// Only the schemes currently listed in default.yaml.
function loadSchemas() {
    const fallback = [{ id: 'luna_pinyin', name: '朙月拼音' }];
    const schemas = parseEngineJson(runEngine(['--list-schemas']));
    return Array.isArray(schemas) && schemas.length > 0 ? schemas : fallback;
}

// Every scheme found on disk, with an `enabled` flag. Includes schemes the user
// dropped into the user directory (rime-ice and friends).
function loadInstalledSchemes() {
    const list = parseEngineJson(runEngine(['--schemes']));
    return Array.isArray(list) ? list : [];
}

// Rewrites the user-level default.yaml so exactly `ids` are visible to Rime.
// Returns true on success.
function applyEnabledSchemes(ids) {
    const engine = GLib.getenv('CYIME_ENGINE') || 'cyime-linux-engine';
    try {
        const [ok] = GLib.spawn_sync(
            null,
            [engine, '--enable-schemes', ...ids],
            null,
            GLib.SpawnFlags.SEARCH_PATH,
            null);
        return ok;
    } catch (error) {
        logError(error);
        return false;
    }
}

function imageFromFile(path, size) {
    try {
        const pixbuf = GdkPixbuf.Pixbuf.new_from_file_at_scale(path, size, size, true);
        return Gtk.Image.new_from_pixbuf(pixbuf);
    } catch (error) {
        return Gtk.Image.new_from_icon_name('image-missing', Gtk.IconSize.MENU);
    }
}

const iconRegistry = [];
const switchRegistry = [];

// Small editor for a saved clipboard entry: Windows lets the user fix a typo
// before reusing the text, and the edit is saved as a new entry rather than
// rewriting history in place.
function showEditDialog(text, onSave) {
    const dialog = new Gtk.Dialog({
        title: '编辑保存的文字',
        transient_for: mainWindow,
        modal: true,
        default_width: 520,
        default_height: 320,
    });
    dialog.add_button('取消', Gtk.ResponseType.CANCEL);
    dialog.add_button('保存为新的一条', Gtk.ResponseType.OK);

    const area = dialog.get_content_area();
    area.set_spacing(8);
    area.set_margin_start(18);
    area.set_margin_end(18);
    area.set_margin_top(14);
    area.set_margin_bottom(8);

    const view = new Gtk.TextView({ wrap_mode: Gtk.WrapMode.WORD_CHAR });
    view.get_buffer().set_text(text, -1);
    const scroller = new Gtk.ScrolledWindow();
    scroller.set_policy(Gtk.PolicyType.AUTOMATIC, Gtk.PolicyType.AUTOMATIC);
    scroller.add(view);
    area.pack_start(scroller, true, true, 0);

    dialog.show_all();
    dialog.connect('response', (_dialog, response) => {
        if (response === Gtk.ResponseType.OK) {
            const buffer = view.get_buffer();
            const edited = buffer.get_text(buffer.get_start_iter(),
                                           buffer.get_end_iter(), true);
            if (edited.trim())
                onSave(edited);
        }
        dialog.destroy();
    });
}

function iconPath(name, dark = false) {
    return GLib.build_filenamev([ICON_DIR, ...(dark ? ['dark'] : []), `${name}.svg`]);
}

function iconImage(name, size = 18) {
    const dark = Boolean(currentConfig && isDarkMode(currentConfig));
    const image = imageFromFile(iconPath(name, dark), size);
    iconRegistry.push({ image, name, size });
    return image;
}

function refreshIcons() {
    if (!currentConfig)
        return;
    const dark = isDarkMode(currentConfig);
    for (const entry of iconRegistry) {
        try {
            const pixbuf = GdkPixbuf.Pixbuf.new_from_file_at_scale(
                iconPath(entry.name, dark), entry.size, entry.size, true);
            entry.image.set_from_pixbuf(pixbuf);
        } catch (error) {
            // Keep the existing icon if an asset is missing.
        }
    }
    if (searchEntry) {
        try {
            const pixbuf = GdkPixbuf.Pixbuf.new_from_file_at_scale(
                iconPath('search', dark), 18, 18, true);
            searchEntry.set_icon_from_pixbuf(Gtk.EntryIconPosition.PRIMARY, pixbuf);
        } catch (error) {
            // Keep the existing search icon.
        }
    }
}

function label(text, cssClass = null) {
    const widget = new Gtk.Label({ label: text, xalign: 0 });
    if (cssClass)
        widget.get_style_context().add_class(cssClass);
    if (cssClass && ['card-desc', 'form-desc', 'page-subtitle',
                     'about-text', 'placeholder-note'].includes(cssClass)) {
        widget.set_line_wrap(true);
        widget.set_max_width_chars(74);
        widget.set_xalign(0);
    }
    return widget;
}

function flatButton(iconName, tooltip, callback = null) {
    const button = new Gtk.Button();
    button.get_style_context().add_class('flat-button');
    button.set_relief(Gtk.ReliefStyle.NONE);
    button.set_image(iconImage(iconName, 18));
    button.set_tooltip_text(tooltip);
    button.set_can_focus(false);
    if (callback)
        button.connect('clicked', callback);
    return button;
}

function formRow(title, description, control) {
    const textBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
    textBox.pack_start(label(title, 'form-label'), false, false, 0);
    if (description)
        textBox.pack_start(label(description, 'form-desc'), false, false, 0);
    const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
    row.get_style_context().add_class('form-row');
    row.pack_start(textBox, true, true, 0);
    row.pack_end(control, false, false, 0);
    return row;
}

// 纯说明行：和 formRow 同样的标题 + 描述排版，但右侧没有控件（Windows 的
// 「按钮」「显示范围」两行就是这样）。
function formTextRow(title, description) {
    const textBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
    textBox.pack_start(label(title, 'form-label'), false, false, 0);
    if (description) {
        const hintLabel = label(description, 'form-desc');
        hintLabel.set_line_wrap(true);
        hintLabel.set_max_width_chars(74);
        textBox.pack_start(hintLabel, false, false, 0);
    }
    const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
    row.get_style_context().add_class('form-row');
    row.pack_start(textBox, true, true, 0);
    return row;
}

function formCard(rows) {
    const card = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    card.get_style_context().add_class('card-list');
    for (const row of rows)
        card.pack_start(row, false, false, 0);
    return card;
}

// Windows draws its row toggles as a 48x28 pill with an 18px knob (96 DPI), and
// GtkSwitch is a different shape entirely, so the switch is a custom EventBox
// painted with Cairo (see WindowsSwitch below).
const SWITCH_WIDTH = 48;
const SWITCH_HEIGHT = 28;
const SWITCH_KNOB = 18;
// Knob travel time. Windows uses a short linear slide; 150 ms with an ease-out
// curve feels the same and never lets the toggle lag behind a fast double click.
const SWITCH_ANIM_MS = 150;

class WindowsSwitch {
    // Painted with Cairo so the knob position is exact at every scale factor
    // (a Gtk.Box child would snap the knob to whole-pixel layout positions).
    constructor(active, onChange) {
        this.active = Boolean(active);
        this.onChange = onChange;
        this.width = SWITCH_WIDTH;
        this.height = SWITCH_HEIGHT;
        this.knob = SWITCH_KNOB;
        // 0 = fully off, 1 = fully on. Interpolated over SWITCH_ANIM_MS so the
        // knob slides instead of jumping; this is what `active` used to drive
        // directly.
        this.progress = this.active ? 1 : 0;
        this.animSource = 0;
        this.palette = {
            trackOff: '#d4d4d8', trackOn: '#454545',
            borderOff: '#cdcdcd', borderOn: '#454545',
            knobOff: '#707070', knobOn: '#e8e8ea',
        };

        this.widget = new Gtk.EventBox();
        this.widget.get_style_context().add_class('win-switch');
        this.widget.set_size_request(this.width, this.height);
        this.widget.set_valign(Gtk.Align.CENTER);
        this.widget.set_can_focus(false);
        this.widget.set_events(Gdk.EventMask.BUTTON_PRESS_MASK);
        this.widget.connect('draw', (_widget, cr) => {
            this.draw(cr);
            return false;
        });
        this.widget.connect('button-press-event', () => {
            this.setActive(!this.active, true);
            return true;
        });
    }

    // Ease-out cubic: fast at the start, settling at the end. Matches the feel of
    // the Windows toggle without adding a dependency on a animation library.
    static ease(t) {
        const inv = 1 - t;
        return 1 - inv * inv * inv;
    }

    // Drives `progress` from its current value to the target over
    // SWITCH_ANIM_MS, redrawing each frame.
    animateTo(target) {
        if (this.animSource !== 0) {
            GLib.source_remove(this.animSource);
            this.animSource = 0;
        }
        const from = this.progress;
        if (Math.abs(from - target) < 0.001) {
            this.progress = target;
            this.widget.queue_draw();
            return;
        }
        const startedAt = GLib.get_monotonic_time();
        this.animSource = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 16, () => {
            const elapsedMs = (GLib.get_monotonic_time() - startedAt) / 1000;
            const t = Math.min(1, elapsedMs / SWITCH_ANIM_MS);
            this.progress = from + (target - from) * WindowsSwitch.ease(t);
            this.widget.queue_draw();
            if (t >= 1) {
                this.progress = target;
                this.animSource = 0;
                return GLib.SOURCE_REMOVE;
            }
            return GLib.SOURCE_CONTINUE;
        });
    }

    draw(cr) {
        const w = this.widget.get_allocated_width();
        const h = this.widget.get_allocated_height();
        const radius = h / 2;
        const pad = Math.max(1, Math.round((h - this.knob) / 2));
        const knob = this.knob;
        const p = this.progress;

        cr.save();
        cr.setLineWidth(1);
        // track: blend off -> on colours by progress so the fill darkens as the
        // knob travels, instead of switching colour in one frame.
        this.roundRect(cr, 0.5, 0.5, w - 1, h - 1, radius);
        const [tr, tg, tb] = this.blend(this.palette.trackOff, this.palette.trackOn, p);
        cr.setSourceRGB(tr, tg, tb);
        cr.fillPreserve();
        const [br, bg, bb] = this.blend(this.palette.borderOff, this.palette.borderOn, p);
        cr.setSourceRGB(br, bg, bb);
        cr.stroke();
        // knob
        const [kr, kg, kb] = this.blend(this.palette.knobOff, this.palette.knobOn, p);
        cr.setSourceRGB(kr, kg, kb);
        const offX = pad + knob / 2;
        const onX = w - pad - knob / 2;
        const cx = offX + (onX - offX) * p;
        cr.arc(cx, h / 2, knob / 2, 0, 2 * Math.PI);
        cr.fill();
        cr.restore();
    }

    // Linear RGB blend between two #rrggbb colours, t in [0,1].
    blend(fromHex, toHex, t) {
        const [fr, fg, fb] = this.rgb(fromHex);
        const [tr, tg, tb] = this.rgb(toHex);
        return [
            fr + (tr - fr) * t,
            fg + (tg - fg) * t,
            fb + (tb - fb) * t,
        ];
    }

    roundRect(cr, x, y, w, h, r) {
        cr.newSubPath();
        cr.arc(x + w - r, y + r, r, -Math.PI / 2, 0);
        cr.arc(x + w - r, y + h - r, r, 0, Math.PI / 2);
        cr.arc(x + r, y + h - r, r, Math.PI / 2, Math.PI);
        cr.arc(x + r, y + r, r, Math.PI, 1.5 * Math.PI);
        cr.closePath();
    }

    rgb(hex) {
        const value = hex.replace('#', '');
        return [
            parseInt(value.slice(0, 2), 16) / 255,
            parseInt(value.slice(2, 4), 16) / 255,
            parseInt(value.slice(4, 6), 16) / 255,
        ];
    }

    setPalette(colors) {
        Object.assign(this.palette, colors);
        this.widget.queue_draw();
    }

    setActive(active, notify) {
        this.active = Boolean(active);
        // Slide the knob; queue_draw() alone made the switch snap in one frame.
        this.animateTo(this.active ? 1 : 0);
        if (notify && this.onChange)
            this.onChange(this.active);
    }

    getWidget() {
        return this.widget;
    }
}

function makeSwitch(active, onChange) {
    const control = new WindowsSwitch(active, onChange);
    switchRegistry.push(control);
    return control.getWidget();
}

function makeCheck(active, onChange) {
    const widget = new Gtk.CheckButton({ active, valign: Gtk.Align.CENTER });
    widget.connect('toggled', () => onChange(widget.get_active()));
    return widget;
}

function makeCombo(items, activeId, onChange) {
    const combo = new Gtk.ComboBoxText();
    combo.set_size_request(136, 24);
    combo.set_valign(Gtk.Align.CENTER);
    combo.set_hexpand(false);
    combo.get_style_context().add_class('combo');
    for (const [id, text] of items)
        combo.append(id, text);
    if (items.some(([id]) => id === activeId))
        combo.set_active_id(activeId);
    else
        combo.set_active(0);
    combo.connect('changed', () => {
        const id = combo.get_active_id();
        if (id)
            onChange(id);
    });
    return combo;
}

function makeSpinRange(value, lower, upper, onChange) {
    const adjustment = new Gtk.Adjustment({
        lower,
        upper,
        step_increment: 1,
        page_increment: 10,
        value,
    });
    const spin = new Gtk.SpinButton({
        adjustment,
        digits: 0,
        numeric: true,
        valign: Gtk.Align.CENTER,
    });
    spin.set_size_request(96, 24);
    spin.get_style_context().add_class('combo');
    spin.connect('value-changed', () => onChange(spin.get_value_as_int()));
    return spin;
}

// 「候选注释」在 Windows 是三态（自动/显示/隐藏），但引擎只认布尔。
// 老配置里只有 show_comment，读不到 comment_mode 时按它推断，避免升级后
// 开关看起来被重置。
function commentMode(config) {
    const mode = config.candidate.comment_mode;
    if (mode === 'auto' || mode === 'show' || mode === 'hide')
        return mode;
    return config.candidate.show_comment ? 'show' : 'hide';
}

// 旧版本的 candidate_layout 曾是「横排/自动换行」的二选一，取值是
// horizontal / wrap；新版本对齐 Windows 后改成 horizontal / auto / vertical。
// 这里做一次映射，免得老配置里的 "wrap" 落到未知值、被显示成默认。
function candidateLayout(config) {
    const v = config.candidate.candidate_layout;
    if (v === 'wrap')
        return 'auto';
    if (v === 'vertical' || v === 'horizontal' || v === 'auto')
        return v;
    return 'auto';
}

function makeSpin(value, onChange) {
    const adjustment = new Gtk.Adjustment({
        lower: 10,
        upper: 40,
        step_increment: 1,
        page_increment: 5,
        value,
    });
    const spin = new Gtk.SpinButton({
        adjustment,
        digits: 0,
        numeric: true,
        valign: Gtk.Align.CENTER,
    });
    spin.set_hexpand(false);
    spin.get_style_context().add_class('spin');
    spin.connect('value-changed', () => onChange(Math.round(spin.get_value())));
    return spin;
}

function makeCard(rows, selectPage, rowMap) {
    const list = new Gtk.ListBox({ selection_mode: Gtk.SelectionMode.NONE });
    list.get_style_context().add_class('card-list');
    for (const spec of rows) {
        const row = new Gtk.ListBoxRow();
        row.get_style_context().add_class('card-row');
        const content = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
        const text = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        text.pack_start(label(spec.title, 'card-title'), false, false, 0);
        if (spec.description)
            text.pack_start(label(spec.description, 'card-desc'), false, false, 0);
        content.pack_start(text, true, true, 0);
        if (spec.target)
            content.pack_end(iconImage('chevron-right', 14), false, false, 0);
        row.add(content);
        rowMap.set(row, spec.target || null);
        list.add(row);
    }
    list.connect('row-activated', (_box, row) => {
        const target = rowMap.get(row);
        if (target)
            selectPage(target);
    });
    return list;
}

function makePage(titleText, subtitleText) {
    const page = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    page.get_style_context().add_class('content');
    page.pack_start(label(titleText, 'page-title'), false, false, 0);
    page.pack_start(label(subtitleText || '', 'page-subtitle'), false, false, 0);
    return page;
}

function addSection(page, titleText, cards) {
    page.pack_start(label(titleText, 'section-title'), false, false, 0);
    for (const card of cards)
        page.pack_start(card, false, false, 0);
}

function placeholderPage(titleText, subtitleText, note) {
    const page = makePage(titleText, subtitleText);
    const box = label(note, 'placeholder-note');
    box.set_line_wrap(true);
    page.pack_start(box, false, false, 0);
    return page;
}

const app = new Gtk.Application({
    application_id: APP_ID,
    flags: Gio.ApplicationFlags.FLAGS_NONE,
});

let mainWindow = null;
let themeProvider = null;
let previewWidgets = null;
let currentConfig = null;
let currentSelectPage = null;
let searchEntry = null;
let navFocusWidget = null;
let saveStateHook = null;

function refreshPreview() {
    if (!previewWidgets)
        return;
    previewWidgets.card.get_style_context().add_class('preview-card');
}

// 候选外观预览，主题页与布局页共用一份。
//
// 会跟着三件事变：候选排列（横排/竖排/自动换行）、候选字号、每页候选数。
// 之前只有主题页有预览，而且内容是写死的五个标签——改了排列或字号看不出
// 任何变化，预览等于装饰。这里按 config 现场重建，改完设置调
// rebuildPreview() 就能看到效果。
const PREVIEW_WORDS = ['测试', '侧视', '侧室', '策士', '测', '册', '厕'];

// 预览里的候选注释。真机上的注释来自方案的 spelling_hints，这里用固定的
// 拼音串模拟，重点是让用户看到「有注释 / 没注释」「注释在下面 / 在右边」
// 「字号多大」的差别，不需要和真实编码一致。
const PREVIEW_COMMENTS = ['ce shi', 'ce shi', 'ce shi', 'ce shi', 'ce', 'ce', 'ce'];

// 建一个常驻的预览容器。内容由 fillPreview() 原地填充，而不是每次重建整个
// 控件——重建后若用 pack_start 塞回父容器，会跑到页面最下面去。
function buildPreview(config) {
    const card = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    card.get_style_context().add_class('preview-card');
    previewWidgets = { card, body: null };
    fillPreview(config);
    return card;
}

function fillPreview(config) {
    if (!previewWidgets)
        return;
    const card = previewWidgets.card;

    // 清掉旧内容（preedit + bar），保留 card 自身。
    let child = card.get_children()[0];
    while (child) {
        const next = card.get_children()[1];
        card.remove(child);
        child = next;
    }

    card.pack_start(label('ce shi', 'preview-preedit'), false, false, 0);

    const vertical = config.candidate.candidate_layout === 'vertical';
    const pageSize = Math.max(1, Math.min(9, config.candidate.page_size || 5));
    const fontSize = Math.max(12, Math.min(24, config.candidate.font_size || 18));
    // 「候选注释」三态：hide 不画；auto/show 都画（auto 在真机上按宽度收缩，
    // 预览里没有宽度压力，按显示处理）。
    const showComment = commentMode(config) !== 'hide';
    const commentBelow = (config.candidate.comment_position || 'below') === 'below';
    // 注释字号比候选小一档、颜色更浅，与 Windows 的观感一致。
    const commentSize = Math.max(9, fontSize - 5);

    const bar = new Gtk.Box({
        orientation: vertical ? Gtk.Orientation.VERTICAL : Gtk.Orientation.HORIZONTAL,
        spacing: 0,
    });
    bar.get_style_context().add_class('preview-bar');
    // 竖排时条本身要占满宽度，否则子格子撑开了也没用。
    if (vertical)
        bar.set_hexpand(true);

    for (let i = 0; i < pageSize; i++) {
        const text = PREVIEW_WORDS[i % PREVIEW_WORDS.length];
        const comment = PREVIEW_COMMENTS[i % PREVIEW_COMMENTS.length];

        // 每个候选是一个格子；注释在下面时纵向排，在右边时横向排。
        const cell = new Gtk.Box({
            orientation: commentBelow ? Gtk.Orientation.VERTICAL : Gtk.Orientation.HORIZONTAL,
            spacing: commentBelow ? 1 : 4,
        });
        cell.get_style_context().add_class('preview-candidate');
        cell.set_valign(Gtk.Align.CENTER);
        // 竖排时每个格子撑满整条，文字才能靠左对齐。
        if (vertical)
            cell.set_hexpand(true);

        const word = label(`${i + 1} ${text}`, 'preview-word');
        // 竖排时整行左对齐（像真机的竖排候选条），横排时字居中。
        word.set_xalign(vertical ? 0 : (commentBelow ? 0.5 : 0));
        if (vertical)
            word.set_hexpand(true);
        cell.pack_start(word, false, false, 0);

        if (showComment) {
            const note = label(comment, 'preview-comment');
            note.set_xalign(vertical ? 0 : (commentBelow ? 0.5 : 0));
            if (vertical)
                note.set_hexpand(true);
            cell.pack_start(note, false, false, 0);
        }

        // 字号跟着配置走，用内联样式覆盖 CSS 里的默认值。
        // GJS 没有 Buffer，load_from_data 直接收字符串。
        const provider = new Gtk.CssProvider();
        provider.load_from_data(
            `.preview-word{font-size:${fontSize}px;}`
            + `.preview-comment{font-size:${commentSize}px;}`);
        cell.get_style_context().add_provider(
            provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION + 1);

        if (i === 0)
            cell.get_style_context().add_class('selected');
        bar.pack_start(cell, false, false, 0);
    }
    if (!vertical) {
        bar.pack_end(label('‹  ›', 'preview-arrow'), false, false, 0);
    }

    card.pack_start(bar, false, false, 0);
    card.show_all();
}

// 配置变化后原地刷新预览。只换内容、不换容器，位置不会跑。
function rebuildPreview() {
    if (!currentConfig)
        return;
    fillPreview(currentConfig);
}

function themeCss(config) {
    const preset = findPreset(config.appearance.preset);
    const darkMode = isDarkMode(config);
    const palette = darkMode ? preset.dark : preset.light;
    const bg = palette.surface;
    const side = palette.surface;
    const card = palette.card;
    const bar = palette.surface;
    const navSelected = palette.selected;
    const selected = palette.card;
    const text = palette.text;
    const muted = palette.muted;
    const line = palette.line;
    const hover = palette.inset;

    return `
window { background-color: transparent; color: ${text}; }
.app-root { background-color: transparent; }
.sidebar { background-color: ${side}; }
.content-scroll { background-color: ${bg}; color: ${text}; }
headerbar.cyime-header,
.cyime-header {
  background-color: ${side};
  background-image: none;
  border-bottom: 1px solid ${line};
  box-shadow: none;
  min-height: 30px;
  padding: 0 8px;
  /* The headerbar reaches the window's top edge, so it carries the top
   * corners. Relying on the decoration node alone is not enough: GTK3 does
   * not clip window contents to that radius. */
  border-top-left-radius: 10px;
  border-top-right-radius: 10px;
}
.cyime-header .cyime-header-label {
  color: ${text};
  font-size: 12px;
  padding-left: 2px;
}
.cyime-header button {
  background-color: transparent;
  background-image: none;
  border: none;
  box-shadow: none;
  color: ${text};
  min-width: 24px;
  min-height: 24px;
  padding: 2px;
}
.cyime-header button:hover {
  background-color: ${hover};
}
.sidebar { background-color: ${side}; border-right-color: ${line}; }
.nav-row:hover { background-color: ${hover}; }
.nav-row:selected { background-color: ${navSelected}; }
.nav-indicator.active { background-color: ${text}; }
.nav-label { color: ${text}; }
.brand-title, .page-title, .card-title, .form-label { color: ${text}; }
.brand-subtitle, .page-subtitle, .card-desc, .form-desc, .sidebar-status, .sidebar-status-text, .about-note { color: ${muted}; }
.card-list, .preview-card, .placeholder-note { background-color: ${card}; }
.card-row, .form-row, .sidebar-status { border-top-color: ${line}; }
.card-row:hover { background-color: ${darkMode ? '#333333' : '#fafafa'}; }
.chevron { color: ${muted}; }
.preview-caption, .preview-preedit { color: ${muted}; }
.preview-bar { background-color: ${bar}; }
.preview-candidate { color: ${text}; }
.preview-candidate.selected { background-color: ${selected}; color: ${text}; }
.preview-arrow { color: ${muted}; }
entry, entry:focus { background-color: ${navSelected}; color: ${text}; }
.test-field { background-color: ${palette.inset}; border: 1px solid ${line}; }
.test-field textview, .test-field textview text { color: ${text}; }
.test-rule { background-color: ${line}; }
.search-entry entry, .search-entry entry:focus { background-color: transparent; color: ${text}; }
.flat-button { color: ${text}; }
.flat-button:hover { background-color: ${navSelected}; }
.combo, .spin { background-color: ${navSelected}; color: ${text}; border: 1px solid ${palette.line}; }

/* Combo popups (and other menus) are separate toplevels. */
menu,
.menu,
popover.background,
popover.background list,
combobox window.popup,
combobox window.popup list {
  background-color: ${card};
  color: ${text};
  border: 1px solid ${line};
  border-radius: 8px;
}

menu menuitem,
.menu menuitem,
combobox window.popup menuitem {
  color: ${text};
  padding: 5px 10px;
  border-radius: 6px;
}

menu menuitem:hover,
.menu menuitem:hover,
combobox window.popup menuitem:hover {
  background-color: ${navSelected};
  color: ${text};
}

menu menuitem:disabled,
combobox window.popup menuitem:disabled {
  color: ${muted};
}

menu separator,
combobox window.popup separator {
  background-color: ${line};
}
scrollbar slider { background-color: ${darkMode ? 'rgba(255,255,255,0.24)' : 'rgba(0,0,0,0.22)'}; }
scrollbar slider:hover { background-color: ${darkMode ? 'rgba(255,255,255,0.38)' : 'rgba(0,0,0,0.38)'}; }
scrollbar slider:active { background-color: ${darkMode ? 'rgba(255,255,255,0.5)' : 'rgba(0,0,0,0.5)'}; }
`;
}

function refreshSwitches(config) {
    const darkMode = isDarkMode(config);
    const colors = darkMode
        ? { trackOff: '#3a3a3a', trackOn: '#e8e8ea', borderOff: '#4a4a4a', borderOn: '#e8e8ea', knobOff: '#b0b0b0', knobOn: '#1f1f1f' }
        : { trackOff: '#d4d4d8', trackOn: '#454545', borderOff: '#cdcdcd', borderOn: '#454545', knobOff: '#707070', knobOn: '#e8e8ea' };
    for (const control of switchRegistry)
        control.setPalette(colors);
}

function applyTheme(config) {
    if (!themeProvider)
        return;
    try {
        themeProvider.load_from_data(themeCss(config));
    } catch (error) {
        logError(error);
    }
    refreshPreview();
    refreshIcons();
    refreshSwitches(config);
}

function buildWindow(application, config, scheduleSave) {
    const window = new Gtk.ApplicationWindow({
        application,
        title: 'CyIME 设置',
    });
    // Logical pixels: GTK multiplies by the monitor scale factor itself, so on
    // a 2x screen this becomes 2160x1600 physical pixels.
    //
    // 1080x800 is the Windows reference size, but it does not fit every workspace:
    // at 2x scale on a 2880x1800 panel the usable work area is only 1440x852
    // logical px, and a window taller than that gets pushed up so its title bar
    // ends up above the screen (observed Y = -78). Clamp the default to the work
    // area so the panel always opens fully visible.
    {
        const screen = Gdk.Screen.get_default();
        const monitor = screen ? screen.get_primary_monitor() : 0;
        const area = screen ? screen.get_monitor_workarea(monitor)
                            : new Gdk.Rectangle({ x: 0, y: 0, width: 1080, height: 800 });
        const scale = screen ? Math.max(1, screen.get_monitor_scale_factor(monitor)) : 1;
        // Work area is in physical pixels; set_default_size takes logical ones.
        const maxWidth = Math.max(720, Math.floor(area.width / scale) - 40);
        const maxHeight = Math.max(520, Math.floor(area.height / scale) - 40);
        window.set_default_size(Math.min(1080, maxWidth), Math.min(800, maxHeight));
    }
    window.set_size_request(720, 520);
    window.set_position(Gtk.WindowPosition.CENTER);
    const logoPath = GLib.build_filenamev([ICON_DIR, 'logo.png']);

    // Without an explicit WM class the window advertises itself as "gjs", so the
    // taskbar cannot match it to cyime-linux-settings.desktop and falls back to
    // a generic icon. Setting it also keeps StartupWMClass in the .desktop file
    // honest. The program name is set at the top of this file (before the
    // application exists) so the group-leader window gets it too.
    window.set_wmclass('cyime-linux-settings', 'CyimeLinuxSettings');

    // _NET_WM_ICON is a per-window X property; anything above 128px is dropped
    // by GTK here (the 512/2048 copies produced an empty or missing property),
    // which is why the panel showed no icon. Publish a small set instead and let
    // the window manager pick.
    const loadIcons = () => {
        const list = [];
        for (const size of [16, 24, 32, 48, 64, 128]) {
            const path = GLib.build_filenamev([ICON_DIR, `logo-${size}.png`]);
            if (GLib.file_test(path, GLib.FileTest.EXISTS))
                list.push(GdkPixbuf.Pixbuf.new_from_file(path));
        }
        return list;
    };
    try {
        const iconList = loadIcons();
        if (iconList.length > 0)
            window.set_icon_list(iconList);
    } catch (error) {
        logError(error);
    }

    // Client-side decorated title bar so it follows the palette instead of the
    // window manager's own theme (Windows paints the caption with Surface).
    const header = new Gtk.HeaderBar();
    header.set_show_close_button(true);
    header.get_style_context().add_class('cyime-header');
    header.set_title('');
    const headerTitle = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 6 });
    headerTitle.get_style_context().add_class('cyime-header-title');
    headerTitle.pack_start(imageFromFile(logoPath, 16), false, false, 0);
    headerTitle.pack_start(label('CyIME 设置', 'cyime-header-label'), false, false, 0);
    headerTitle.show_all();
    header.pack_start(headerTitle);
    window.set_titlebar(header);

    const root = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 0 });
    root.get_style_context().add_class('app-root');
    window.add(root);

    const sidebar = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    sidebar.get_style_context().add_class('sidebar');
    sidebar.set_size_request(236, -1);

    const brand = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
    brand.get_style_context().add_class('brand-row');
    const menuButton = flatButton('menu', '收起侧栏');
    // A horizontal GtkBox only honours `fill` on its main axis; on the cross
    // axis the child is stretched to the row height. Pin the button to its own
    // size from the start so it does not change height when the brand text is
    // hidden and the row gets shorter.
    menuButton.set_valign(Gtk.Align.START);
    brand.pack_start(menuButton, false, false, 0);

    const logo = imageFromFile(logoPath, 32);
    brand.pack_start(logo, false, false, 0);

    const brandText = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    brandText.pack_start(label('CyIME', 'brand-title'), false, false, 0);
    brandText.pack_start(label('Linux · 设置', 'brand-subtitle'), false, false, 0);
    brand.pack_start(brandText, true, true, 0);
    sidebar.pack_start(brand, false, false, 0);

    const search = new Gtk.Entry();
    search.set_has_frame(false);
    search.set_placeholder_text('搜索设置');
    try {
        const searchIcon = GdkPixbuf.Pixbuf.new_from_file_at_scale(
            GLib.build_filenamev([ICON_DIR, 'search.svg']), 18, 18, true);
        search.set_icon_from_pixbuf(Gtk.EntryIconPosition.PRIMARY, searchIcon);
    } catch (error) {
        search.set_icon_from_icon_name(Gtk.EntryIconPosition.PRIMARY, 'edit-find-symbolic');
    }
    searchEntry = search;
    search.get_style_context().add_class('search-entry');
    search.set_name('cyime-search');
    search.set_size_request(202, -1);
    search.set_hexpand(false);
    sidebar.pack_start(search, false, false, 0);

    const navScroll = new Gtk.ScrolledWindow();
    navScroll.get_style_context().add_class('sidebar-scroll');
    navScroll.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC);
    navScroll.set_vexpand(true);
    // Without this the scroller reports the whole nav list as its minimum
    // height, which raises the window minimum above the requested 800px and
    // makes the window jump whenever the sidebar changes width.
    navScroll.set_min_content_height(0);
    const navList = new Gtk.ListBox({ selection_mode: Gtk.SelectionMode.SINGLE });
    navList.get_style_context().add_class('nav-list');
    navList.set_can_focus(true);
    navFocusWidget = navList;
    navScroll.add(navList);
    sidebar.pack_start(navScroll, true, true, 0);

    const status = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 4 });
    status.get_style_context().add_class('sidebar-status');
    const statusDot = label('●', 'status-dot');
    const statusText = label('本地服务已启动', 'sidebar-status-text');
    statusText.set_ellipsize(3 /* Pango.EllipsizeMode.END */);
    status.pack_start(statusDot, false, false, 0);
    status.pack_start(statusText, true, true, 0);
    sidebar.pack_end(status, false, false, 0);
    statusText.set_tooltip_text(CONFIG_PATH);

    // Surface a failed write instead of silently dropping the change.
    const showSaveState = () => {
        if (lastSaveError) {
            statusText.set_text(lastErrorTitle);
            statusText.set_tooltip_text(lastSaveError);
            statusDot.get_style_context().add_class('status-dot-error');
        } else {
            statusText.set_text('本地服务已启动');
            statusText.set_tooltip_text(CONFIG_PATH);
            statusDot.get_style_context().remove_class('status-dot-error');
        }
    };
    saveStateHook = showSaveState;
    showSaveState();

    // Collapse/expand the sidebar from the ☰ button, like the Windows panel.
    let sidebarCollapsed = false;
    const setSidebarCollapsed = collapsed => {
        sidebarCollapsed = collapsed;
        sidebar.get_style_context().add_class('sidebar');
        if (collapsed)
            sidebar.get_style_context().add_class('collapsed');
        else
            sidebar.get_style_context().remove_class('collapsed');
        search.set_visible(!collapsed);
        status.set_visible(!collapsed);
        logo.set_visible(!collapsed);
        brandText.set_visible(!collapsed);
        // Collapsed: hide the scrollbar entirely without it taking layout
        // space. EXTERNAL keeps the vadjustment (so the wheel still scrolls)
        // but draws no indicator and reserves no width; going back to
        // AUTOMATIC restores the normal bar. NEVER must be avoided here — it
        // makes the scroller report the full list height as its minimum and
        // the window grows.
        navScroll.set_policy(Gtk.PolicyType.NEVER,
            collapsed ? Gtk.PolicyType.EXTERNAL : Gtk.PolicyType.AUTOMATIC);
        // Windows keeps the navigation usable when the rail is collapsed: drop
        // the labels, keep the icons and the rows clickable, and surface the
        // label as a tooltip instead.
        for (const [id, row] of navRows) {
            const navLabel = navLabels.get(id);
            if (navLabel)
                navLabel.set_visible(!collapsed);
            const rowBox = navBoxes.get(id);
            if (rowBox)
                rowBox.set_halign(collapsed ? Gtk.Align.CENTER : Gtk.Align.FILL);
            row.set_tooltip_text(collapsed && navLabel ? navLabel.get_text() : null);
        }
        menuButton.set_tooltip_text(collapsed ? '展开侧栏' : '收起侧栏');
        // Height is left unset on purpose: a size request on the vertical axis
        // is what made the window jump when the sidebar collapsed.
        sidebar.set_size_request(collapsed ? 64 : 236, -1);
    };
    menuButton.connect('clicked', () => setSidebarCollapsed(!sidebarCollapsed));

    // One scroller per page rather than one around the whole Gtk.Stack. A stack
    // requests the maximum height over *all* of its children, and GtkStack only
    // toggles child_visible, so every page keeps contributing its full height:
    // short pages then scrolled into blank space below their own content. A
    // scroller reports a minimal height request instead and keeps its own
    // adjustment, so each page scrolls exactly as far as its content and
    // remembers its own position when switching pages.
    const makePageScroller = page => {
        const scroller = new Gtk.ScrolledWindow();
        scroller.get_style_context().add_class('content-scroll');
        scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC);
        scroller.set_hexpand(true);
        scroller.set_vexpand(true);
        scroller.set_min_content_height(0);
        scroller.set_min_content_width(0);
        scroller.add(page);
        return scroller;
    };

    const stack = new Gtk.Stack();
    stack.set_transition_type(Gtk.StackTransitionType.CROSSFADE);

    root.pack_start(sidebar, false, false, 0);
    root.pack_start(stack, true, true, 0);

    const navRows = new Map();
    const navBoxes = new Map();
    const navLabels = new Map();
    const navIndicators = new Map();
    const rowTargets = new Map();
    const pages = new Map();

    const selectPage = id => {
        const row = navRows.get(id);
        if (row) {
            navList.select_row(row);
            stack.set_visible_child_name(id);
        }
    };
    currentSelectPage = selectPage;

    // Home
    const homeMap = new Map();
    const home = makePage('CyIME 设置', '输入、外观与设备互联');
    addSection(home, '输入', [
        makeCard([
            { title: '键盘与输入', description: '简拼、快捷键与中英文模式', target: 'keyboard' },
            { title: '系统与游戏兼容', description: 'Windows 键盘列表 · Dota2 候选显示', target: 'compat' },
        ], selectPage, homeMap),
    ]);
    addSection(home, '外观与交互', [
        makeCard([
            { title: '主题与定制', description: '深色 / 浅色 · 配色与预览', target: 'theme' },
            { title: '布局与显示', description: '候选排列 · 字号与分页', target: 'layout' },
            { title: '悬浮工具栏', description: '常用功能和桌面快捷入口', target: 'toolbar' },
        ], selectPage, homeMap),
    ]);
    addSection(home, '方案与词库', [
        makeCard([
            { title: '语言与输入方案', description: '全拼、双拼、五笔 86 与仓颉', target: 'language' },
            { title: '词库管理', description: '基础词库与自定义短语', target: 'dictionary' },
        ], selectPage, homeMap),
    ]);
    addSection(home, '智能', [
        makeCard([
            { title: '智能联想', description: '基础联想、个人学习与模型增强', target: 'smart' },
            { title: '模型管理', description: '语音模型 · 下载、续传与本地复用', target: 'models' },
            { title: '语音转文本', description: '识别模式 · 麦克风 · 二次修正', target: 'speech' },
        ], selectPage, homeMap),
    ]);
    addSection(home, '同步与备份', [
        makeCard([
            { title: '手机与电脑互联', description: '连接手机 · 自动同步剪贴板', target: 'devices' },
            { title: '剪贴板', description: '复制内容与本地管理', target: 'clipboard' },
            { title: '备份与恢复', description: '配置与自定义短语的本地备份', target: 'backup' },
        ], selectPage, homeMap),
    ]);
    addSection(home, '扩展', [
        makeCard([
            { title: '扩展与插件', description: '输入方案、模型与插件扩展', target: 'extensions' },
        ], selectPage, homeMap),
    ]);
    addSection(home, '关于', [
        makeCard([
            { title: '关于 CyIME', description: '版本、更新、许可与诊断', target: 'about' },
        ], selectPage, homeMap),
    ]);

    // "输入测试": a Card with one header row, a full-width rule, then a
    // multiline field. Windows uses a 90px-tall multiline TextBox with an Inset
    // background, a 1px Line border, 8px radius and no placeholder, so this is
    // a Gtk.TextView in a scroller rather than a Gtk.Entry.
    addSection(home, '输入测试', []);
    const testCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    testCard.get_style_context().add_class('card-list');

    const testHeader = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
    testHeader.get_style_context().add_class('test-header');
    testHeader.pack_start(label('在下方输入', 'form-label'), false, false, 0);
    // Built directly rather than through label(): that helper caps description
    // widths at 74 chars, which forced this single line to ellipsise early.
    const testHint = new Gtk.Label({
        label: '使用 Windows 当前选中的输入法测试；本窗口不更改系统选择。',
        xalign: 0,
    });
    testHint.get_style_context().add_class('form-desc');
    testHint.set_line_wrap(false);
    testHeader.pack_start(testHint, false, false, 0);
    testCard.pack_start(testHeader, false, false, 0);

    // Rule spans the same content column as the field below it.
    const testRule = new Gtk.Separator({ orientation: Gtk.Orientation.HORIZONTAL });
    testRule.get_style_context().add_class('test-rule');
    testCard.pack_start(testRule, false, false, 0);

    const testView = new Gtk.TextView({
        wrap_mode: Gtk.WrapMode.WORD_CHAR,
        accepts_tab: false,
        left_margin: 12,
        right_margin: 12,
        top_margin: 8,
        bottom_margin: 8,
    });
    // No placeholder text: Windows ships this field empty and draws nothing.
    const testScroller = new Gtk.ScrolledWindow();
    testScroller.get_style_context().add_class('test-field');
    testScroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC);
    testScroller.set_min_content_height(90);
    testScroller.set_vexpand(false);
    testScroller.add(testView);
    testCard.pack_start(testScroller, false, false, 0);

    home.pack_start(testCard, false, false, 0);

    home.pack_start(label('CyIME Linux 非官方移植 · GPL-3.0 · 基于 CyIME 修改', 'about-note'), false, false, 0);
    pages.set('home', home);

    // Keyboard
    const keyboard = makePage('键盘与输入', '中英文模式、标点与快捷键。');


    keyboard.pack_start(formCard([
        formRow('英文直通', '开启后字母直接进入应用，不经过 Rime', makeSwitch(config.engine.ascii_mode, value => {
            config.engine.ascii_mode = value;
            scheduleSave();
        })),
        formRow('中文标点', '关闭后使用英文标点', makeSwitch(config.engine.chinese_punctuation, value => {
            config.engine.chinese_punctuation = value;
            scheduleSave();
        })),
        formRow('使用全角输入',
            '标点和空格换成全角，字母、数字保持半角。立即生效。',
            makeSwitch(Boolean(config.engine.full_shape), value => {
                config.engine.full_shape = value;
                scheduleSave();
            })),
        formRow('输入成对符号',
            '打左引号时右半边一起出来，光标停在中间。关闭后只输入左边那个。',
            makeSwitch(Boolean(config.engine.paired_punctuation), value => {
                config.engine.paired_punctuation = value;
                scheduleSave();
            })),
    ]), false, false, 0);

    // Physical numpad as a T9 keypad. Rime implements 九宫格 through the t9
    // schema's algebra rules (derive/[abc]/2/ …), so this is not a key mapping:
    // the switch tells the engine to select t9 when a numpad digit arrives.
    //
    // Caveat that the label has to state: the t9 schema also needs CyIME's own
    // librime-t9 components (t9_processor, t9_english_translator,
    // t9_sentence_rescore), which the distro's librime does not ship. Without
    // them Rime logs "error creating processor: 't9_processor'" and only the
    // plain algebra path works, so digits produce candidates but whole-sentence
    // T9 input does not.
    const t9Installed = loadEnabledOrder().includes('t9');
    keyboard.pack_start(label('实体小键盘', 'section-title'), false, false, 0);
    keyboard.pack_start(formCard([
        formRow('数字小键盘九宫格',
            t9Installed
                ? '开启后按小键盘数字会切到「中文九键」方案，64486 可打出「你好」；' +
                  '主键盘字母仍用当前方案。注意：发行版 librime 缺 CyIME 自带的 t9 组件，' +
                  '整句九宫格输入可能不完整。'
                : '需要先在「语言与输入方案」里启用 t9 方案。',
            makeSwitch(Boolean(config.engine.numpad_t9) && t9Installed, value => {
                config.engine.numpad_t9 = value;
                scheduleSave();
            })),
    ]), false, false, 0);
    pages.set('keyboard', keyboard);

    // System/game compatibility
    pages.set('compat', placeholderPage(
        '系统与游戏兼容',
        'Windows 键盘列表 · Dota2 候选显示',
        '此功能尚未移植。\n\nWindows 版在这里提供键盘列表、游戏候选显示和兼容性选项；Linux 端会保留同一入口，后续按 Windows 的菜单结构补齐。'));

    // Theme
    const theme = makePage('主题与定制', '深色 / 浅色 · 配色与预览');
    theme.pack_start(label('候选外观预览', 'section-title'), false, false, 0);
    theme.pack_start(buildPreview(config), false, false, 0);

    theme.pack_start(label('外观', 'section-title'), false, false, 0);
    const modeCombo = makeCombo([
        ['light', '浅色'],
        ['dark', '深色'],
        ['system', '跟随系统'],
    ], config.appearance.mode, id => {
        config.appearance.mode = id;
        syncAppearance(config);
        applyTheme(config);
        scheduleSave();
    });
    const presetCombo = makeCombo(PRESETS.map(preset => [preset.id, preset.name]),
        config.appearance.preset, id => {
            config.appearance.preset = id;
            syncAppearance(config);
            applyTheme(config);
            scheduleSave();
        });
    theme.pack_start(formCard([
        formRow('显示模式', '设置窗口和候选窗使用相同模式。', modeCombo),
        formRow('配色方案', '与 Android 键盘相同的配色；落日余晖、极光青蓝在手机上是渐变底，这里用纯色；跟随系统强调色用 Windows 设置里的强调色；紫灰是 Windows 原有的配色。', presetCombo),
    ]), false, false, 0);

    theme.pack_start(label('候选词', 'section-title'), false, false, 0);
    // 注释与排列归「布局与显示」（与 Windows 的分工一致），这里只留纯外观项。
    //
    // 「候选里显示表情」放这里而不是「语言与输入方案」：它改的是候选长什么样
    // （打「开心」时候选里多出 😄），不是输入方案的能力，与配色、字号同级。
    theme.pack_start(formCard([
        formRow('候选里显示表情', '打「开心」「生日」时在候选里多出 😄 🎂。',
            makeSwitch(Boolean(config.engine.emoji), value => {
                config.engine.emoji = value;
                scheduleSave();
            })),
        formRow('显示自造词角标', '自己打过的词（词库里原本没有、两字以上）右上角有一支小铅笔，同安卓；关掉只是不画，学习照常。', makeCheck(config.candidate.show_created_badge, value => {
            config.candidate.show_created_badge = value;
            scheduleSave();
        })),
    ]), false, false, 0);
    theme.pack_start(label('开发状态', 'section-title'), false, false, 0);
    theme.pack_start(label('更多定制：自定义背景、透明度、圆角与主题导入仍在适配中。', 'placeholder-note'), false, false, 0);
    pages.set('theme', theme);

    // Layout
    // 布局与显示：与 Windows 同名页的 9 项一一对应。
    //
    // 顺序、名称、说明文字都照 Windows 的原样，方便两边对读。每页候选数是
    // 例外——Windows 靠改菜单配置，Linux 靠切到 cyime_<base>_<n> 档位
    // （方案按 page_size 预生成了 3~9 共七套），所以说明里不提「重新部署」。
    const layout = makePage('布局与显示', '候选排列 · 字号与分页。');

    // 和「主题与定制」页一样先给一块预览：改排列、字号、候选数之后立刻能
    // 看到效果，否则这些下拉看起来只是改了配置、不知道实际长什么样。
    layout.pack_start(label('候选外观预览', 'section-title'), false, false, 0);
    layout.pack_start(buildPreview(config), false, false, 0);

    layout.pack_start(label('候选词', 'section-title'), false, false, 0);
    layout.pack_start(formCard([
        formRow('候选排列', '横排始终一行；自动换行按宽度分行。',
            makeCombo([
                ['horizontal', '横排'],
                ['auto', '自动换行'],
                ['vertical', '竖排'],
            ], candidateLayout(config), value => {
                config.candidate.candidate_layout = value;
                rebuildPreview();
                scheduleSave();
            })),

        formRow('每页候选数', '数字键与鼠标选择保持同一编号。',
            makeCombo([
                ['3', '3 个'], ['4', '4 个'], ['5', '5 个'],
                ['6', '6 个'], ['7', '7 个'], ['8', '8 个'], ['9', '9 个'],
            ], String(config.candidate.page_size || 5), value => {
                config.candidate.page_size = Number(value);
                rebuildPreview();
                scheduleSave();
            })),

        formRow('候选注释', '自动根据候选条宽度显示；选「显示」时不因窗口窄而隐藏。',
            makeCombo([
                ['auto', '自动'],
                ['show', '显示'],
                ['hide', '隐藏'],
            ], commentMode(config), value => {
                config.candidate.comment_mode = value;
                rebuildPreview();
                scheduleSave();
            })),

        formRow('候选注释内容',
            '拼音显示读音或编码；双拼编码在双拼方案里显示要按的键；'
            + '释义在中文模式下给中文候选显示英文。',
            makeCombo([
                ['pinyin', '拼音'],
                ['code', '编码'],
                ['gloss', '释义'],
            ], config.candidate.comment_content || 'pinyin', value => {
                config.candidate.comment_content = value;
                scheduleSave();
            })),

        formRow('注释位置',
            '横排和自动换行时，注释放在候选右边，或放到候选下面让横排短一些'
            + '（候选条会高一点）。竖排和贴底候选条始终在右边。',
            makeCombo([
                ['below', '下面'],
                ['right', '右边'],
            ], config.candidate.comment_position || 'below', value => {
                config.candidate.comment_position = value;
                rebuildPreview();
                scheduleSave();
            })),

        formRow('候选字号', '按显示器缩放；范围 12-24。',
            makeSpinRange(config.candidate.font_size || 18, 12, 24, value => {
                config.candidate.font_size = value;
                rebuildPreview();
                scheduleSave();
            })),

        formRow('竖排与换行最大宽度', '横排随候选伸展，最长不超过屏幕。',
            makeSpinRange(config.candidate.candidate_max_width || 240, 100, 1200,
                value => {
                    config.candidate.candidate_max_width = value;
                    scheduleSave();
                })),

        formRow('显示操作提示', '悬停候选查看选词按键，不占用候选行。',
            makeSwitch(config.candidate.show_action_hint !== false, value => {
                config.candidate.show_action_hint = value;
                scheduleSave();
            })),
    ]), false, false, 0);

    // 「显示拼音」是 Linux 端独有的（Windows 没有这个开关），单独放一张卡，
    // 避免和上面 9 项混在一起让人以为是同一组。
    layout.pack_start(label('其他', 'section-title'), false, false, 0);
    layout.pack_start(formCard([
        formRow('显示拼音', '在应用中显示尚未上屏的拼音',
            makeSwitch(config.candidate.show_preedit, value => {
                config.candidate.show_preedit = value;
                scheduleSave();
            })),
    ]), false, false, 0);

    pages.set('layout', layout);

    // Toolbar, dictionary, smart, models, speech, devices, clipboard
    //
    // 悬浮工具栏页：控件与说明对齐 Windows「悬浮工具栏」。工具栏本身是独立进程
    // （cyime-linux-toolbar），这里只改共享的 config.json；进程监听配置变化，
    // 开关一切换就能显示/隐藏。
    const toolbar = makePage('悬浮工具栏', '常用功能和桌面快捷入口');
    toolbar.pack_start(label('桌面工具栏', 'section-title'), false, false, 0);
    toolbar.pack_start(formCard([
        formRow('显示悬浮工具栏',
            '按住左端的拖动柄 ⠿（或按钮之间的空白）拖动，松手停在原处；'
            + '靠近左右边会出现吸附，松手变竖条；拖到底边中间会固定到底部。',
            makeSwitch(Boolean(config.toolbar.enabled), value => {
                config.toolbar.enabled = value;
                scheduleSave();
                if (value) {
                    // 开机自启没跑到（或刚装完）时，打开开关就把它拉起来；
                    // 已经在跑的话，Gtk.Application 单实例会让新进程直接退出。
                    try {
                        GLib.spawn_command_line_async('cyime-linux-toolbar');
                    } catch (error) {
                        logError(error);
                    }
                }
            })),
        formRow('靠边停靠', '关闭后工具栏停在松手位置，不吸附左右边。',
            makeSwitch(config.toolbar.dock !== false, value => {
                config.toolbar.dock = value;
                scheduleSave();
            })),
        formRow('锁定位置',
            '开启后工具栏不能拖动，避免点按钮时误拖走；按钮照常使用。默认关闭。',
            makeSwitch(Boolean(config.toolbar.locked), value => {
                config.toolbar.locked = value;
                scheduleSave();
            })),
        formRow('贴底候选长条',
            '拖到底边中间时松手即固定到底部。不打字时是居中的小条，'
            + '打字时同样停在底部居中。',
            makeSwitch(Boolean(config.toolbar.bottom_bar), value => {
                config.toolbar.bottom_bar = value;
                scheduleSave();
            })),
        formRow('避开输入区域',
            '工具栏挡住光标左侧已输入的文字时会临时移开：优先在同一行挪到右侧，'
            + '放不下才下移。临时移开不改变保存的位置。',
            makeSwitch(config.toolbar.avoid_input !== false, value => {
                config.toolbar.avoid_input = value;
                scheduleSave();
            })),
        formRow('透明度', '工具栏和贴在它旁边的候选行使用同一透明度，默认 85%。',
            makeCombo([
                ['100', '不透明'], ['85', '85%'],
                ['70', '70%'], ['55', '55%'],
            ], String(Math.round((config.toolbar.opacity ?? 0.85) * 100)), value => {
                config.toolbar.opacity = Number(value) / 100;
                scheduleSave();
            })),
        formRow('空闲淡出',
            '这么久没打字，工具栏会逐渐淡到只剩 20%；打字、切换中英、'
            + '打开菜单或鼠标移上去，立即恢复。默认 10 秒。',
            makeCombo([
                ['0', '不淡出'], ['5', '5 秒'], ['10', '10 秒'],
                ['30', '30 秒'], ['60', '1 分钟'],
            ], String(config.toolbar.idle_fade_seconds ?? 10), value => {
                config.toolbar.idle_fade_seconds = Number(value);
                scheduleSave();
            })),
        formRow('剪贴板按钮',
            'Windows 剪贴板即系统剪贴板面板（Linux 端粘贴当前剪贴板内容）；'
            + 'CyIME 浮窗在工具栏旁列出下方保存的文字，点击直接插入当前输入框。'
            + '右键工具栏上的剪贴板按钮也可切换。',
            makeCombo([
                ['cyime', 'CyIME 浮窗'],
                ['system', 'Windows 剪贴板'],
            ], config.toolbar.clipboard_mode || 'cyime', value => {
                config.toolbar.clipboard_mode = value;
                scheduleSave();
            })),
        // 与 Windows 一样，「按钮」和「显示范围」是卡片里的两行说明，不单独成框。
        formTextRow('按钮',
            '按微软拼音工具栏顺序：中 / 英（单击切换，右键选择输入方案）、'
            + '全 / 半角、中 / 英文标点、表情，然后是语音、剪贴板，最后是设置。'),
        formTextRow('显示范围',
            '仅在当前输入框使用 CyIME 时显示，切到其他输入法自动隐藏。'),
    ]), false, false, 0);
    pages.set('toolbar', toolbar);

    // ── 词库管理：内置词库 + 自定义短语 ─────────────────────────────────────
    //
    // 文件读写由引擎 `--dictionary` CLI 完成（写 cyime_phrases.txt、生成
    // 内置词库 pack、给使用 cyime 主词典的方案写 custom.yaml 补丁并部署）。
    // 部署耗时几秒到十几秒，所以异步执行；期间禁用控件并提示暂缓输入。
    const DICT_CACHE_DIR = GLib.build_filenamev([GLib.get_user_cache_dir(), 'cyime-linux']);
    let dictStatus = { phrases: [], builtins: [], imports: [], imports_pending: false };
    let dictBusy = false;
    let dictMessage = '';
    let dictSearch = '';
    let dictEditIndex = -1;
    let dictEditCode = '';
    let dictEditWord = '';

    const loadDictionaryStatus = () => {
        const parsed = parseEngineJson(runEngine(['--dictionary', 'status']));
        if (parsed && Array.isArray(parsed.builtins) && Array.isArray(parsed.phrases)) {
            parsed.imports = Array.isArray(parsed.imports) ? parsed.imports : [];
            parsed.imports_pending = Boolean(parsed.imports_pending);
            dictStatus = parsed;
            return true;
        }
        return false;
    };

    const writeDictRequest = (name, payload) => {
        try {
            GLib.mkdir_with_parents(DICT_CACHE_DIR, 0o700);
            const path = GLib.build_filenamev([DICT_CACHE_DIR, name]);
            if (!GLib.file_set_contents(path, JSON.stringify(payload)))
                return null;
            return path;
        } catch (error) {
            logError(error);
            return null;
        }
    };

    const formatWordCount = n => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ',');

    // 通用：异步跑一条会改状态/耗时的引擎命令；期间整页禁用并显示 busyText，
    // 完成后重读 --dictionary status，再交给调用方决定提示文案。
    const runDictCommand = (args, busyText, done) => {
        if (dictBusy)
            return;
        dictBusy = true;
        dictMessage = busyText;
        buildDictionaryPage();
        runEngineAsync(args, (ok, stdout, stderr) => {
            dictBusy = false;
            loadDictionaryStatus();
            done(ok, stdout || '', stderr || '');
            buildDictionaryPage();
        });
    };

    const applyDictionaryRequest = (args, path) => {
        runDictCommand([...args, path], '正在应用词库，编译时请暂缓输入…',
            (ok, stdout, stderr) => {
                // 成功不额外留一行提示：新短语/开关状态本身就是反馈，Windows
                // 版的卡片里也没有这条「已添加」行；失败和编译中的提示保留。
                dictMessage = ok ? ''
                    : ('应用失败：' + (stderr || stdout || '').trim());
            });
    };

    const applyPhrases = (phrases) => {
        const path = writeDictRequest('dict-phrases.json', phrases);
        if (!path) {
            dictMessage = '无法准备短语请求文件';
            buildDictionaryPage();
            return;
        }
        dictEditIndex = -1;
        dictEditCode = '';
        dictEditWord = '';
        applyDictionaryRequest(['--dictionary', 'set-phrases'], path);
    };

    const applyBuiltins = () => {
        const ids = dictStatus.builtins.filter(b => b.enabled).map(b => b.id);
        const path = writeDictRequest('dict-builtins.json', ids);
        if (!path) {
            dictMessage = '无法准备词库请求文件';
            buildDictionaryPage();
            return;
        }
        applyDictionaryRequest(['--dictionary', 'set-builtins'], path);
    };

    const lastLine = text => {
        const lines = (text || '').trim().split('\n').filter(line => line.length > 0);
        return lines.length > 0 ? lines[lines.length - 1] : '';
    };
    const dictionaryError = (prefix, stdout, stderr) =>
        prefix + (lastLine(stderr) || lastLine(stdout) || '未知错误');

    const chooseImportFile = () => {
        const dialog = new Gtk.FileChooserDialog({
            title: '导入词库',
            transient_for: mainWindow,
            modal: true,
            action: Gtk.FileChooserAction.OPEN,
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('打开', Gtk.ResponseType.ACCEPT);
        const filter = new Gtk.FileFilter();
        filter.set_name('词库文件（txt / dict.yaml / json / scel / dctx / zip）');
        for (const pattern of ['*.txt', '*.dict.yaml', '*.yaml', '*.json', '*.scel', '*.dctx', '*.zip'])
            filter.add_pattern(pattern);
        dialog.add_filter(filter);
        const all = new Gtk.FileFilter();
        all.set_name('所有文件');
        all.add_pattern('*');
        dialog.add_filter(all);
        let path = null;
        if (dialog.run() === Gtk.ResponseType.ACCEPT) {
            path = dialog.get_filename();
            if (path)
                path = GLib.canonicalize_filename(path.trim(), null);
        }
        dialog.destroy();
        return path;
    };

    const chooseExportPath = () => {
        const dialog = new Gtk.FileChooserDialog({
            title: '导出我学到的词',
            transient_for: mainWindow,
            modal: true,
            action: Gtk.FileChooserAction.SAVE,
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('保存', Gtk.ResponseType.ACCEPT);
        dialog.set_do_overwrite_confirmation(true);
        dialog.set_current_name('cyime-learned.txt');
        let path = null;
        if (dialog.run() === Gtk.ResponseType.ACCEPT) {
            path = dialog.get_filename();
            if (path && !/\.[^./]+$/.test(path))
                path += '.txt';
        }
        dialog.destroy();
        return path;
    };

    const parseCommandJson = stdout => {
        try {
            return JSON.parse((stdout || '').trim());
        } catch (_) {
            return null;
        }
    };

    const importDictionaryFile = () => {
        if (dictBusy)
            return;
        const path = chooseImportFile();
        if (!path)
            return;
        runDictCommand(['--dictionary', 'import', path], '正在导入词库…',
            (ok, stdout, stderr) => {
                if (!ok) {
                    dictMessage = dictionaryError('导入失败：', stdout, stderr);
                    return;
                }
                const result = parseCommandJson(stdout);
                if (result) {
                    const skipped = result.skipped ? `，跳过 ${result.skipped} 行` : '';
                    dictMessage = `已导入「${result.name}」${result.count} 个词${skipped}，勾选后点击「应用词库」生效`;
                } else {
                    dictMessage = '已导入词库，勾选后点击「应用词库」生效';
                }
            });
    };

    const applyImportChanges = () => {
        if (dictBusy)
            return;
        runDictCommand(['--dictionary', 'apply'], '正在应用词库，编译时请暂缓输入…',
            (ok, stdout, stderr) => {
                dictMessage = ok ? ''
                    : dictionaryError('应用失败：', stdout, stderr);
            });
    };

    const exportLearnedWords = () => {
        if (dictBusy)
            return;
        const path = chooseExportPath();
        if (!path)
            return;
        runDictCommand(['--dictionary', 'export-learned', path], '正在导出学到的词…',
            (ok, stdout, stderr) => {
                if (!ok) {
                    dictMessage = dictionaryError('导出失败：', stdout, stderr);
                    return;
                }
                const result = parseCommandJson(stdout);
                const count = result && Number.isFinite(result.count) ? result.count : 0;
                dictMessage = `已导出 ${count} 个词到 ${path}`;
            });
    };

    const toggleImport = (id, active) => {
        runDictCommand(
            ['--dictionary', 'select-import', id, active ? '1' : '0'], '',
            (ok, stdout, stderr) => {
                if (!ok) {
                    dictMessage = dictionaryError('操作失败：', stdout, stderr);
                    return;
                }
                dictMessage = dictStatus.imports_pending
                    ? '已更新勾选，点击「应用词库」后生效' : '';
            });
    };

    const removeImport = id => {
        runDictCommand(['--dictionary', 'remove-import', id], '',
            (ok, stdout, stderr) => {
                dictMessage = ok ? ''
                    : dictionaryError('移除失败：', stdout, stderr);
            });
    };

    const choosePhrasesOpenPath = () => {
        const dialog = new Gtk.FileChooserDialog({
            title: '导入短语',
            transient_for: mainWindow,
            modal: true,
            action: Gtk.FileChooserAction.OPEN,
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('打开', Gtk.ResponseType.ACCEPT);
        const filter = new Gtk.FileFilter();
        filter.set_name('短语文本（*.txt）');
        filter.add_pattern('*.txt');
        dialog.add_filter(filter);
        const all = new Gtk.FileFilter();
        all.set_name('所有文件');
        all.add_pattern('*');
        dialog.add_filter(all);
        let path = null;
        if (dialog.run() === Gtk.ResponseType.ACCEPT) {
            path = dialog.get_filename();
            if (path)
                path = GLib.canonicalize_filename(path.trim(), null);
        }
        dialog.destroy();
        return path;
    };

    const choosePhrasesSavePath = () => {
        const dialog = new Gtk.FileChooserDialog({
            title: '导出短语',
            transient_for: mainWindow,
            modal: true,
            action: Gtk.FileChooserAction.SAVE,
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('保存', Gtk.ResponseType.ACCEPT);
        dialog.set_do_overwrite_confirmation(true);
        dialog.set_current_name('CyIME-phrases.txt');
        let path = null;
        if (dialog.run() === Gtk.ResponseType.ACCEPT) {
            path = dialog.get_filename();
            if (path && !/\.txt$/i.test(path))
                path += '.txt';
        }
        dialog.destroy();
        return path;
    };

    const importPhrasesAction = () => {
        if (dictBusy)
            return;
        const path = choosePhrasesOpenPath();
        if (!path)
            return;
        runDictCommand(['--dictionary', 'import-phrases', path],
            '正在导入短语，编译时请暂缓输入…',
            (ok, stdout, stderr) => {
                if (!ok) {
                    dictMessage = '导入失败：' +
                        (lastLine(stderr) || lastLine(stdout) || '未知错误');
                    return;
                }
                const result = parseCommandJson(stdout);
                if (result && Number.isFinite(result.added)) {
                    dictMessage = result.added > 0
                        ? `已导入 ${result.added} 条短语（共 ${result.total} 条）`
                        : `没有新增短语（已有相同条目，共 ${result.total} 条）`;
                } else {
                    dictMessage = '已导入短语';
                }
            });
    };

    const exportPhrasesAction = () => {
        if (dictBusy)
            return;
        const path = choosePhrasesSavePath();
        if (!path)
            return;
        runDictCommand(['--dictionary', 'export-phrases', path], '正在导出短语…',
            (ok, stdout, stderr) => {
                if (!ok) {
                    dictMessage = '导出失败：' +
                        (lastLine(stderr) || lastLine(stdout) || '未知错误');
                    return;
                }
                const result = parseCommandJson(stdout);
                const count = result && Number.isFinite(result.count) ? result.count : 0;
                dictMessage = `已导出 ${count} 条短语到 ${path}`;
            });
    };

    const dictionary = makePage('词库管理', '基础词库与自定义短语');
    const dictionaryBody = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    dictionary.pack_start(dictionaryBody, false, false, 0);

    const buildDictionaryPage = () => {
        while (dictionaryBody.get_children().length > 0)
            dictionaryBody.remove(dictionaryBody.get_children()[0]);

        // 页级状态/错误提示：空闲时不占位置；编译中或失败时显示在标题下面，
        // 不要塞进某个卡片里，避免它把卡片撑高或把搜索区挤下去。
        if (dictMessage) {
            const msgLabel = label(dictMessage, 'form-desc');
            msgLabel.set_line_wrap(true);
            msgLabel.set_max_width_chars(90);
            msgLabel.set_margin_top(2);
            msgLabel.set_margin_bottom(8);
            dictionaryBody.pack_start(msgLabel, false, false, 0);
        }

        // ── 扩展词库（与手机共用词库 / 导入的词库） ─────────────────────────
        dictionaryBody.pack_start(label('扩展词库', 'section-title'), false, false, 0);
        const extCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        extCard.get_style_context().add_class('card-list');

        const extIntro = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        extIntro.get_style_context().add_class('form-row');
        extIntro.pack_start(label('与手机共用词库', 'form-label'), false, false, 0);
        const extDesc = label(
            '支持 CyIME JSON、搜狗 SCEL，以及其他输入法导出的文本词库（每行“词 拼音”或“拼音 词”，搜狗、QQ、百度、Rime .dict.yaml）、Gboard 导出的 zip 和微软拼音 .dctx。勾选、编辑后点击应用词库；编译时请暂缓输入。适用于全拼、双拼和九宫格。',
            'form-desc');
        extDesc.set_line_wrap(true);
        extDesc.set_max_width_chars(74);
        extIntro.pack_start(extDesc, false, false, 0);
        extCard.pack_start(extIntro, false, false, 0);

        const extButtons = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        extButtons.get_style_context().add_class('form-row');
        const importButton = new Gtk.Button({ label: '导入词库' });
        importButton.get_style_context().add_class('action-button');
        importButton.connect('clicked', () => importDictionaryFile());
        const applyImportButton = new Gtk.Button({ label: '应用词库' });
        applyImportButton.get_style_context().add_class('action-button');
        applyImportButton.set_sensitive(!dictBusy && Boolean(dictStatus.imports_pending));
        applyImportButton.connect('clicked', () => applyImportChanges());
        const exportButton = new Gtk.Button({ label: '导出我学到的词' });
        exportButton.get_style_context().add_class('action-button');
        exportButton.connect('clicked', () => exportLearnedWords());
        if (dictBusy) {
            importButton.set_sensitive(false);
            exportButton.set_sensitive(false);
        }
        extButtons.pack_start(importButton, false, false, 0);
        extButtons.pack_start(applyImportButton, false, false, 0);
        extButtons.pack_start(exportButton, false, false, 0);
        extCard.pack_start(extButtons, false, false, 0);

        for (const info of dictStatus.imports) {
            const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
            row.get_style_context().add_class('form-row');
            const check = new Gtk.CheckButton({
                active: Boolean(info.selected),
                valign: Gtk.Align.CENTER,
            });
            check.connect('toggled', () => {
                if (dictBusy)
                    return;
                const active = check.get_active();
                info.selected = active;
                dictMessage = '';
                toggleImport(info.id, active);
            });
            if (dictBusy)
                check.set_sensitive(false);
            row.pack_start(check, false, false, 0);

            const textBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
            textBox.set_hexpand(true);
            const nameLabel = label(info.name, 'form-label');
            nameLabel.set_ellipsize(3);
            nameLabel.set_max_width_chars(48);
            textBox.pack_start(nameLabel, false, false, 0);
            let detail = `${formatWordCount(info.count)} 个词 · ${info.applied ? '已应用' : '未应用'}`;
            if (info.skipped)
                detail += ` · 跳过 ${info.skipped} 行`;
            textBox.pack_start(label(detail, 'form-desc'), false, false, 0);
            row.pack_start(textBox, true, true, 0);

            const removeButton = new Gtk.Button({ label: '移除', valign: Gtk.Align.CENTER });
            removeButton.get_style_context().add_class('action-button');
            if (dictBusy || info.applied) {
                removeButton.set_sensitive(false);
                if (info.applied)
                    removeButton.set_tooltip_text('先取消勾选并点击「应用词库」，再移除');
            }
            removeButton.connect('clicked', () => {
                if (dictBusy || info.applied)
                    return;
                removeImport(info.id);
            });
            row.pack_end(removeButton, false, false, 0);
            extCard.pack_start(row, false, false, 0);
        }
        dictionaryBody.pack_start(extCard, false, false, 0);

        dictionaryBody.pack_start(label('内置词库', 'section-title'), false, false, 0);
        const builtinCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        builtinCard.get_style_context().add_class('card-list');
        for (const info of dictStatus.builtins) {
            const switchWidget = makeSwitch(Boolean(info.enabled), active => {
                if (dictBusy)
                    return;
                info.enabled = active;
                applyBuiltins();
            });
            if (dictBusy)
                switchWidget.set_sensitive(false);
            builtinCard.pack_start(formRow(info.name,
                `${info.category} · ${formatWordCount(info.words)} 词`, switchWidget),
                false, false, 0);
        }
        if (dictStatus.builtins.length === 0) {
            const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL });
            row.get_style_context().add_class('form-row');
            row.pack_start(label('未能读取内置词库列表', 'form-desc'), true, true, 0);
            builtinCard.pack_start(row, false, false, 0);
        }
        dictionaryBody.pack_start(builtinCard, false, false, 0);

        dictionaryBody.pack_start(label('自定义短语', 'section-title'), false, false, 0);
        const phraseCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        phraseCard.get_style_context().add_class('card-list');

        const ruleRow = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        ruleRow.get_style_context().add_class('form-row');
        ruleRow.pack_start(label('编码规则', 'form-label'), false, false, 0);
        const ruleDesc = label(
            '1–32 个小写字母，对应当前方案的输入码；空格或数字选词，继续打字返回普通词库。',
            'form-desc');
        ruleDesc.set_line_wrap(true);
        ruleDesc.set_max_width_chars(74);
        ruleRow.pack_start(ruleDesc, false, false, 0);
        phraseCard.pack_start(ruleRow, false, false, 0);

        // Windows 版这一块是上下排列、标签在输入框上方、整行宽度的输入框；
        // 添加按钮在下方靠左。这里不用 formRow，避免标签与输入框挤在侧边。
        const fieldsRow = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 4 });
        fieldsRow.get_style_context().add_class('form-row');
        fieldsRow.pack_start(label('编码', 'form-desc'), false, false, 0);
        const codeEntry = new Gtk.Entry();
        codeEntry.get_style_context().add_class('dict-entry');
        codeEntry.set_hexpand(true);
        codeEntry.set_text(dictEditCode);
        fieldsRow.pack_start(codeEntry, false, true, 0);

        const wordLabel = label('短语', 'form-desc');
        wordLabel.set_margin_top(8);
        fieldsRow.pack_start(wordLabel, false, false, 0);
        const wordEntry = new Gtk.Entry();
        wordEntry.get_style_context().add_class('dict-entry');
        wordEntry.set_hexpand(true);
        wordEntry.set_text(dictEditWord);
        fieldsRow.pack_start(wordEntry, false, true, 0);

        const actionRow = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        actionRow.set_margin_top(10);
        const addButton = new Gtk.Button({
            label: dictEditIndex >= 0 ? '保存修改' : '添加短语',
        });
        addButton.get_style_context().add_class('action-button');
        addButton.set_halign(Gtk.Align.START);
        actionRow.pack_start(addButton, false, false, 0);
        if (dictEditIndex >= 0) {
            const cancelButton = new Gtk.Button({ label: '取消' });
            cancelButton.get_style_context().add_class('action-button');
            cancelButton.connect('clicked', () => {
                dictEditIndex = -1;
                dictEditCode = '';
                dictEditWord = '';
                dictMessage = '';
                buildDictionaryPage();
            });
            if (dictBusy)
                cancelButton.set_sensitive(false);
            actionRow.pack_start(cancelButton, false, false, 0);
        }
        fieldsRow.pack_start(actionRow, false, false, 0);
        if (dictBusy) {
            codeEntry.set_sensitive(false);
            wordEntry.set_sensitive(false);
            addButton.set_sensitive(false);
        }
        codeEntry.connect('changed', () => { dictEditCode = codeEntry.get_text(); });
        wordEntry.connect('changed', () => { dictEditWord = wordEntry.get_text(); });
        addButton.connect('clicked', () => {
            if (dictBusy)
                return;
            const code = codeEntry.get_text().trim();
            const word = wordEntry.get_text().trim();
            if (!/^[a-z]{1,32}$/.test(code)) {
                dictMessage = '编码需为 1–32 个小写字母';
                buildDictionaryPage();
                return;
            }
            if (!word) {
                dictMessage = '短语不能为空';
                buildDictionaryPage();
                return;
            }
            const phrases = dictStatus.phrases.map(p => ({ ...p }));
            if (dictEditIndex >= 0 && dictEditIndex < phrases.length) {
                phrases[dictEditIndex] = { ...phrases[dictEditIndex], word, code };
                applyPhrases(phrases);
            } else {
                phrases.push({ word, code, weight: null });
                applyPhrases(phrases);
            }
        });
        phraseCard.pack_start(fieldsRow, false, false, 0);

        dictionaryBody.pack_start(phraseCard, false, false, 0);

        // Windows 版的自定义短语下方还有「导入与导出」一节（UTF-8 文本，
        // 每行 编码<Tab>短语）；搜索框在这节之后。
        dictionaryBody.pack_start(label('导入与导出', 'section-title'), false, false, 0);
        const transferCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        transferCard.get_style_context().add_class('card-list');
        transferCard.pack_start(formTextRow('UTF-8 文本',
            '每行：编码、Tab、短语。最多 1,000 条；导入合并现有内容，文件格式有误时保留原数据。'),
            false, false, 0);
        const transferRow = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        transferRow.get_style_context().add_class('form-row');
        const importPhrasesButton = new Gtk.Button({ label: '导入短语' });
        importPhrasesButton.get_style_context().add_class('action-button');
        importPhrasesButton.connect('clicked', () => importPhrasesAction());
        const exportPhrasesButton = new Gtk.Button({ label: '导出短语' });
        exportPhrasesButton.get_style_context().add_class('action-button');
        exportPhrasesButton.connect('clicked', () => exportPhrasesAction());
        if (dictBusy) {
            importPhrasesButton.set_sensitive(false);
            exportPhrasesButton.set_sensitive(false);
        }
        transferRow.pack_start(importPhrasesButton, false, false, 0);
        transferRow.pack_start(exportPhrasesButton, false, false, 0);
        transferCard.pack_start(transferRow, false, false, 0);
        dictionaryBody.pack_start(transferCard, false, false, 0);

        // 搜索在 Windows 版位于输入区下方（导入与导出区之后）：标签在上、
        // 输入框独占一行、结果条数在输入框左下角；不是在卡片里与条数同一行。
        const searchBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 4 });
        searchBox.set_margin_top(12);
        searchBox.set_margin_bottom(10);
        searchBox.pack_start(label('搜索短语或编码', 'form-desc'), false, false, 0);
        const searchEntry = new Gtk.Entry();
        searchEntry.get_style_context().add_class('dict-entry');
        searchEntry.set_hexpand(true);
        searchEntry.set_text(dictSearch);
        searchEntry.set_sensitive(!dictBusy);
        searchBox.pack_start(searchEntry, false, true, 0);
        const countLabel = label('', 'form-desc');
        countLabel.set_margin_top(6);
        searchBox.pack_start(countLabel, false, false, 0);
        dictionaryBody.pack_start(searchBox, false, false, 0);

        const phraseListBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        dictionaryBody.pack_start(phraseListBox, false, false, 0);

        // Windows 行的操作是右侧「编辑」「移除」两个文字按钮。
        const makeRowButton = (text, handler) => {
            const button = new Gtk.Button({ label: text, valign: Gtk.Align.CENTER });
            button.get_style_context().add_class('action-button');
            button.connect('clicked', handler);
            if (dictBusy)
                button.set_sensitive(false);
            return button;
        };

        const rebuildPhraseList = () => {
            while (phraseListBox.get_children().length > 0)
                phraseListBox.remove(phraseListBox.get_children()[0]);
            const query = dictSearch.trim().toLowerCase();
            const visible = dictStatus.phrases.map((entry, index) => ({ entry, index }))
                .filter(({ entry }) => !query ||
                    entry.word.toLowerCase().includes(query) ||
                    entry.code.toLowerCase().includes(query));
            countLabel.set_text(`${visible.length} 条短语`);
            if (visible.length === 0)
                return;
            for (const { entry, index } of visible) {
                const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
                row.get_style_context().add_class('card-list');
                row.get_style_context().add_class('dict-phrase-row');
                const textBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
                const wordLabel = label(entry.word, 'card-title');
                wordLabel.set_ellipsize(3);
                wordLabel.set_max_width_chars(60);
                textBox.pack_start(wordLabel, false, false, 0);
                textBox.pack_start(label(entry.code, 'form-desc'), false, false, 0);
                row.pack_start(textBox, true, true, 0);
                const editButton = makeRowButton('编辑', () => {
                    dictEditIndex = index;
                    dictEditCode = entry.code;
                    dictEditWord = entry.word;
                    dictMessage = '';
                    buildDictionaryPage();
                });
                const deleteButton = makeRowButton('移除', () => {
                    if (dictBusy)
                        return;
                    const phrases = dictStatus.phrases.map(p => ({ ...p }));
                    phrases.splice(index, 1);
                    applyPhrases(phrases);
                });
                row.pack_end(deleteButton, false, false, 0);
                row.pack_end(editButton, false, false, 0);
                phraseListBox.pack_start(row, false, false, 0);
            }
            phraseListBox.show_all();
        };

        searchEntry.connect('changed', () => {
            dictSearch = searchEntry.get_text();
            rebuildPhraseList();
        });
        rebuildPhraseList();
        dictionaryBody.show_all();
    };

    if (!loadDictionaryStatus())
        dictMessage = '未能读取词库状态（引擎不可用）';
    buildDictionaryPage();
    pages.set('dictionary', dictionary);

    // Language/schema
    const language = makePage('语言与输入方案', '全拼、双拼、五笔与仓颉');
    // Keep the page title and subtitle from makePage: the builder only clears
    // this body box, otherwise a rebuild would remove the headers too and the
    // scroller's height would no longer match its children.
    const languageBody = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    language.pack_start(languageBody, false, false, 0);

    // 「已安装的方案」默认折叠；buildLanguagePage 会重建控件，所以状态放在
    // 这一层而不是控件上。
    let schemeExpanded = false;

    // CyIME 的正式输入法是这 10 种，与 Windows 设置界面「中文输入方案」下拉
    // 完全一致。default.yaml 里其实注册了 11 项（多一个九键），但九键不进下拉，
    // 它走「键盘与输入 › 数字小键盘九宫格」开关。
    //
    // 这两个常量必须定义在 buildLanguagePage 之前：里面的 fillSchemaCombo 是
    // 闭包，虽然调用在函数末尾，但若常量声明在其后，闭包执行到那一行时拿到的是
    // undefined（TDZ），「排除九键」的判断就会永远不成立。
    const CYIME_BASE_SCHEMES = [
        ['cyime_pinyin', '全拼'],
        ['cyime_double', '小鹤双拼'],
        ['cyime_ziranma', '自然码'],
        ['cyime_znabc', '智能ABC双拼'],
        ['cyime_jiajia', '拼音加加'],
        ['cyime_shoudao', '首道双拼'],
        ['cyime_microsoft', '微软双拼'],
        ['cyime_wubi', '五笔86'],
        ['cyime_cangjie', '仓颉五代'],
        ['cyime_quick', '仓颉速成'],
    ];
    const CYIME_NINE = ['cyime_nine', '九键'];

    // Rebuilds the whole page. Needed after installing a scheme: the list of
    // rows and the enable switches all change at once.
    const buildLanguagePage = () => {
        for (const child of languageBody.get_children())
            languageBody.remove(child);

        const installed = loadInstalledSchemes();

        // Seed from the order Rime itself reports (--list-schemas), not from the
        // name-sorted `installed` list: the first entry of schema_list is the
        // default scheme, so reordering it would silently change what new users get.
        const rimeOrder = loadEnabledOrder();
        let enabledIds = rimeOrder.length > 0
            ? rimeOrder
            : installed.filter(item => item.enabled).map(item => item.id);

        const schemaCombo = new Gtk.ComboBoxText();
        schemaCombo.set_size_request(176, 24);
        schemaCombo.set_valign(Gtk.Align.CENTER);
        schemaCombo.get_style_context().add_class('combo');

        // Guard so repopulating the combo is not mistaken for a user selection.
        let fillingCombo = false;
        const fillSchemaCombo = () => {
            fillingCombo = true;
            schemaCombo.remove_all();
            // 下拉里只用 CyIME 的 10 种正式输入法，名字与「已安装的方案」列表
            // 一致（全拼 / 小鹤双拼 / …），不带方案自带的「CyIME 」前缀——
            // 那个前缀在设置界面里是多余的，用户看到的就是「全拼」。
            //
            // 用 cyimeVisible 而不是 installed：后者包含 rime_ice、t9、俄语等
            // 上游方案和 _3.._9 的档位副本，会让下拉里出现一堆 CyIME 全拼。
            for (const item of cyimeVisible) {
                // 九键不进下拉：它与 Windows 一致，从「键盘与输入 › 数字小键盘
                // 九宫格」开关触发，不作为可选的输入方案。
                if (item.base === CYIME_NINE[0])
                    continue;
                if (item.enabled)
                    schemaCombo.append(item.id, item.shortName);
            }
            let current = cyimeVisible.find(
                item => item.enabled && item.base !== CYIME_NINE[0] &&
                        item.id === config.engine.schema);
            if (!current) {
                // 当前方案不在下拉里（比如用户选了雾凇，或引擎切到了九键），
                // 就退到第一个已启用的非九键方案，避免下拉空白。
                current = cyimeVisible.find(
                    item => item.enabled && item.base !== CYIME_NINE[0]);
                if (current) {
                    config.engine.schema = current.id;
                }
            }
            if (current) {
                schemaCombo.set_active_id(current.id);
            }
            // 开发诊断：把真正追加进下拉的项记下来（与上面 append 的条件一致），
            // 避免依赖 Gtk.TreeModel 遍历——GJS 里 for…of 会抛
            // "model is not iterable"，iter_nth_child 又会抛
            // "not a subclass of GObject_Boxed"。
            if (GLib.getenv('CYIME_DEBUG_COLLAPSE')) {
                const shown = cyimeVisible
                    .filter(item => item.enabled && item.base !== CYIME_NINE[0])
                    .map(item => `${item.shortName}(${item.id})`);
                printerr(`combo: active=${schemaCombo.get_active_id()} ` +
                         `items=[${shown.join(', ')}]`);
            }
            fillingCombo = false;
        };
        schemaCombo.connect('changed', () => {
            if (fillingCombo)
                return;
            const id = schemaCombo.get_active_id();
            if (id && id !== config.engine.schema) {
                config.engine.schema = id;
                scheduleSave();
            }
        });

        // enabledIds is the single source of truth: recomputing it from
        // `installed` would discard the previous toggle, since those flags
        // never change.
        const toggleScheme = (id, on) => {
            enabledIds = on
                ? [...new Set([...enabledIds, id])]
                : enabledIds.filter(x => x !== id);
            lastSaveError = applyEnabledSchemes(enabledIds)
                ? null
                : '无法更新输入方案列表（引擎调用失败）';
            if (saveStateHook)
                saveStateHook();
            // Keep the active scheme valid even if it was just switched off.
            if (!enabledIds.includes(config.engine.schema) && enabledIds.length > 0) {
                config.engine.schema = enabledIds[0];
                scheduleSave();
            }
            fillSchemaCombo();
        };

        // CyIME 的正式输入法是这 10 种（常量定义在 buildLanguagePage 之外，
        // 见上方的 CYIME_BASE_SCHEMES / CYIME_NINE）。
        //
        // cyime_nine（九键）不在这个列表里，与 Windows 一致：九键走「键盘与输入」
        // 里的数字小键盘开关，不是从输入方案里选。
        //

        // 把一个 cyime_<base>_<digit> 形式的 id 归一化成基础名，好让 7 个档位
        // 合并成一行；非 CyIME 方案（雾凇、t9 等）原样返回。
        const baseSchemeOf = id => {
            const m = /^cyime_([a-z]+)_([0-9])$/.exec(id);
            return m ? `cyime_${m[1]}` : null;
        };

        // 只保留 10 种正式输入法里「已启用」的那些，并折叠同名的档位变体。
        const pickVisibleSchemes = list => {
            const byBase = new Map();
            for (const item of list) {
                const base = baseSchemeOf(item.id);
                if (!base)
                    continue;
                // 十种正式输入法 + 九键（九键只在列表里出现，不进下拉）。
                const known = CYIME_BASE_SCHEMES.find(s => s[0] === base) ||
                              (base === CYIME_NINE[0] ? CYIME_NINE : null);
                if (!known)
                    continue;
                const prev = byBase.get(base);
                // 同一个 base 有多个档位时，优先取已启用的那个（通常只有 _3 启用）。
                if (!prev || (item.enabled && !prev.enabled))
                    byBase.set(base, { ...item, base, shortName: known[1] });
            }
            const order = [...CYIME_BASE_SCHEMES, CYIME_NINE];
            return order
                .filter(([base]) => byBase.has(base))
                .map(([base]) => byBase.get(base));
        };

        const cyimeVisible = pickVisibleSchemes(installed);

        // 只列 CyIME 的 10 种正式输入法，与 Windows 设置界面一致。
        //
        // 之前的版本还把「非 CyIME 方案」也列出来（雾凇、俄语、仓颉五代这些
        // 上游装进来的），结果一共 52 行，把真正的 10 项淹没了。上游方案仍可
        // 通过底部的「方案包」区安装和启用，只是不在这个列表里重复出现。
        const cyimeRows = cyimeVisible.map(item => formRow(
            item.shortName,
            `${item.id} · ${item.enabled ? '已启用' : '未启用'}`,
            makeSwitch(item.enabled, value => toggleScheme(item.id, value))));

        const schemeRows = cyimeRows;
        if (GLib.getenv('CYIME_DEBUG_COLLAPSE')) {
            printerr(`schemes: installed=${installed.length} ` +
                     `shown=${schemeRows.length} ` +
                     `ids=${cyimeVisible.map(i => i.id).join(',')}`);
        }

        languageBody.pack_start(label('当前方案', 'section-title'), false, false, 0);
        languageBody.pack_start(formCard([
            formRow('输入方案', '只列出已启用的方案', schemaCombo),
        ]), false, false, 0);

        // 已安装的方案：默认折叠。
        //
        // 用 Gtk.Revealer 而不是手动 set_visible：手动切 visible 会被
        // buildLanguagePage 结尾的 show_all() 覆盖（父容器 show_all 会递归把
        // 子控件重新 show），表现为「箭头是 ▸ 但内容是展开的」。
        // Revealer 的 reveal_child 是独立属性，show_all 不会动它，且自带过渡动画。
        const schemeRevealer = new Gtk.Revealer({
            transition_type: Gtk.RevealerTransitionType.SLIDE_DOWN,
            transition_duration: 150,
        });
        const schemeSection = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        const schemeHeader = new Gtk.EventBox();
        schemeHeader.get_style_context().add_class('collapsible-header');
        // 关键：Gtk.EventBox 默认不订阅任何事件，必须显式加 BUTTON_PRESS_MASK
        // 才会收到 button-press-event。之前没写这一行，点标题毫无反应。
        schemeHeader.set_events(Gdk.EventMask.BUTTON_PRESS_MASK);
        // 让整条标题都能点，而不是只有文字那几个像素。
        schemeHeader.set_visible_window(false);
        const schemeHeaderBox = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        const schemeChevron = new Gtk.Label({ label: schemeExpanded ? '▾' : '▸' });
        schemeChevron.get_style_context().add_class('collapsible-chevron');
        const schemeTitle = label(
            schemeRows.length > 0
                ? `已安装的方案（${schemeRows.length}）`
                : '已安装的方案',
            'section-title');
        schemeHeaderBox.pack_start(schemeChevron, false, false, 0);
        schemeHeaderBox.pack_start(schemeTitle, false, false, 0);
        schemeHeader.add(schemeHeaderBox);
        schemeSection.pack_start(schemeHeader, false, false, 0);

        const schemeContent = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        if (schemeRows.length === 0) {
            schemeContent.pack_start(formCard([
                formRow('未找到任何输入方案',
                    'Rime 数据目录为空。安装 rime-data-luna-pinyin 与 rime-prelude（Debian/Ubuntu）后重试。',
                    label('—', 'form-desc')),
            ]), false, false, 0);
        } else {
            schemeContent.pack_start(formCard(schemeRows), false, false, 0);
        }
        schemeRevealer.add(schemeContent);
        schemeRevealer.set_reveal_child(schemeExpanded);
        schemeSection.pack_start(schemeRevealer, false, false, 0);

        // 单一入口，点击和开发用环境变量都走这里。
        const applySchemeExpanded = expanded => {
            schemeExpanded = expanded;
            schemeChevron.set_text(expanded ? '▾' : '▸');
            schemeRevealer.set_reveal_child(expanded);
            if (GLib.getenv('CYIME_DEBUG_COLLAPSE')) {
                const rows = schemeContent.get_children();
                let mapped = 0;
                for (const r of rows) {
                    if (r.get_mapped())
                        mapped++;
                }
                printerr(`collapse: expanded=${expanded} ` +
                         `chevron=${schemeChevron.get_text()} ` +
                         `revealed=${schemeRevealer.get_reveal_child()} ` +
                         `rows=${rows.length} mapped=${mapped}`);
            }
        };
        // 供 CYIME_START_SCHEMES_EXPANDED 使用（自动化点击不可靠时的验证入口）
        globalThis.__cyimeSetSchemesExpanded = applySchemeExpanded;

        schemeHeader.connect('button-press-event', () => {
            applySchemeExpanded(!schemeExpanded);
            return true;
        });
        languageBody.pack_start(schemeSection, false, false, 0);


        // 方案包区已移除：CyIME 的 11 种输入法（10 种正式 + 九键）随包内置，
        // 装完即用；而能额外装的只有雾凇拼音，它服务的那些上游方案
        // （t9_pinyin、笔画、14 键）已经不在列表里、也选不到，留着这个入口
        // 只会让人以为装了能多出方案。需要上游方案的用户可以自行把方案文件
        // 放进 ~/.local/share/cyime-linux/rime 并改 default.yaml。

        // 中文输出：四个 Rime option，改开关即时生效（不用部署）。
        // 只有当前方案声明了对应 simplifier/filter 时才有可见效果：
        //   traditionalization    rime_ice 自带的 simplifier@traditionalize
        //   emoji                 rime_ice 自带的 simplifier@emoji
        //   cyime_symbol_names    CyIME 方案自带；rime_ice 需额外 patch
        //   cyime_greek_letters   CyIME 方案自带；rime_ice 需额外 patch
        languageBody.pack_start(label('中文输出', 'section-title'), false, false, 0);
        languageBody.pack_start(formCard([
            formRow('繁体输出', '候选与上屏都转台湾正体，五笔与仓颉不受影响。',
                makeSwitch(Boolean(config.engine.traditional), value => {
                    config.engine.traditional = value;
                    scheduleSave();
                })),
            formRow('打符号名出符号',
                '打「加号」「问号」时多出 +、？。需要方案声明 cyime_symbols'
                + '（CyIME 内置方案已声明，雾凇等上游方案需自行补 patch）。',
                makeSwitch(Boolean(config.engine.symbol_names), value => {
                    config.engine.symbol_names = value;
                    scheduleSave();
                })),
            formRow('希腊字母',
                '打希腊字母名时第 3 个候选出 θ Θ（xita、pi、alpha）。'
                + '需要方案声明 cyime_greek_letters。',
                makeSwitch(Boolean(config.engine.greek_letters), value => {
                    config.engine.greek_letters = value;
                    scheduleSave();
                })),
            // 这两项在 Rime 里是常开的，开关是「关闭」语义。
            formRow('时间日期候选',
                '打 rq / sj / xq 出当前日期、时间、星期。'
                + '雾凇方案用 lua 翻译器实现，关掉只在 CyIME 自带方案上有效。',
                makeSwitch(config.engine.date_time_candidates !== false, value => {
                    config.engine.date_time_candidates = value;
                    scheduleSave();
                })),
            formRow('v 模式',
                '全拼里打 v 开头进入数字与符号（v2 → 二 2️⃣ ²）。'
                + '由方案的 v_filter 提供，需要方案支持关闭。',
                makeSwitch(config.engine.v_mode !== false, value => {
                    config.engine.v_mode = value;
                    scheduleSave();
                })),
        ]), false, false, 0);

        fillSchemaCombo();
        // Widgets created after the window was first shown stay unmapped until
        // they are told otherwise; without this a rebuild leaves a blank page.
        // 折叠状态挂在 Revealer 的 reveal_child 上，show_all 不会动它，
        // 所以这里不需要再重新应用一遍。
        languageBody.show_all();
    };

    buildLanguagePage();
    pages.set('language', language);

    pages.set('smart', placeholderPage('智能联想', '整句联想与个人词频',
        '此功能尚未移植。\n\nWindows 版的联想开关、词频学习和个人词库入口已保留在同一分类下。'));
    pages.set('models', placeholderPage('模型管理', '离线语音与手写模型',
        '此功能尚未移植。\n\nLinux 端暂时只接入 Rime 文本输入；离线语音、手写和模型下载会在后续版本评估。'));
    pages.set('speech', placeholderPage('语音转文本', '本地语音识别与快捷键',
        '此功能尚未移植。\n\nWindows 版在这里管理语音模型和快捷键，Linux 端保留菜单入口。'));
    pages.set('devices', placeholderPage('手机与电脑互联', '扫码配对与剪贴板同步',
        '此功能尚未移植。\n\nWindows 版通过局域网扫码配对手机并同步剪贴板；Linux 端后续实现。'));

    // Clipboard sync over WebDAV. The remote file is clipboard/current.json
    // under the configured folder, the same layout the Android client uses, so
    // one account keeps the phone and this machine in step.
    const clipboard = makePage('剪贴板', '历史记录与固定内容');
    const clipboardBody = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    clipboard.pack_start(clipboardBody, false, false, 0);

    // Read/write the account file directly: it holds a password and must not go
    // through config.json (which the panel rewrites wholesale).
    const webdavPath = () => {
        const configHome = GLib.getenv('XDG_CONFIG_HOME') ||
            GLib.build_filenamev([GLib.get_home_dir(), '.config']);
        return GLib.build_filenamev([configHome, 'cyime-linux', 'webdav.json']);
    };

    const loadWebDav = () => {
        const empty = {
            mode: 'relay', enabled: false, url: '', user: '', password: '',
            folder: 'CyIME', group_id: '', relay_key: '', device_id: '',
            pull_seconds: 5,
        };
        try {
            const [ok, bytes] = GLib.file_get_contents(webdavPath());
            if (!ok || !bytes)
                return empty;
            const parsed = JSON.parse(new TextDecoder().decode(bytes));
            return Object.assign(empty, parsed);
        } catch (error) {
            return empty;
        }
    };

    const saveWebDav = (settings) => {
        const path = webdavPath();
        GLib.mkdir_with_parents(GLib.path_get_dirname(path), 0o700);
        const body = JSON.stringify(settings, null, 2) + '\n';
        // 0600: the file carries the WebDAV password.
        GLib.file_set_contents(path, body);
        GLib.chmod(path, 0o600);
    };

    // Clipboard history lives in the engine: it owns the poll loop that notices
    // new selections, so the panel drives it through the CLI instead of keeping a
    // second copy of the data.
    const historyCli = (args) => {
        const engine = GLib.getenv('CYIME_ENGINE') || 'cyime-linux-engine';
        try {
            const [ok, stdout] = GLib.spawn_sync(
                null, [engine, '--clipboard-history', ...args], null,
                GLib.SpawnFlags.SEARCH_PATH, null);
            if (!ok || !stdout)
                return null;
            return new TextDecoder().decode(stdout).trim();
        } catch (error) {
            logError(error);
            return null;
        }
    };

    const historySettings = () => {
        const raw = historyCli(['settings']);
        try {
            const parsed = raw ? JSON.parse(raw) : null;
            if (parsed) {
                // remote_limit arrived later than the other keys; keep a default
                // so an older settings file still works.
                if (typeof parsed.remote_limit !== 'number')
                    parsed.remote_limit = 100;
                return parsed;
            }
        } catch (error) {
            logError(error);
        }
        return { enabled: false, limit: 300, keep_days: 30, remote_limit: 100 };
    };

    const historyList = (query = '', pinnedOnly = false) => {
        const raw = historyCli(['list', query, pinnedOnly ? '1' : '0']);
        try {
            const parsed = raw ? JSON.parse(raw) : null;
            return Array.isArray(parsed) ? parsed : [];
        } catch (error) {
            logError(error);
            return [];
        }
    };

    const relativeTime = (stamp) => {
        if (!stamp)
            return '';
        const seconds = Math.max(0, Math.round((Date.now() - stamp) / 1000));
        if (seconds < 60)
            return '刚刚';
        if (seconds < 3600)
            return Math.floor(seconds / 60) + ' 分钟前';
        if (seconds < 86400)
            return Math.floor(seconds / 3600) + ' 小时前';
        return Math.floor(seconds / 86400) + ' 天前';
    };

    // One row: a caption on the left, an entry on the right. Entries are wide
    // enough for a Jianguoyun URL without the row growing a second line.
    const makeFieldRow = (caption, description, entry) => {
        const text = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        text.pack_start(label(caption), false, false, 0);
        if (description) {
            const hintLabel = label(description, 'form-desc');
            hintLabel.set_line_wrap(true);
            hintLabel.set_max_width_chars(38);
            text.pack_start(hintLabel, false, false, 0);
        }
        entry.set_valign(Gtk.Align.CENTER);
        entry.set_size_request(300, -1);
        const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
        row.get_style_context().add_class('form-row');
        row.pack_start(text, true, true, 0);
        row.pack_end(entry, false, false, 0);
        return row;
    };

    // Same shape as makeFieldRow but for a ComboBoxText, which sizes itself.
    const makeComboRow = (caption, description, combo) => {
        const text = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        text.pack_start(label(caption), false, false, 0);
        if (description) {
            const hintLabel = label(description, 'form-desc');
            hintLabel.set_line_wrap(true);
            hintLabel.set_max_width_chars(38);
            text.pack_start(hintLabel, false, false, 0);
        }
        combo.set_valign(Gtk.Align.CENTER);
        combo.set_size_request(120, -1);
        const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
        row.get_style_context().add_class('form-row');
        row.pack_start(text, true, true, 0);
        row.pack_end(combo, false, false, 0);
        return row;
    };

    const buildClipboardPage = () => {
        while (clipboardBody.get_children().length > 0)
            clipboardBody.remove(clipboardBody.get_children()[0]);

        const settings = loadWebDav();

        const urlEntry = new Gtk.Entry();
        urlEntry.set_text(settings.url || '');
        urlEntry.set_placeholder_text('https://dav.jianguoyun.com/dav/');

        const userEntry = new Gtk.Entry();
        userEntry.set_text(settings.user || '');
        userEntry.set_placeholder_text('登录邮箱');

        const passwordEntry = new Gtk.Entry();
        passwordEntry.set_visibility(false);
        passwordEntry.set_input_purpose(Gtk.InputPurpose.PASSWORD);
        // Show the stored password as dots; an untouched field keeps it.
        passwordEntry.set_text(settings.password || '');
        passwordEntry.set_placeholder_text('应用密码');

        const folderEntry = new Gtk.Entry();
        folderEntry.set_text(settings.folder || 'CyIME');
        folderEntry.set_placeholder_text('CyIME');

        const statusLabel = label('', 'form-desc');
        statusLabel.set_line_wrap(true);
        statusLabel.set_max_width_chars(60);

        // Relay mode: the sync code from another device is the key. Pasting one
        // fills group/key/url, which is what the phone's "扫码连接" does.
        // The import button is packed by makeFieldRow as its right-hand widget, so
        // this entry is not wrapped in a second container.
        // The field stays editable even after a code was imported: pasting a new
        // one is how the user switches group, so disabling it (and stuffing the
        // explanation in as its text) made "粘贴到这里" impossible to follow.
        const codeEntry = new Gtk.Entry();
        codeEntry.set_placeholder_text('cyime://relay?v=1&g=…&k=…&u=…');
        codeEntry.set_text('');
        const relayReady = Boolean(settings.group_id && settings.relay_key);

        const collect = () => ({
            mode: 'relay',
            enabled: enableSwitch.active,
            url: urlEntry.get_text().trim(),
            user: userEntry.get_text().trim(),
            password: passwordEntry.get_text(),
            folder: folderEntry.get_text().trim() || 'CyIME',
            group_id: settings.group_id || '',
            relay_key: settings.relay_key || '',
            device_id: settings.device_id || '',
            pull_seconds: 5,
        });

        // The switch owns its own click handling and reports the new state.
        let pendingSave = null;
        const enableSwitch = new WindowsSwitch(settings.enabled, () => {
            if (pendingSave !== null)
                GLib.source_remove(pendingSave);
            // Debounce: persist once the click has been applied.
            pendingSave = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 60, () => {
                pendingSave = null;
                saveWebDav(collect());
                statusLabel.set_text('已保存');
                return GLib.SOURCE_REMOVE;
            });
        });
        const enableRow = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
        enableRow.get_style_context().add_class('form-row');
        const enableText = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        enableText.pack_start(label('启用剪贴板同步'), false, false, 0);
        const enableHint = label('把复制的文字同步到 WebDAV，手机和这台电脑共用同一份。默认关闭。', 'form-desc');
        enableHint.set_line_wrap(true);
        enableHint.set_max_width_chars(46);
        enableText.pack_start(enableHint, false, false, 0);
        enableRow.pack_start(enableText, true, true, 0);
        enableRow.pack_end(enableSwitch.widget, false, false, 0);

        const persist = () => {
            saveWebDav(collect());
            statusLabel.set_text('已保存');
        };

        const testButton = new Gtk.Button({ label: '测试连接', valign: Gtk.Align.CENTER });
        testButton.get_style_context().add_class('action-button');
        testButton.connect('clicked', () => {
            // Persist first: the engine reads the account from this file, and a
            // test that used stale settings would be misleading.
            saveWebDav(collect());
            statusLabel.set_text('正在连接…');
            const engine = GLib.getenv('CYIME_ENGINE') || 'cyime-linux-engine';
            GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
                try {
                    const [ok, stdout, stderr] = GLib.spawn_sync(
                        null, [engine, '--webdav-test'], null,
                        GLib.SpawnFlags.SEARCH_PATH, null);
                    const message = ok
                        ? '连接成功'
                        : (stderr && stderr.length
                            ? new TextDecoder().decode(stderr).trim()
                            : '连接失败');
                    statusLabel.set_text(message);
                } catch (error) {
                    statusLabel.set_text(String(error));
                }
                return GLib.SOURCE_REMOVE;
            });
        });

        for (const entry of [urlEntry, userEntry, passwordEntry, folderEntry])
            entry.connect('changed', () => statusLabel.set_text(''));

        const saveButton = new Gtk.Button({ label: '保存', valign: Gtk.Align.CENTER });
        saveButton.get_style_context().add_class('action-button');
        saveButton.connect('clicked', persist);

        // Importing a code goes through the engine so the URI parsing lives in
        // one place (relay.cpp), not duplicated in JS.
        const importButton = new Gtk.Button({ label: '导入', valign: Gtk.Align.CENTER });
        importButton.get_style_context().add_class('action-button');
        importButton.connect('clicked', () => {
            const code = codeEntry.get_text().trim();
            if (!code.startsWith('cyime://relay?')) {
                statusLabel.set_text('请粘贴以 cyime://relay? 开头的同步码');
                return;
            }
            const engine = GLib.getenv('CYIME_ENGINE') || 'cyime-linux-engine';
            try {
                const [ok, stdout, stderr] = GLib.spawn_sync(
                    null, [engine, '--relay-import', code], null,
                    GLib.SpawnFlags.SEARCH_PATH, null);
                if (ok) {
                    statusLabel.set_text('同步码已导入，请填写账号密码后保存');
                    GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
                        buildClipboardPage();
                        return GLib.SOURCE_REMOVE;
                    });
                } else {
                    statusLabel.set_text(stderr && stderr.length
                        ? new TextDecoder().decode(stderr).trim()
                        : '同步码解析失败');
                }
            } catch (error) {
                statusLabel.set_text(String(error));
            }
        });

        // One row: the entry plus its import button on the right.
        const codeRow = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        codeRow.pack_start(codeEntry, true, true, 0);
        codeRow.pack_end(importButton, false, false, 0);

        const makeCodeRow = () => {
            const text = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
            text.pack_start(label('同步码'), false, false, 0);
            const hintLabel = label(relayReady
                ? '已与手机同组。粘贴新的同步码可换组。'
                : '在手机「剪贴板同步」里点「显示同步码」，粘贴到这里', 'form-desc');
            hintLabel.set_line_wrap(true);
            hintLabel.set_max_width_chars(38);
            text.pack_start(hintLabel, false, false, 0);
            codeRow.set_valign(Gtk.Align.CENTER);
            const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
            row.get_style_context().add_class('form-row');
            row.pack_start(text, true, true, 0);
            row.pack_end(codeRow, false, false, 0);
            return row;
        };

        const actionRow = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        actionRow.get_style_context().add_class('form-row');
        actionRow.pack_start(statusLabel, true, true, 0);
        actionRow.pack_end(saveButton, false, false, 0);
        actionRow.pack_end(testButton, false, false, 0);

        clipboardBody.pack_start(label('历史记录', 'section-title'), false, false, 0);

        const historyState = historySettings();
        let historyQuery = '';
        let historyPinnedOnly = false;

        const historySwitch = new WindowsSwitch(historyState.enabled, () => {
            historyCli(['set-settings', historySwitch.active ? '1' : '0',
                        String(historyState.limit), String(historyState.keep_days),
                        String(historyState.remote_limit)]);
            buildClipboardPage();
        });
        const historyToggleRow = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
        historyToggleRow.get_style_context().add_class('form-row');
        const historyToggleText = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
        historyToggleText.pack_start(label('保存剪贴板历史'), false, false, 0);
        const historyToggleHint = label('开启后记录新复制的文字；仅在本机加密保存，可随时清空。', 'form-desc');
        historyToggleHint.set_line_wrap(true);
        historyToggleHint.set_max_width_chars(46);
        historyToggleText.pack_start(historyToggleHint, false, false, 0);
        historyToggleRow.pack_start(historyToggleText, true, true, 0);
        historyToggleRow.pack_end(historySwitch.widget, false, false, 0);

        // Limits are pickers rather than free text so the values stay in range.
        const limitCombo = new Gtk.ComboBoxText();
        limitCombo.get_style_context().add_class('combo');
        for (const value of [50, 100, 200, 300, 500, 1000]) {
            limitCombo.append_text(String(value));
            if (value === historyState.limit)
                limitCombo.set_active_id(String(value));
        }
        limitCombo.set_active(limitCombo.active < 0 ? 3 : limitCombo.active);
        limitCombo.connect('changed', () => {
            historyState.limit = parseInt(limitCombo.get_active_text(), 10) || 300;
            historyCli(['set-settings', historyState.enabled ? '1' : '0',
                        String(historyState.limit), String(historyState.keep_days),
                        String(historyState.remote_limit)]);
        });

        const keepCombo = new Gtk.ComboBoxText();
        keepCombo.get_style_context().add_class('combo');
        const keepChoices = [[7, '7 天'], [30, '30 天'], [90, '90 天'], [0, '永久']];
        for (const [value, text] of keepChoices)
            keepCombo.append_text(text);
        const keepIndex = Math.max(0, keepChoices.findIndex(([value]) => value === historyState.keep_days));
        keepCombo.set_active(keepIndex);
        keepCombo.connect('changed', () => {
            historyState.keep_days = keepChoices[keepCombo.active] ? keepChoices[keepCombo.active][0] : 30;
            historyCli(['set-settings', historyState.enabled ? '1' : '0',
                        String(historyState.limit), String(historyState.keep_days),
                        String(historyState.remote_limit)]);
        });

        // "保存的文字" is its own card with its own title, matching Windows: the
        // search field, the filters and the rows all live inside it, not inside
        // the 历史记录 card above.
        const historyListBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        // Hashes ticked with the row checkboxes. Kept outside the rebuild so a
        // filter change or a pin does not silently drop the selection.
        const selected = new Set();

        // Windows shows this bar only while something is ticked.
        const selectionBar = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        selectionBar.get_style_context().add_class('history-toolbar');
        const selectedLabel = label('');
        const clearSelectionButton = new Gtk.Button({ label: '取消选择', valign: Gtk.Align.CENTER });
        clearSelectionButton.get_style_context().add_class('action-button');
        const deleteSelectedButton = new Gtk.Button({ label: '删除所选', valign: Gtk.Align.CENTER });
        deleteSelectedButton.get_style_context().add_class('action-button');
        selectionBar.pack_start(selectedLabel, true, true, 0);
        selectionBar.pack_end(deleteSelectedButton, false, false, 0);
        selectionBar.pack_end(clearSelectionButton, false, false, 0);

        clearSelectionButton.connect('clicked', () => {
            selected.clear();
            rebuildHistoryList();
        });
        deleteSelectedButton.connect('clicked', () => {
            if (selected.size === 0) {
                return;
            }
            historyCli(['remove-many', ...selected]);
            selected.clear();
            rebuildHistoryList();
        });

        const rebuildHistoryList = () => {
            while (historyListBox.get_children().length > 0)
                historyListBox.remove(historyListBox.get_children()[0]);

            // Drop ticks for entries that no longer exist (deleted elsewhere).
            const visible = historyList(historyQuery, historyPinnedOnly);
            const visibleHashes = new Set(visible.map((e) => e.hash));
            for (const hash of [...selected]) {
                if (!visibleHashes.has(hash))
                    selected.delete(hash);
            }

            selectedLabel.set_text('已选 ' + selected.size + ' 条');
            // show_all() on the card later would re-show a hidden bar, so the
            // bar is kept in the layout and only its visibility is toggled after
            // the card is shown.
            selectionBar.set_no_show_all(selected.size === 0);
            if (selected.size === 0) {
                selectionBar.hide();
            } else {
                selectionBar.set_no_show_all(false);
                selectionBar.show_all();
            }

            const rows = visible;
            if (rows.length === 0) {
                const empty = label(historyState.enabled
                    ? (historyPinnedOnly ? '还没有固定的文字。' : '还没有历史记录。复制一段文字试试。')
                    : '历史记录未开启。打开上面的开关后，新复制的文字会出现在这里。',
                    'form-desc');
                const holder = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
                holder.get_style_context().add_class('history-row-wrap');
                holder.pack_start(empty, false, false, 0);
                historyListBox.pack_start(holder, false, false, 0);
            } else {
                for (const entry of rows) {
                    const row = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 12 });
                    row.get_style_context().add_class('history-row-wrap');
                    if (selected.has(entry.hash))
                        row.get_style_context().add_class('history-row-selected');

                    const check = new Gtk.CheckButton();
                    check.set_valign(Gtk.Align.CENTER);
                    check.set_active(selected.has(entry.hash));
                    check.connect('toggled', () => {
                        if (check.get_active())
                            selected.add(entry.hash);
                        else
                            selected.delete(entry.hash);
                        selectedLabel.set_text('已选 ' + selected.size + ' 条');
                        if (selected.size > 0) {
                            selectionBar.set_no_show_all(false);
                            selectionBar.show_all();
                        } else {
                            selectionBar.set_no_show_all(true);
                            selectionBar.hide();
                        }
                        if (check.get_active())
                            row.get_style_context().add_class('history-row-selected');
                        else
                            row.get_style_context().remove_class('history-row-selected');
                    });

                    const preview = entry.text.replace(/\s+/g, ' ');
                    const title = preview.length > 52 ? preview.slice(0, 52) + '…' : preview;
                    const textBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 2 });
                    const titleLabel = label(title);
                    titleLabel.set_ellipsize(3);  // Pango.EllipsizeMode.END
                    titleLabel.set_max_width_chars(52);
                    textBox.pack_start(titleLabel, false, false, 0);
                    // Windows prints the timestamp as MM-DD HH:MM, not "3 分钟前".
                    const when = new Date(entry.stamp || Date.now());
                    const pad = (n) => String(n).padStart(2, '0');
                    const stampText = pad(when.getMonth() + 1) + '-' + pad(when.getDate()) +
                        ' ' + pad(when.getHours()) + ':' + pad(when.getMinutes());
                    const meta = [stampText];
                    if (entry.source && entry.source !== 'local')
                        meta.push('来自 ' + entry.source);
                    textBox.pack_start(label(meta.join('  '), 'form-desc'), false, false, 0);

                    // An EventBox captures the click across the whole text area; a
                    // GtkButton wrapping a Box leaves the label area inert.
                    const clickArea = new Gtk.EventBox();
                    clickArea.get_style_context().add_class('history-row');
                    clickArea.add(textBox);
                    clickArea.connect('button-press-event', () => {
                        // GJS exposes Gdk.SELECTION_CLIPBOARD as undefined; the
                        // atom has to be interned by name.
                        const clipboard = Gtk.Clipboard.get(
                            Gdk.Atom.intern('CLIPBOARD', false));
                        clipboard.set_text(entry.text, -1);
                        // store() hands ownership to the clipboard manager so the
                        // text survives this window closing.
                        clipboard.store();
                        return false;
                    });

                    // Four icon actions, the same set Windows shows per row.
                    const makeIconButton = (icon, tooltip, handler) => {
                        const image = imageFromFile(
                            GLib.build_filenamev([ICON_DIR, icon + '.svg']), 16);
                        const button = new Gtk.Button({ valign: Gtk.Align.CENTER });
                        button.get_style_context().add_class('icon-button');
                        button.set_tooltip_text(tooltip);
                        button.set_image(image);
                        button.connect('clicked', handler);
                        return button;
                    };

                    const copyButton = makeIconButton('copy', '复制到剪贴板', () => {
                        const clipboard = Gtk.Clipboard.get(
                            Gdk.Atom.intern('CLIPBOARD', false));
                        clipboard.set_text(entry.text, -1);
                        clipboard.store();
                    });
                    const pinButton = makeIconButton('pin',
                        entry.pinned ? '取消固定' : '固定',
                        () => {
                            historyCli(['pin', entry.hash, entry.pinned ? '0' : '1']);
                            rebuildHistoryList();
                        });
                    const editButton = makeIconButton('edit', '编辑后另存为一条', () => {
                        showEditDialog(entry.text, (edited) => {
                            historyCli(['record', edited]);
                            rebuildHistoryList();
                        });
                    });
                    const deleteButton = makeIconButton('delete', '删除这一条', () => {
                        historyCli(['remove', entry.hash]);
                        rebuildHistoryList();
                    });

                    const actions = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 2 });
                    actions.set_valign(Gtk.Align.CENTER);
                    for (const b of [copyButton, pinButton, editButton, deleteButton])
                        actions.pack_start(b, false, false, 0);

                    row.pack_start(check, false, false, 0);
                    row.pack_start(clickArea, true, true, 0);
                    row.pack_end(actions, false, false, 0);
                    historyListBox.pack_start(row, false, false, 0);
                }
            }
            historyListBox.show_all();
        };

        const filterAll = new Gtk.Button({ label: '全部', valign: Gtk.Align.CENTER });
        filterAll.get_style_context().add_class('action-button');
        filterAll.connect('clicked', () => { historyPinnedOnly = false; rebuildHistoryList(); });
        const filterPinned = new Gtk.Button({ label: '已固定', valign: Gtk.Align.CENTER });
        filterPinned.get_style_context().add_class('action-button');
        filterPinned.connect('clicked', () => { historyPinnedOnly = true; rebuildHistoryList(); });

        // Search sits in the toolbar and filters as you type; the list is small
        // enough that a full rebuild per keystroke is fine. Windows keeps this
        // field 38px tall, so the theme's default height is overridden.
        //
        // Width: a fixed 358px here (the Windows measurement) plus four buttons
        // pushed this row's minimum to 769px, which then forced the whole window
        // to 1210 logical px — wider than a 1440x900 workspace at 2x scale, so the
        // window got clipped off-screen. A width *request* is a minimum in GTK, so
        // the field now only asks for a small floor and expands into the leftover
        // space instead.
        const historySearch = new Gtk.Entry();
        historySearch.set_placeholder_text('搜索保存的文字');
        historySearch.get_style_context().add_class('history-search');
        historySearch.set_size_request(160, 38);
        historySearch.set_hexpand(true);
        historySearch.connect('changed', () => {
            historyQuery = historySearch.get_text();
            rebuildHistoryList();
        });

        const addButton = new Gtk.Button({ label: '添加当前剪贴板', valign: Gtk.Align.CENTER });
        addButton.get_style_context().add_class('action-button');
        addButton.connect('clicked', () => {
            const clipboard = Gtk.Clipboard.get(Gdk.Atom.intern('CLIPBOARD', false));
            const text = clipboard.wait_for_text();
            if (!text) {
                return;
            }
            // Recording needs history on; the engine drops the call otherwise.
            historyCli(['record', text]);
            rebuildHistoryList();
        });

        const clearButton = new Gtk.Button({ label: '清空未固定', valign: Gtk.Align.CENTER });
        clearButton.get_style_context().add_class('action-button');
        clearButton.connect('clicked', () => {
            historyCli(['clear']);
            rebuildHistoryList();
        });

        const historyToolbar = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 8 });
        historyToolbar.get_style_context().add_class('history-toolbar');
        // expand=true on the entry: the buttons keep their natural size and the
        // search field absorbs whatever width is left.
        historyToolbar.pack_start(historySearch, true, true, 0);
        historyToolbar.pack_end(clearButton, false, false, 0);
        historyToolbar.pack_end(addButton, false, false, 0);
        historyToolbar.pack_end(filterPinned, false, false, 0);
        historyToolbar.pack_end(filterAll, false, false, 0);

        clipboardBody.pack_start(formCard([
            historyToggleRow,
            makeComboRow('数量上限', '固定内容也计入上限，但清理时不会被删掉。从手机、平板同步来的文字另有上限，不会挤掉本机复制的内容。', limitCombo),
            makeComboRow('保留时间', '固定内容不过期；到期的历史会自动清理。', keepCombo),
        ]), false, false, 0);

        // Windows splits this into its own titled card: the toolbar and the rows
        // belong to "保存的文字", not to the settings card above.
        clipboardBody.pack_start(label('保存的文字', 'section-title'), false, false, 0);
        const historyCard = formCard([historyToolbar, selectionBar, historyListBox]);
        clipboardBody.pack_start(historyCard, false, false, 0);
        rebuildHistoryList();

        clipboardBody.pack_start(label('WebDAV', 'section-title'), false, false, 0);
        clipboardBody.pack_start(formCard([
            enableRow,
            makeCodeRow(),
            makeFieldRow('服务器地址', '坚果云：https://dav.jianguoyun.com/dav/', urlEntry),
            makeFieldRow('账号', '坚果云填登录邮箱', userEntry),
            makeFieldRow('密码', '坚果云在「安全选项 → 第三方应用管理」生成', passwordEntry),
            makeFieldRow('文件夹', '仅明文模式使用；同步码模式固定为 CyIME-Sync', folderEntry),
            actionRow,
        ]), false, false, 0);

        // form-note carries the 12px gap the cards use between each other; a
        // placeholder-note straight after a card otherwise touches its rounded
        // bottom edge. label() takes one class, so the gap lives on a wrapper.
        const note = label(
            '同步码模式与手机、Windows 端一致：每台设备只写自己那一个加密文件 ' +
            'CyIME-Sync/<组>/clip/<设备>.cyr，网盘上只有密文，换台机器不粘贴同步码读不到。' +
            '账号和组密钥只存在本机 ~/.config/cyime-linux/webdav.json（权限 0600），不进 config.json。',
            'placeholder-note');
        note.set_line_wrap(true);
        const noteBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        noteBox.get_style_context().add_class('form-note');
        noteBox.pack_start(note, false, false, 0);
        clipboardBody.pack_start(noteBox, false, false, 0);

        // Widgets created after the window was first shown stay unmapped until
        // told otherwise; without this a rebuild leaves a blank page.
        clipboardBody.show_all();
        // show_all() maps every child, including the selection bar that only
        // belongs on screen while something is ticked.
        rebuildHistoryList();
    };

    buildClipboardPage();
    pages.set('clipboard', clipboard);

    // ── 备份与恢复 ───────────────────────────────────────────────────────────
    let backupBusy = false;
    let backupMessage = '';

    const backupStamp = () => {
        const now = new Date();
        const pad = n => String(n).padStart(2, '0');
        return `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}` +
            `-${pad(now.getHours())}${pad(now.getMinutes())}`;
    };

    const chooseBackupSavePath = () => {
        const dialog = new Gtk.FileChooserDialog({
            title: '导出备份',
            transient_for: mainWindow,
            modal: true,
            action: Gtk.FileChooserAction.SAVE,
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('保存', Gtk.ResponseType.ACCEPT);
        dialog.set_do_overwrite_confirmation(true);
        dialog.set_current_name(`CyIME-backup-${backupStamp()}.zip`);
        let path = null;
        if (dialog.run() === Gtk.ResponseType.ACCEPT) {
            path = dialog.get_filename();
            if (path && !/\.zip$/i.test(path))
                path += '.zip';
        }
        dialog.destroy();
        return path;
    };

    const chooseBackupOpenPath = () => {
        const dialog = new Gtk.FileChooserDialog({
            title: '选择备份并恢复',
            transient_for: mainWindow,
            modal: true,
            action: Gtk.FileChooserAction.OPEN,
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('打开', Gtk.ResponseType.ACCEPT);
        const zip = new Gtk.FileFilter();
        zip.set_name('CyIME 备份（*.zip）');
        zip.add_pattern('*.zip');
        dialog.add_filter(zip);
        const all = new Gtk.FileFilter();
        all.set_name('所有文件');
        all.add_pattern('*');
        dialog.add_filter(all);
        let path = null;
        if (dialog.run() === Gtk.ResponseType.ACCEPT)
            path = dialog.get_filename();
        dialog.destroy();
        return path;
    };

    const reloadConfigAfterBackupRestore = () => {
        try {
            const fresh = loadConfig();
            for (const key of Object.keys(DEFAULT_CONFIG)) {
                if (key in fresh)
                    config[key] = cloneJson(fresh[key]);
            }
            // 关键：更新三路合并的基线，否则面板下一次保存会把恢复前的
            // 内存值当成「用户改过的字段」覆盖回磁盘上的恢复结果。
            baselineConfig = cloneJson(config);
            applyTheme(config);
        } catch (error) {
            logError(error);
        }
    };

    const runBackupCommand = (args, busyText, done) => {
        if (backupBusy)
            return;
        backupBusy = true;
        backupMessage = busyText;
        buildBackupPage();
        runEngineAsync(args, (ok, stdout, stderr) => {
            backupBusy = false;
            done(ok, stdout || '', stderr || '');
            buildBackupPage();
        });
    };

    const exportBackupAction = () => {
        if (backupBusy)
            return;
        const path = chooseBackupSavePath();
        if (!path)
            return;
        const personal = Boolean(config.backup && config.backup.include_personal);
        runBackupCommand(['--backup', 'export', path, personal ? '1' : '0'], '正在导出备份…',
            (ok, stdout, stderr) => {
                if (!ok) {
                    backupMessage = '导出失败：' + (lastLine(stderr) || lastLine(stdout) || '未知错误');
                    return;
                }
                const result = parseCommandJson(stdout);
                const extra = result && result.includes_personal ? '（含个人词库与学习数据）' : '';
                backupMessage = `已导出备份${extra}到 ${path}`;
            });
    };

    const restoreBackupAction = () => {
        if (backupBusy)
            return;
        const path = chooseBackupOpenPath();
        if (!path)
            return;
        const dialog = new Gtk.MessageDialog({
            transient_for: mainWindow,
            modal: true,
            message_type: Gtk.MessageType.QUESTION,
            buttons: Gtk.ButtonsType.NONE,
            text: '恢复这个备份？',
            secondary_text: '恢复前会自动备份当前配置。配置和我的短语按备份恢复；个人词库与学习数据会与本机合并。',
        });
        dialog.add_button('取消', Gtk.ResponseType.CANCEL);
        dialog.add_button('恢复', Gtk.ResponseType.OK);
        const response = dialog.run();
        dialog.destroy();
        if (response !== Gtk.ResponseType.OK)
            return;
        runBackupCommand(['--backup', 'restore', path], '正在恢复备份，编译词库时请暂缓输入…',
            (ok, stdout, stderr) => {
                if (!ok) {
                    backupMessage = '恢复失败：' + (lastLine(stderr) || lastLine(stdout) || '未知错误');
                    return;
                }
                const result = parseCommandJson(stdout);
                reloadConfigAfterBackupRestore();
                let message = '恢复完成';
                if (result && result.includes_personal)
                    message += `，已与本机合并 ${result.userdbs_merged || 0} 个学习词库`;
                if (result && result.auto_backup)
                    message += `；恢复前的配置已自动备份到 ${result.auto_backup}`;
                backupMessage = message;
            });
    };

    const backupPage = makePage('备份与恢复', '配置与自定义短语的本地备份');
    const backupBody = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
    backupPage.pack_start(backupBody, false, false, 0);

    const buildBackupPage = () => {
        while (backupBody.get_children().length > 0)
            backupBody.remove(backupBody.get_children()[0]);

        if (backupMessage) {
            const message = label(backupMessage, 'form-desc');
            message.set_line_wrap(true);
            message.set_max_width_chars(90);
            message.set_selectable(true);
            message.set_margin_top(2);
            message.set_margin_bottom(8);
            backupBody.pack_start(message, false, false, 0);
        }

        backupBody.pack_start(label('配置备份', 'section-title'), false, false, 0);
        const configCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        configCard.get_style_context().add_class('card-list');

        const exportButton = new Gtk.Button({ label: '导出备份' });
        exportButton.get_style_context().add_class('action-button');
        exportButton.connect('clicked', () => exportBackupAction());
        if (backupBusy)
            exportButton.set_sensitive(false);
        configCard.pack_start(formRow('导出配置和短语',
            '键盘、主题、候选设置与自定义短语；不包含剪贴板、模型文件或连接凭据。',
            exportButton), false, false, 0);

        const personalSwitch = makeSwitch(
            Boolean(config.backup && config.backup.include_personal), active => {
                if (!config.backup)
                    config.backup = { include_personal: true };
                config.backup.include_personal = active;
                scheduleSave();
            });
        if (backupBusy)
            personalSwitch.set_sensitive(false);
        configCard.pack_start(formRow('包含个人词库与学习数据',
            '导出时一并带上扩展词库（含编辑与词频）、打字时的选词记录（学到的词和常用顺序）和联想学习。恢复时与本机合并，换电脑后学过的词还在。',
            personalSwitch), false, false, 0);

        const restoreButton = new Gtk.Button({ label: '选择备份并恢复' });
        restoreButton.get_style_context().add_class('action-button');
        restoreButton.connect('clicked', () => restoreBackupAction());
        if (backupBusy)
            restoreButton.set_sensitive(false);
        configCard.pack_start(formRow('恢复已有备份',
            '兼容之前导出的配置备份，恢复前自动备份当前配置。',
            restoreButton), false, false, 0);
        backupBody.pack_start(configCard, false, false, 0);

        backupBody.pack_start(label('其他数据', 'section-title'), false, false, 0);
        const otherCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        otherCard.get_style_context().add_class('card-list');
        const dictionaryButton = new Gtk.Button({ label: '词库管理' });
        dictionaryButton.get_style_context().add_class('action-button');
        dictionaryButton.connect('clicked', () => selectPage('dictionary'));
        otherCard.pack_start(formRow('词库与学习记录',
            '也可在各自管理页面单独导出和恢复。',
            dictionaryButton), false, false, 0);
        const learningButton = new Gtk.Button({ label: '学习管理' });
        learningButton.get_style_context().add_class('action-button');
        learningButton.set_tooltip_text('学习管理页面（智能联想）仍在移植中');
        learningButton.connect('clicked', () => selectPage('smart'));
        otherCard.pack_start(formRow('联想学习', '个人学习记录单独管理。',
            learningButton), false, false, 0);
        backupBody.pack_start(otherCard, false, false, 0);

        backupBody.pack_start(label('开发状态', 'section-title'), false, false, 0);
        const cloudCard = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 0 });
        cloudCard.get_style_context().add_class('card-list');
        cloudCard.pack_start(formTextRow('云备份', '尚未接入云端备份服务。'), false, false, 0);
        backupBody.pack_start(cloudCard, false, false, 0);
        backupBody.show_all();
    };

    buildBackupPage();
    pages.set('backup', backupPage);
    pages.set('extensions', placeholderPage('扩展与插件', '方案、模型与插件管理',
        '此功能尚未移植。\n\nWindows 版的方案、模型和插件市场入口已保留；Linux 端后续接入。'));

    const about = makePage('关于 CyIME', '非官方 Linux 移植');
    const aboutBox = new Gtk.Box({ orientation: Gtk.Orientation.VERTICAL, spacing: 8 });
    aboutBox.get_style_context().add_class('placeholder-note');
    const aboutTitle = label('CyIME Linux', 'card-title');
    aboutBox.pack_start(aboutTitle, false, false, 0);
    const aboutText = label(
        '基于 CyIME 的非官方 Linux 移植，遵循 GPL-3.0。\n' +
        '上游：https://github.com/Cyletix/CyIME\n' +
        '本仓库：https://github.com/Blade-gen/CyIME-linux\n\n' +
        '本项目与 Cyletix 及 CyIME 官方无关，不代表官方发布。\n' +
        '当前为 M3 开发版，功能和稳定性仍在完善。', 'about-text');
    aboutText.set_selectable(true);
    aboutText.set_line_wrap(true);
    aboutBox.pack_start(aboutText, false, false, 0);
    about.pack_start(aboutBox, false, false, 0);
    pages.set('about', about);

    // Sidebar rows in exact Windows order.
    for (const item of NAV_ITEMS) {
        const row = new Gtk.ListBoxRow();
        row.get_style_context().add_class('nav-row');
        const box = new Gtk.Box({ orientation: Gtk.Orientation.HORIZONTAL, spacing: 18 });
        box.get_style_context().add_class('nav-box');
        box.pack_start(iconImage(item.icon, 18), false, false, 0);
        const navLabel = label(item.label, 'nav-label');
        box.pack_start(navLabel, true, true, 0);
        // Short accent bar for the selected row. It is an overlay child because a
        // CSS border can only span the full row height and would also shift the
        // row content when it appears.
        const indicator = new Gtk.Box();
        indicator.get_style_context().add_class('nav-indicator');
        indicator.set_size_request(3, 18);
        indicator.set_halign(Gtk.Align.START);
        indicator.set_valign(Gtk.Align.CENTER);
        const overlay = new Gtk.Overlay();
        overlay.add(box);
        overlay.add_overlay(indicator);
        row.add(overlay);
        navList.add(row);
        navRows.set(item.id, row);
        navBoxes.set(item.id, box);
        navLabels.set(item.id, navLabel);
        navIndicators.set(item.id, indicator);
        stack.add_named(makePageScroller(pages.get(item.id)), item.id);
    }

    // The accent bar lives in an overlay child, so :selected on the row does not
    // reach it through CSS; drive it with an explicit class instead.
    const applyIndicator = row => {
        for (const [id, candidateRow] of navRows) {
            const indicator = navIndicators.get(id);
            if (!indicator)
                continue;
            if (candidateRow === row)
                indicator.get_style_context().add_class('active');
            else
                indicator.get_style_context().remove_class('active');
        }
    };

    navList.connect('row-selected', (_box, row) => {
        if (!row)
            return;
        applyIndicator(row);
        for (const [id, candidateRow] of navRows) {
            if (candidateRow === row) {
                stack.set_visible_child_name(id);
                break;
            }
        }
    });

    // 开发用：CYIME_START_PAGE=language 直接打开某一页。
    // 自动化点击在这个 GTK 环境里不稳定，靠它才能在真实面板上验证某一页的行为。
    //
    // 只切 stack，不动 navList 的选中态：早期版本还调了 navList.select_row()，
    // 那会触发 applyIndicator → gtk_box_pack 重新 pack 一个已经有父节点的
    // 指示条，GTK 报 assertion failed 并且页面切不过去。
    {
        const startPage = GLib.getenv('CYIME_START_PAGE');
        if (startPage && pages.has(startPage)) {
            // stack 在窗口 map 之前调用 set_visible_child_name 不生效（子页还没
            // 被 realize），current 会停在 null。等一次主循环再切。
            GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
                stack.set_visible_child_name(startPage);
                if (GLib.getenv('CYIME_DEBUG_COLLAPSE')) {
                    printerr(`start_page: requested=${startPage} ` +
                             `current=${stack.get_visible_child_name()}`);
                }
                // 开发用：CYIME_START_SCHEMES_EXPANDED=1 让方案列表默认展开，
                // 用来在无法可靠点击时验证 Revealer 的行为。
                if (GLib.getenv('CYIME_START_SCHEMES_EXPANDED')) {
                    const fn = globalThis.__cyimeSetSchemesExpanded;
                    if (typeof fn === 'function') {
                        fn(true);
                        printerr('start_page: schemes expanded via env');
                    } else {
                        printerr('start_page: expand hook missing');
                    }
                }
                return GLib.SOURCE_REMOVE;
            });
        } else if (startPage) {
            printerr(`start_page: '${startPage}' not in pages`);
        }
    }

    search.connect('changed', () => {
        const query = search.get_text().trim().toLowerCase();
        let firstVisible = null;
        for (const item of NAV_ITEMS) {
            const row = navRows.get(item.id);
            const visible = query === '' || item.label.toLowerCase().includes(query);
            row.set_visible(visible);
            if (visible && !firstVisible)
                firstVisible = row;
        }
        if (firstVisible)
            navList.select_row(firstVisible);
    });

    const firstRow = navRows.get('home');
    if (firstRow) {
        navList.select_row(firstRow);
        applyIndicator(firstRow);
        navList.grab_focus();
    }

    themeProvider = new Gtk.CssProvider();
    Gtk.StyleContext.add_provider_for_screen(
        Gdk.Screen.get_default(),
        themeProvider,
        Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION + 1);
    applyTheme(config);

    return window;
}

app.connect('activate', () => {
    if (mainWindow) {
        mainWindow.present();
        return;
    }

    const config = loadConfig();
    currentConfig = config;
    baselineConfig = cloneJson(config);
    let saveSource = 0;
    const saveNow = () => {
        if (saveSource) {
            GLib.source_remove(saveSource);
            saveSource = 0;
        }
        saveConfig(config);
        if (saveStateHook)
            saveStateHook();
    };
    const scheduleSave = () => {
        if (saveSource)
            GLib.source_remove(saveSource);
        saveSource = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 180, () => {
            saveSource = 0;
            saveConfig(config);
            if (saveStateHook)
                saveStateHook();
            return GLib.SOURCE_REMOVE;
        });
    };

    const baseProvider = new Gtk.CssProvider();
    try {
        baseProvider.load_from_path(STYLE_PATH);
    } catch (error) {
        logError(error);
    }
    Gtk.StyleContext.add_provider_for_screen(
        Gdk.Screen.get_default(),
        baseProvider,
        Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION);

    mainWindow = buildWindow(app, config, scheduleSave);
    mainWindow.connect('destroy', () => {
        saveNow();
        mainWindow = null;
        currentSelectPage = null;
    });
    mainWindow.show_all();
    if (navFocusWidget)
        mainWindow.set_focus(navFocusWidget);
    GLib.idle_add(GLib.PRIORITY_DEFAULT_IDLE, () => {
        if (navFocusWidget)
            mainWindow.set_focus(navFocusWidget);
        return GLib.SOURCE_REMOVE;
    });
});

app.run([GLib.get_prgname()]);
