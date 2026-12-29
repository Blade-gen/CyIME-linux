// SPDX-License-Identifier: GPL-3.0-only
//
// CyIME-linux: unofficial Linux port of CyIME.
// M1 skeleton: IBus engine backed by librime. Candidate rendering is still
// handled by the surrounding IBus panel; the custom GTK3 window arrives in M2.

#include "candidate_window.h"
#include "backup.h"
#include "clipboard_history.h"
#include "clipboard_sync.h"
#include "config.h"
#include "logging.h"
#include "punctuation.h"
#include "relay.h"
#include "schemes.h"
#include "rime_engine.h"
#include "wordbook.h"

#include <ibus.h>
#include <giomm.h>
#include <nlohmann/json.hpp>

#include <cstdio>

#include <gtkmm.h>
#include <unistd.h>
#include <cstring>
#include <memory>

typedef struct _CyimeEngine {
    IBusEngine parent;
} CyimeEngine;

typedef struct _CyimeEngineClass {
    IBusEngineClass parent;
} CyimeEngineClass;

G_DEFINE_TYPE(CyimeEngine, cyime_engine, IBUS_TYPE_ENGINE)

static RimeEngine *g_rime = nullptr;
static AppConfig g_config;
// True when the `t9` schema is actually installed, so the numpad switch cannot
// point Rime at a schema that does not exist.
static bool g_numpad_t9_enabled = false;
static Glib::RefPtr<Gio::FileMonitor> g_config_monitor;
static IBusEngine *g_engine = nullptr;
static std::unique_ptr<CandidateWindow> g_candidate_window;
static std::unique_ptr<ClipboardSync> g_clipboard_sync;
// 词库管理改完文件并重新部署后，`--dictionary` CLI 会写这个标记；运行中的
// 引擎在空闲时重载当前方案，让新短语/内置词库不用重启输入法就生效。
static std::string g_last_reload_marker;

// Where the WebDAV account lives, for the "not configured" message.
static std::string webdav_settings_path_hint()
{
    return std::string(g_get_user_config_dir()) + "/cyime-linux/webdav.json";
}
static int g_cursor_x = 0;
static int g_cursor_y = 0;
static int g_cursor_w = 0;
static int g_cursor_h = 0;
// 光标左侧已输入文字的近似宽度（preedit 字符数 × 候选字号）。悬浮工具栏靠它
// 把自己挪开，避免挡住正在输入的内容。
static int g_preedit_left = 0;
// 当前输入框是否有焦点；工具栏只在有焦点时显示（和 Windows「显示范围」一致）。
static bool g_focused = false;
// focus_in 之后是否收到过光标位置。IBus 在每次 focus 变化时都会 focus_in/out，
// 但非文本窗口（看图器、桌面）不会上报光标；只有收到过光标位置才说明焦点在
// 一个真正的输入框里。工具栏据此决定是否显示。
static bool g_has_cursor = false;
// 当前方案 id（含 page_size 档位），给工具栏的状态提示用（「拼音 · 全角 · 中文标点」）。
static std::string g_scheme_id;

// 把光标位置/焦点/方案写到 ~/.cache/cyime-linux/cursor.json，供悬浮工具栏实现
// 「避开输入区域」「只在输入时显示」并顺便判断用户是否在打字。用普通文件而不是
// IPC：两边都不用互相依赖，工具栏轮询一个时间戳就够。
static void write_cursor_state()
{
    const std::string dir =
        std::string(g_get_user_cache_dir()) + "/cyime-linux";
    g_mkdir_with_parents(dir.c_str(), 0700);
    const std::string path = dir + "/cursor.json";
    const gint64 now = g_get_real_time() / 1000;
    char buf[520];
    g_snprintf(buf, sizeof(buf),
               "{\"x\":%d,\"y\":%d,\"w\":%d,\"h\":%d,\"left\":%d,"
               "\"focused\":%s,\"has_cursor\":%s,\"scheme\":\"%s\","
               "\"ts\":%" G_GINT64_FORMAT "}",
               g_cursor_x, g_cursor_y, g_cursor_w, g_cursor_h,
               g_preedit_left, g_focused ? "true" : "false",
               g_has_cursor ? "true" : "false",
               g_scheme_id.c_str(), now);
    g_file_set_contents(path.c_str(), buf, -1, nullptr);
}

static void apply_result(IBusEngine *engine, const RimeKeyResult &result)
{
    if (!result.commit.empty()) {
        IBusText *text = ibus_text_new_from_string(result.commit.c_str());
        ibus_engine_commit_text(engine, text);
    }

    const bool show_preedit =
        g_config.show_preedit && !result.preedit.empty();
    IBusText *preedit = ibus_text_new_from_string(
        show_preedit ? result.preedit.c_str() : "");
    ibus_engine_update_preedit_text(engine,
                                    preedit,
                                    static_cast<guint>(result.cursor),
                                    show_preedit ? TRUE : FALSE);

    if (g_candidate_window) {
        g_candidate_window->update(result, g_cursor_x, g_cursor_y,
                                   g_cursor_w, g_cursor_h);
    }

    // 工具栏「避开输入区域」用：preedit 的 UTF-8 字符数 × 字号 ≈ 已输入文字的
    // 宽度。顺带让工具栏知道用户正在打字（它会消掉空闲淡出）。
    {
        int chars = 0;
        for (const unsigned char *p = reinterpret_cast<const unsigned char *>(
                 result.preedit.c_str());
             *p != '\0'; ++p) {
            if ((*p & 0xC0) != 0x80) {
                ++chars;
            }
        }
        g_preedit_left = chars * g_config.font_size;
        if (g_rime != nullptr) {
            g_scheme_id = g_rime->current_schema();
        }
        write_cursor_state();
    }
}

// ── Paired punctuation ───────────────────────────────────────────────────────
//
// Rime's `pair:` only *alternates* between the two candidates (see
// gear/punctuator.cc PairPunct): pressing " gives “ then ” then “, with no
// caret handling. The Windows client does what users actually expect — one
// keypress inserts both halves and leaves the caret between them — so that has
// to be built here: commit the pair, then walk the caret back by one character.
//
// Rime only defines `pair:` for the two quote keys; brackets are plain string
// mappings (`'(' : （`), so their pairing has to be spelled out in this table.
// The pairs below match what Rime itself produces for the half-shape forms, so
// turning the switch on/off never changes *which* characters appear, only
// whether the closing half comes along with the opening one.
struct PairSpec {
    guint keyval;
    const char *open;
    const char *close;
};

static const PairSpec kPairSpecs[] = {
    {IBUS_KEY_apostrophe, "\u2018", "\u2019"},      // ' -> ‘’
    {IBUS_KEY_quotedbl, "\u201C", "\u201D"},        // " -> “”
    {IBUS_KEY_parenleft, "\uFF08", "\uFF09"},       // ( -> （）
    {IBUS_KEY_bracketleft, "\u3010", "\u3011"},     // [ -> 【】
    {IBUS_KEY_less, "\u300A", "\u300B"},            // < -> 《》
    {IBUS_KEY_braceleft, "\u300C", "\u300D"},       // { -> 「」
};

// A closing bracket typed on its own has no pair; those keys are listed here so
// the switch can leave them alone instead of swallowing them.
static const PairSpec *pair_spec_for(guint keyval)
{
    for (const PairSpec &spec : kPairSpecs) {
        if (spec.keyval == keyval) {
            return &spec;
        }
    }
    return nullptr;
}

// Commits `open`+`close` as one string, then sends a Left key event so the caret
// ends up between the two characters. Returns FALSE to let Rime handle the key
// normally (composing, ascii mode, modifiers, pairing switched off).
static gboolean try_paired_punctuation(IBusEngine *engine, guint keyval,
                                       guint state)
{
    if (!g_config.paired_punctuation || g_config.ascii_mode) {
        return FALSE;
    }
    // Modifier chords must reach the application, not be swallowed here.
    if ((state & (IBUS_CONTROL_MASK | IBUS_MOD1_MASK)) != 0) {
        return FALSE;
    }
    const PairSpec *spec = pair_spec_for(keyval);
    if (spec == nullptr) {
        return FALSE;
    }
    // Only when idle: if a composition is in progress (pinyin being typed) the
    // quote can be a syllable separator, so Rime keeps ownership of the key.
    if (g_rime == nullptr || g_rime->is_composing()) {
        return FALSE;
    }

    std::string both = spec->open;
    both += spec->close;
    IBusText *text = ibus_text_new_from_string(both.c_str());
    ibus_engine_commit_text(engine, text);

    // Move the caret between the halves. forward_key_event goes through the same
    // path a real Left press would, so the application (not this engine) moves
    // its own caret.
    ibus_engine_forward_key_event(engine, IBUS_KEY_Left,
                                  /*keycode=*/0, /*state=*/0);
    return TRUE;
}

static void reload_config()
{
    g_config = load_config();
    if (g_rime != nullptr) {
        g_rime->apply_config(g_config);
    }
    // Only arm the numpad switch when the t9 schema is actually installed;
    // otherwise pressing a numpad digit would point Rime at a missing schema.
    if (g_config.numpad_t9) {
        bool installed = false;
        for (const auto &id : schemes::enabled_ids()) {
            if (id == "t9") {
                installed = true;
                break;
            }
        }
        g_numpad_t9_enabled = installed;
        if (!installed) {
            logging::warn("numpad_t9 is on but the t9 schema is not enabled");
        }
    } else {
        g_numpad_t9_enabled = false;
    }
    if (g_candidate_window) {
        g_candidate_window->apply_style(g_config.font_size, g_config.accent,
                                        g_config.background,
                                        g_config.selected_background,
                                        g_config.text_color);
        g_candidate_window->apply_candidate_options(g_config.show_comment,
                                                    g_config.comment_position);
        g_candidate_window->apply_created_badge(g_config.show_created_badge);
        g_candidate_window->apply_layout_options(g_config.candidate_layout,
                                                 g_config.candidate_max_width);
        g_candidate_window->apply_opacity(g_config.overlay_opacity);
    }
}

static void cyime_engine_init(CyimeEngine *self)
{
    g_engine = IBUS_ENGINE(self);
}

// Numpad keycodes on X11: KP_1..KP_9 are 87..89 (row 1), 83..85 (row 2) and
// 79..81 (row 3), with KP_0 = 90. Checking the keycode rather than the keyval is
// the only way to tell a numpad digit from the number row, since both arrive as
// the same keysym once Num Lock is on.
static bool is_numpad_digit(guint keycode)
{
    return (keycode >= 79 && keycode <= 90) ||
           // Some layouts/XKB setups use the evdev codes directly.
           (keycode >= 96 && keycode <= 105);
}

// 翻页键：`-`/`=` 与 `[`/`]`，与 default.yaml 里的 key_binder 绑定同一套。
// 返回 -1 上一页、+1 下一页、0 不是翻页键。
//
// 只认无修饰键的按下事件：带 Control/Alt 的组合要留给系统，Shift 会和
// 上档字符冲突（`_`、`+`、`{`、`}`）。
static int paging_direction(guint keyval, guint state)
{
    const guint blocked = IBUS_CONTROL_MASK | IBUS_MOD1_MASK | IBUS_SUPER_MASK;
    if ((state & blocked) != 0) {
        return 0;
    }
    switch (keyval) {
    case IBUS_KEY_minus:
    case IBUS_KEY_bracketleft:
        return -1;
    case IBUS_KEY_equal:
    case IBUS_KEY_bracketright:
        return 1;
    default:
        return 0;
    }
}

static gboolean cyime_engine_process_key_event(IBusEngine *engine,
                                               guint keyval,
                                               guint keycode,
                                               guint state)
{
    if (g_rime == nullptr) {
        return FALSE;
    }
    if ((state & IBUS_RELEASE_MASK) != 0) {
        return FALSE;
    }

    // Physical numpad as a T9 keypad. With 「实体小键盘九宫格」on, a numpad digit
    // switches to the `t9` schema first, so 64486 spells 你好 the way the Windows
    // client does. The main keyboard keeps the schema the user picked, which is
    // why this only fires for numpad keycodes.
    if (g_config.numpad_t9 && g_numpad_t9_enabled && is_numpad_digit(keycode)) {
        g_rime->select_schema("t9");
    }

    // Paired punctuation, before Rime sees the key: the Windows behaviour is one
    // keypress -> both halves + caret in the middle, which Rime's `pair:` does not
    // do (it alternates). Only fires when idle and on plain quote keys.
    if (try_paired_punctuation(engine, keyval, state)) {
        return TRUE;
    }

    // 翻页键在引擎里直接处理，不交给 Rime 的 key_binder。
    //
    // 原因：Rime 的 key_binder 绑定写在 default.yaml 里读得到（config_open
    // 能列出），但按键时并没有生效——`-` / `=` / `[` / `]` 被 punctuator
    // 当成标点，直接把首个候选上屏。试过 default.custom.yaml 和方案级
    // <schema>.custom.yaml 两种 patch，probe 程序确认方案配置里 bindings
    // 始终是 0 条（librime 1.10 不把 key_binder 合并进方案）。所以在引擎层
    // 拦下来，直接调 change_page，行为和 Windows 一致且不依赖部署结果。
    if (g_rime->is_composing()) {
        const int page_direction = paging_direction(keyval, state);
        if (page_direction != 0) {
            apply_result(engine, g_rime->change_page(page_direction < 0));
            return TRUE;
        }
    }

    RimeKeyResult result = g_rime->process_key(keyval, state);
    apply_result(engine, result);
    return result.accepted ? TRUE : FALSE;
}

static void cyime_engine_focus_in(IBusEngine *engine)
{
    (void)engine;
    logging::info("focus in");
    g_focused = true;
    g_has_cursor = false;
    if (g_rime != nullptr) {
        g_rime->focus_in();
        g_scheme_id = g_rime->current_schema();
    }
    write_cursor_state();
}

static void cyime_engine_focus_out(IBusEngine *engine)
{
    (void)engine;
    logging::info("focus out");
    g_focused = false;
    if (g_rime != nullptr) {
        g_rime->focus_out();
    }
    if (g_candidate_window) {
        g_candidate_window->hide();
    }
    write_cursor_state();
}

static void cyime_engine_reset(IBusEngine *engine)
{
    (void)engine;
    if (g_rime != nullptr) {
        g_rime->reset();
    }
    if (g_candidate_window) {
        g_candidate_window->hide();
    }
}

static void cyime_engine_enable(IBusEngine *engine)
{
    (void)engine;
    g_focused = true;
    g_has_cursor = false;
    if (g_rime != nullptr) {
        g_rime->focus_in();
        g_scheme_id = g_rime->current_schema();
    }
    write_cursor_state();
}

static void cyime_engine_disable(IBusEngine *engine)
{
    (void)engine;
    g_focused = false;
    if (g_rime != nullptr) {
        g_rime->reset();
    }
    write_cursor_state();
}

static void cyime_engine_set_cursor_location(IBusEngine *engine,
                                             gint x,
                                             gint y,
                                             gint w,
                                             gint h)
{
    (void)engine;
    g_cursor_x = x;
    g_cursor_y = y;
    g_cursor_w = w;
    g_cursor_h = h;
    g_has_cursor = true;
    write_cursor_state();
}

static void cyime_engine_set_capabilities(IBusEngine *engine, guint caps)
{
    (void)engine;
    (void)caps;
}

static void cyime_engine_property_activate(IBusEngine *engine,
                                           const gchar *prop_name,
                                           guint prop_state)
{
    (void)engine;
    (void)prop_name;
    (void)prop_state;
}

static void cyime_engine_candidate_clicked(IBusEngine *engine,
                                           guint index,
                                           guint button,
                                           guint state)
{
    (void)engine;
    (void)index;
    (void)button;
    (void)state;
}

static void cyime_engine_class_init(CyimeEngineClass *klass)
{
    IBusEngineClass *engine_class = IBUS_ENGINE_CLASS(klass);

    engine_class->process_key_event = cyime_engine_process_key_event;
    engine_class->focus_in = cyime_engine_focus_in;
    engine_class->focus_out = cyime_engine_focus_out;
    engine_class->reset = cyime_engine_reset;
    engine_class->enable = cyime_engine_enable;
    engine_class->disable = cyime_engine_disable;
    engine_class->set_cursor_location = cyime_engine_set_cursor_location;
    engine_class->set_capabilities = cyime_engine_set_capabilities;
    engine_class->property_activate = cyime_engine_property_activate;
    engine_class->candidate_clicked = cyime_engine_candidate_clicked;
}

static std::string rime_reload_marker_path()
{
    return std::string(g_get_user_cache_dir()) + "/cyime-linux/rime-reload";
}

static std::string read_reload_marker()
{
    gchar *contents = nullptr;
    gsize length = 0;
    if (!g_file_get_contents(rime_reload_marker_path().c_str(), &contents,
                             &length, nullptr)) {
        return {};
    }
    std::string value(contents, length);
    g_free(contents);
    return value;
}

static gboolean on_rime_reload_tick(gpointer)
{
    if (g_rime == nullptr || g_engine == nullptr) {
        return G_SOURCE_CONTINUE;
    }
    const std::string marker = read_reload_marker();
    if (marker.empty() || marker == g_last_reload_marker) {
        return G_SOURCE_CONTINUE;
    }
    // 正在组码时先不打断，等用户选完词/清空再重载。
    if (g_rime->is_composing()) {
        return G_SOURCE_CONTINUE;
    }
    g_last_reload_marker = marker;
    logging::info("rime reload marker changed; reopening rime");
    if (g_rime->reopen_for_redeploy()) {
        g_rime->apply_config(g_config);
        apply_result(g_engine, RimeKeyResult{});
        logging::info("rime reopened after deployment");
    } else {
        logging::error("failed to reopen rime after deployment");
    }
    return G_SOURCE_CONTINUE;
}

int main(int argc, char **argv)
{
    logging::init("cyime-linux-engine");

    const bool selftest =
        argc > 1 && std::strcmp(argv[1], "--selftest") == 0;

    if (selftest) {
        logging::info("running selftest");
        ibus_init();
        RimeEngine rime;
        if (!rime.initialize()) {
            return 1;
        }
        return rime.run_selftest() ? 0 : 2;
    }

    const bool list_schemas =
        argc > 1 && std::strcmp(argv[1], "--list-schemas") == 0;
    if (list_schemas) {
        logging::info("listing rime schemas");
        RimeEngine rime;
        if (!rime.initialize()) {
            return 1;
        }
        std::printf("%s\n", rime.schema_list_json().c_str());
        return 0;
    }

    // Ordered ids of the enabled schemes, straight from default.yaml. The panel
    // uses this instead of --list-schemas because the latter initialises Rime,
    // which rebuilds dictionaries and can block for a minute after a new
    // scheme is installed.
    const bool enabled_order =
        argc > 1 && std::strcmp(argv[1], "--enabled-schemas") == 0;
    if (enabled_order) {
        std::string out = "[";
        bool first = true;
        for (const auto &id : schemes::enabled_ids()) {
            if (!first) {
                out += ',';
            }
            first = false;
            out += "\"" + id + "\"";
        }
        out += "]";
        std::printf("%s\n", out.c_str());
        return 0;
    }

    // Every scheme installed on disk (enabled or not), for the settings panel.
    const bool list_installed =
        argc > 1 && std::strcmp(argv[1], "--schemes") == 0;
    if (list_installed) {
        std::printf("%s\n", schemes::to_json(schemes::scan_with_enabled()).c_str());
        return 0;
    }

    // Enable exactly the ids given on the command line and regenerate the user
    // default.yaml. `--enable-schemes` with no ids clears our override.
    const bool enable_schemes =
        argc > 1 && std::strcmp(argv[1], "--enable-schemes") == 0;
    if (enable_schemes) {
        std::vector<std::string> ids;
        for (int i = 2; i < argc; ++i) {
            ids.emplace_back(argv[i]);
        }
        std::string error;
        if (!schemes::write_enabled(ids, &error)) {
            logging::error("cannot update scheme list: %s", error.c_str());
            return 1;
        }
        logging::info("enabled %zu scheme(s)", ids.size());
        return 0;
    }

    // Clipboard sync diagnostics. These run without GTK/IBus so the settings
    // panel and the shell can drive the transport directly.
    const bool dav_test = argc > 1 && std::strcmp(argv[1], "--webdav-test") == 0;
    if (dav_test) {
        const WebDavSettings settings = load_webdav_settings();
        if (!settings.configured()) {
            std::fprintf(stderr, "WebDAV 未配置：%s\n",
                         webdav_settings_path_hint().c_str());
            return 1;
        }
        const std::string error = ClipboardSync::test_connection(settings);
        if (error.empty()) {
            std::printf("ok\n");
            return 0;
        }
        std::fprintf(stderr, "%s\n", error.c_str());
        return 2;
    }

    // One-shot push/pull, for verifying a shared account against the phone.
    const bool dav_push = argc > 2 && std::strcmp(argv[1], "--clipboard-push") == 0;
    if (dav_push) {
        const WebDavSettings settings = load_webdav_settings();
        if (!settings.enabled || !settings.configured()) {
            std::fprintf(stderr, "剪贴板同步未开启或 WebDAV 未配置\n");
            return 1;
        }
        const ClipboardProfile profile =
            ClipboardProfile::from_text(argv[2], ClipboardSync::device_name());
        try {
            WebDavClient client(settings.dav());
            DavResponse response =
                client.put("clipboard/current.json", profile_to_json(profile),
                           "application/json; charset=utf-8");
            if (!response.ok()) {
                std::fprintf(stderr, "%s\n",
                             dav_status_message(response.status).c_str());
                return 2;
            }
            std::printf("pushed %s\n", profile.hash.c_str());
            return 0;
        } catch (const DavException &failure) {
            std::fprintf(stderr, "%s\n", failure.what());
            return 2;
        }
    }

    const bool dav_pull = argc > 1 && std::strcmp(argv[1], "--clipboard-pull") == 0;
    if (dav_pull) {
        const WebDavSettings settings = load_webdav_settings();
        if (!settings.enabled || !settings.configured()) {
            std::fprintf(stderr, "剪贴板同步未开启或 WebDAV 未配置\n");
            return 1;
        }
        try {
            WebDavClient client(settings.dav());
            DavResponse response = client.get("clipboard/current.json", std::string());
            if (response.status == 404) {
                std::printf("(empty)\n");
                return 0;
            }
            if (!response.ok()) {
                std::fprintf(stderr, "%s\n",
                             dav_status_message(response.status).c_str());
                return 2;
            }
            ClipboardProfile profile;
            if (!profile_from_json(response.body, &profile)) {
                std::printf("(empty)\n");
                return 0;
            }
            std::printf("%s", profile.text.c_str());
            return 0;
        } catch (const DavException &failure) {
            std::fprintf(stderr, "%s\n", failure.what());
            return 2;
        }
    }

    // Relay diagnostics: import a sync code, or round-trip the crypto without
    // touching the network.
    const bool relay_import =
        argc > 2 && std::strcmp(argv[1], "--relay-import") == 0;
    if (relay_import) {
        WebDavSettings settings = load_webdav_settings();
        try {
            settings = apply_relay_code(argv[2], settings);
        } catch (const std::exception &failure) {
            std::fprintf(stderr, "%s\n", failure.what());
            return 2;
        }
        settings.enabled = true;
        std::string error;
        if (!save_webdav_settings(settings, &error)) {
            std::fprintf(stderr, "%s\n", error.c_str());
            return 1;
        }
        std::printf("mode=%s\ngroup=%s\nurl=%s\ndevice=%s\n",
                    settings.mode.c_str(), settings.group_id.c_str(),
                    settings.url.c_str(), settings.device_id.c_str());
        return 0;
    }

    // Self-check for the envelope: seal and open a sample entry with a throwaway
    // key, then confirm a wrong key or another group is rejected.
    const bool relay_selftest =
        argc > 1 && std::strcmp(argv[1], "--relay-selftest") == 0;
    if (relay_selftest) {
        const std::vector<unsigned char> key(relay::envelope::kKeySize, 0x5A);
        const std::string group = "a7a1a1de-0054-4249-9176-d46f5c02620e";
        const std::string device = "11111111-2222-4333-8444-555555555555";
        const relay::RelayItem item =
            relay::RelayItem::from_text("你好，relay 测试", 1767000000000LL, "linux-test");

        int failures = 0;
        try {
            const std::string file =
                relay::envelope::seal(key, group, device, item);
            relay::RelayItem opened;
            if (!relay::envelope::open(key, group, device, file, &opened)) {
                std::fprintf(stderr, "FAIL: round trip rejected\n");
                ++failures;
            } else if (opened.text != item.text || opened.stamp != item.stamp ||
                       opened.hash != item.hash) {
                std::fprintf(stderr, "FAIL: round trip content mismatch\n");
                ++failures;
            } else {
                std::printf("ok round trip (%zu bytes)\n", file.size());
            }

            const std::vector<unsigned char> wrong(relay::envelope::kKeySize, 0x00);
            if (relay::envelope::open(wrong, group, device, file, &opened)) {
                std::fprintf(stderr, "FAIL: wrong key accepted\n");
                ++failures;
            } else {
                std::printf("ok wrong key rejected\n");
            }

            if (relay::envelope::open(key, "00000000-0000-4000-8000-000000000000",
                                      device, file, &opened)) {
                std::fprintf(stderr, "FAIL: other group accepted\n");
                ++failures;
            } else {
                std::printf("ok other group rejected\n");
            }

            std::string tampered = file;
            tampered.back() = static_cast<char>(tampered.back() ^ 0x01);
            if (relay::envelope::open(key, group, device, tampered, &opened)) {
                std::fprintf(stderr, "FAIL: tampered file accepted\n");
                ++failures;
            } else {
                std::printf("ok tampered file rejected\n");
            }

            const std::string uri =
                relay::RelayCode(group, key, "https://dav.jianguoyun.com/dav/").to_uri();
            const relay::RelayCode parsed = relay::RelayCode::parse(uri);
            if (parsed.group_id != group || parsed.key != key ||
                parsed.url != "https://dav.jianguoyun.com/dav/") {
                std::fprintf(stderr, "FAIL: sync code round trip\n");
                ++failures;
            } else {
                std::printf("ok sync code round trip\n");
            }
        } catch (const std::exception &failure) {
            std::fprintf(stderr, "FAIL: %s\n", failure.what());
            ++failures;
        }
        return failures == 0 ? 0 : 1;
    }

    // Clipboard history, driven by the settings panel. These never touch GTK or
    // the network, so the panel can call them while the engine is running.
    if (argc > 1 && std::strcmp(argv[1], "--clipboard-history") == 0) {
        ClipboardHistory history;
        const std::string what = argc > 2 ? argv[2] : "list";
        if (what == "settings") {
            const ClipboardHistorySettings s = history.settings();
            nlohmann::json out = {{"enabled", s.enabled},
                                  {"limit", s.limit},
                                  {"keep_days", s.keep_days},
                                  {"remote_limit", s.remote_limit}};
            std::printf("%s\n", out.dump().c_str());
            return 0;
        }
        if (what == "set-settings" && argc > 5) {
            ClipboardHistorySettings s;
            s.enabled = std::strcmp(argv[3], "1") == 0;
            s.limit = std::atoi(argv[4]);
            s.keep_days = std::atoi(argv[5]);
            // Optional 6th argument keeps older callers working.
            s.remote_limit = argc > 6 ? std::atoi(argv[6]) : 100;
            history.set_settings(s);
            std::printf("ok\n");
            return 0;
        }
        if (what == "list") {
            const std::string query = argc > 3 ? argv[3] : "";
            const bool pinned_only = argc > 4 && std::strcmp(argv[4], "1") == 0;
            nlohmann::json list = nlohmann::json::array();
            for (const auto &entry : history.entries(query, pinned_only)) {
                list.push_back({{"text", entry.text},
                                {"hash", entry.hash},
                                {"source", entry.source},
                                {"stamp", entry.stamp},
                                {"pinned", entry.pinned},
                                {"bytes", entry.bytes()}});
            }
            std::printf("%s\n", list.dump().c_str());
            return 0;
        }
        if (what == "record" && argc > 3) {
            // Optional 4th argument sets the source, so the remote budget can be
            // exercised without a real peer. Default to "local": anything else is
            // treated as a peer and counts against remote_limit.
            const std::string source = argc > 4 ? argv[4] : "local";
            const bool added = history.record(
                argv[3], source, static_cast<std::int64_t>(g_get_real_time() / 1000));
            std::printf("%s\n", added ? "ok" : "skipped");
            return 0;
        }
        if (what == "pin" && argc > 3) {
            const bool pinned = argc <= 4 || std::strcmp(argv[4], "1") == 0;
            std::printf("%s\n", history.set_pinned(argv[3], pinned) ? "ok" : "missing");
            return 0;
        }
        if (what == "remove" && argc > 3) {
            std::printf("%s\n", history.remove(argv[3]) ? "ok" : "missing");
            return 0;
        }
        if (what == "remove-many" && argc > 3) {
            // Row checkboxes hand over a batch of hashes; report how many went.
            std::vector<std::string> hashes;
            for (int i = 3; i < argc; ++i) {
                hashes.emplace_back(argv[i]);
            }
            std::printf("%d\n", history.remove_many(hashes));
            return 0;
        }
        if (what == "clear") {
            std::printf("%d\n", history.clear_unpinned());
            return 0;
        }
        std::fprintf(stderr,
                     "usage: --clipboard-history "
                     "settings|set-settings <0|1> <limit> <days>|"
                     "list [query] [pinned]|pin <hash> [0|1]|remove <hash>|clear\n");
        return 1;
    }

    // 备份与恢复：纯引擎 CLI，写 ZIP / 恢复并部署；不带 GUI。
    if (argc > 1 && std::strcmp(argv[1], "--backup") == 0) {
        const std::string action = argc > 2 ? argv[2] : "";
        std::string error;
        std::string result;
        bool ok = false;
        if (action == "export" && argc > 3) {
            const bool personal = argc > 4 && std::strcmp(argv[4], "1") == 0;
            ok = backup::export_backup(argv[3], personal, &result, &error);
        } else if (action == "restore" && argc > 3) {
            ok = backup::restore_backup(argv[3], &result, &error);
        } else {
            std::fprintf(stderr,
                         "usage: --backup export <zip> [0|1] | restore <zip>\n");
            return 1;
        }
        if (!ok) {
            std::fprintf(stderr, "backup: %s\n",
                         error.empty() ? "failed" : error.c_str());
            return 1;
        }
        std::printf("%s\n", result.c_str());
        return 0;
    }

    // 词库管理：自定义短语与内置词库。写入文件、方案补丁与 pack 后立即下一轮
    // 完整部署，并写 reload 标记让运行中的引擎重载当前方案。
    if (argc > 1 && std::strcmp(argv[1], "--dictionary") == 0) {
        const std::string action = argc > 2 ? argv[2] : "status";
        if (action == "status") {
            std::printf("%s\n", wordbook::status_json().c_str());
            return 0;
        }
        std::string error;
        std::string result;
        bool deploy = false;
        bool ok = false;
        if (action == "import" && argc > 3) {
            ok = wordbook::import_file(argv[3], &result, &error);
        } else if (action == "select-import" && argc > 4) {
            ok = wordbook::select_import(argv[3], std::strcmp(argv[4], "1") == 0,
                                         &error);
            result = "ok";
        } else if (action == "remove-import" && argc > 3) {
            ok = wordbook::remove_import(argv[3], &error);
            result = "ok";
        } else if (action == "apply") {
            ok = wordbook::apply_imports(&error);
            result = "applied";
            deploy = true;
        } else if (action == "export-learned" && argc > 3) {
            ok = wordbook::export_learned(argv[3], &result, &error);
        } else if (action == "import-phrases" && argc > 3) {
            ok = wordbook::import_phrases_text_file(argv[3], &result, &error);
            deploy = true;
        } else if (action == "export-phrases" && argc > 3) {
            ok = wordbook::export_phrases_text_file(argv[3], &result, &error);
        } else if (action == "set-phrases" && argc > 3) {
            ok = wordbook::save_phrases_json_file(argv[3], &error);
            result = "applied";
            deploy = true;
        } else if (action == "set-builtins" && argc > 3) {
            ok = wordbook::save_builtins_json_file(argv[3], &error);
            result = "applied";
            deploy = true;
        } else {
            std::fprintf(stderr,
                         "usage: --dictionary status|set-phrases <json>|"
                         "set-builtins <json>|import <file>|"
                         "select-import <id> <0|1>|remove-import <id>|apply|"
                         "export-learned <out.txt>|import-phrases <txt>|"
                         "export-phrases <txt>\n");
            return 1;
        }
        if (!ok) {
            std::fprintf(stderr, "dictionary: %s\n",
                         error.empty() ? "failed" : error.c_str());
            return 1;
        }
        if (!deploy) {
            std::printf("%s\n", result.c_str());
            return 0;
        }
        logging::info("dictionary updated; deploying rime");
        RimeEngine rime;
        if (!rime.initialize()) {
            std::fprintf(stderr, "librime failed to initialise\n");
            return 1;
        }
        // initialize() 已经 start_maintenance(True) + join_maintenance_thread()，
        // 这一步就是完整部署；不必再调 redeploy() 做第二遍（实测慢一倍）。
        wordbook::write_reload_marker();
        std::printf("%s\n", result.c_str());
        return 0;
    }

    // Rebuild the compiled dictionaries after a config-file change. Needed by the
    // punctuation patch: Rime reads the punctuator table at deploy time, so a new
    // default.custom.yaml has no effect until this runs.
    const bool redeploy = argc > 1 && std::strcmp(argv[1], "--redeploy") == 0;
    if (redeploy) {
        logging::info("redeploying rime");
        RimeEngine rime;
        if (!rime.initialize()) {
            std::fprintf(stderr, "librime failed to initialise\n");
            return 1;
        }
        if (!rime.redeploy()) {
            std::fprintf(stderr, "deploy failed\n");
            return 2;
        }
        std::printf("deployed\n");
        return 0;
    }

    // Punctuation diagnostics, driven by the settings panel.
    //
    // Pairing is implemented in the engine now (try_paired_punctuation), not by
    // patching Rime's punctuator table: Rime's `pair:` only alternates between the
    // two candidates and never moves the caret, which is not what the Windows
    // client does. The setting therefore lives in the normal config file, which
    // the GJS panel writes; this subcommand only reports it and cleans up the
    // Rime-level patch an earlier build may have left behind.
    if (argc > 1 && std::strcmp(argv[1], "--punctuation") == 0) {
        const std::string what = argc > 2 ? argv[2] : "status";
        if (what == "status") {
            std::printf("%s\n", nlohmann::json({{"paired", g_config.paired_punctuation}})
                                    .dump().c_str());
            return 0;
        }
        if (what == "cleanup-patch") {
            // Remove a leftover `pair:` patch so Rime stops alternating on top of
            // the engine's own insertion. Idempotent.
            std::string error;
            const bool ok = punctuation::set_paired_punctuation(true, &error);
            std::printf("%s\n", ok ? "ok" : error.c_str());
            return ok ? 0 : 1;
        }
        std::fprintf(stderr,
                     "usage: --punctuation status|set-paired <0|1>\n");
        return 1;
    }

    logging::info("starting (pid %d)", static_cast<int>(::getpid()));

    if (!schemes::system_data_available()) {
        logging::error("no Rime data in %s; install rime-data-luna-pinyin and "
                       "rime-prelude (Debian/Ubuntu) or the equivalent package",
                       schemes::system_dir().c_str());
    }

    // Keep the generated default.yaml in step with the config file.
    const AppConfig startup_config = load_config();
    if (!startup_config.enabled_schemas.empty()) {
        std::string error;
        if (!schemes::write_enabled(startup_config.enabled_schemas, &error)) {
            logging::warn("cannot update scheme list: %s", error.c_str());
        }
    }

    Gtk::Main kit(argc, argv);
    ibus_init();

    RimeEngine rime;
    if (!rime.initialize()) {
        logging::error("librime failed to initialise; see %s",
                       logging::log_path().c_str());
        return 1;
    }
    g_rime = &rime;
    ensure_default_config();
    g_config = load_config();
    g_rime->apply_config(g_config);
    if (g_config.numpad_t9) {
        for (const auto &id : schemes::enabled_ids()) {
            if (id == "t9") {
                g_numpad_t9_enabled = true;
                break;
            }
        }
    }

    g_candidate_window = std::make_unique<CandidateWindow>();
    g_candidate_window->apply_style(g_config.font_size, g_config.accent,
                                    g_config.background,
                                    g_config.selected_background,
                                    g_config.text_color);
    g_candidate_window->apply_candidate_options(g_config.show_comment,
                                                g_config.comment_position);
    g_candidate_window->apply_created_badge(g_config.show_created_badge);
    g_candidate_window->apply_layout_options(g_config.candidate_layout,
                                             g_config.candidate_max_width);
    g_candidate_window->apply_opacity(g_config.overlay_opacity);
    g_candidate_window->set_select_handler([](int index) {
        if (g_rime == nullptr || g_engine == nullptr || index < 0) {
            return;
        }
        RimeKeyResult result =
            g_rime->select_candidate(static_cast<std::size_t>(index));
        apply_result(g_engine, result);
    });
    g_candidate_window->set_page_handler([](bool backward) {
        if (g_rime == nullptr || g_engine == nullptr) {
            return;
        }
        apply_result(g_engine, g_rime->change_page(backward));
    });

    auto config_file = Gio::File::create_for_path(config_path());
    g_config_monitor = config_file->monitor_file(Gio::FILE_MONITOR_NONE);
    g_config_monitor->signal_changed().connect(
        [](const Glib::RefPtr<Gio::File> &, const Glib::RefPtr<Gio::File> &,
           Gio::FileMonitorEvent event) {
            // Log the event kind: the panel writes with replace_contents(), which
            // reports CHANGES_DONE_HINT / RENAMED rather than CHANGED on some
            // backends. Watching only CHANGED would silently miss every save.
            logging::info("config changed (event %d), reloading",
                          static_cast<int>(event));
            reload_config();
        });

    IBusBus *bus = ibus_bus_new();
    if (bus == nullptr || !ibus_bus_is_connected(bus)) {
        logging::error("cannot connect to IBus (is ibus-daemon running?)");
        return 1;
    }

    GDBusConnection *connection = ibus_bus_get_connection(bus);
    IBusFactory *factory = ibus_factory_new(connection);
    ibus_factory_add_engine(factory, "cyime-linux", cyime_engine_get_type());

    if (ibus_bus_request_name(bus, "org.freedesktop.IBus.CyimeLinux", 0) == 0) {
        logging::error("cannot request IBus service name "
                       "org.freedesktop.IBus.CyimeLinux");
        return 1;
    }

    g_clipboard_sync = std::make_unique<ClipboardSync>();
    g_clipboard_sync->start();

    g_last_reload_marker = read_reload_marker();
    g_timeout_add(300, on_rime_reload_tick, nullptr);

    kit.run();

    logging::info("stopping");
    if (g_clipboard_sync) {
        g_clipboard_sync->stop();
        g_clipboard_sync.reset();
    }
    g_candidate_window.reset();
    g_rime = nullptr;
    return 0;
}
