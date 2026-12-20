// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>
#include <vector>

struct AppConfig {
    // Schemas the user turned on in the settings panel. Empty means "use
    // whatever the distro's default.yaml lists", which keeps a fresh install
    // behaving exactly like before scheme management existed.
    std::vector<std::string> enabled_schemas;
    std::string schema = "luna_pinyin";
    bool ascii_mode = false;
    bool chinese_punctuation = true;
    // librime's built-in `full_shape` option: punctuation and spaces become
    // full-width while letters and digits stay half-width.
    bool full_shape = false;
    // Paired punctuation: one quote keypress inserts both halves with the caret
    // between them (Windows behaviour). Implemented in the engine (main.cpp
    // try_paired_punctuation), not through Rime's `pair:` — that one only
    // alternates and never touches the caret. On by default.
    bool paired_punctuation = true;
    // Physical numpad as a T9 keypad: while this is on, pressing a numpad digit
    // switches to the `t9` schema so 64486 can produce 你好. The main keyboard
    // keeps using the schema that was selected.
    bool numpad_t9 = false;

    // ── Chinese output (语言与输入方案 › 中文输出) ──
    // Each of these is a Rime *option* toggled at runtime; the schema has to
    // declare the matching simplifier/filter for the option to have any effect.
    // Names come from the schema config, see the comments on each field.
    //
    // 繁体输出: `traditionalization`, opencc s2t. Rime's own option name, which
    // rime_ice declares on simplifier@traditionalize.
    bool traditional = false;
    // 打符号名出符号: `cyime_symbol_names`, declared by CyIME's own schemes
    // (simplifier@cyime_symbols, opencc cyime_symbols.json). 加号 -> +.
    bool symbol_names = false;
    // 候选里显示表情: `emoji`, declared on simplifier@emoji.
    bool emoji = false;
    // 希腊字母: `cyime_greek_letters`, read by lua/cyime_greek_letters.lua.
    bool greek_letters = false;
    // 时间日期候选: date_translator is常开 in rime_ice (rq/sj/xq), so the switch
    // has to *disable* it. CyIME's own schemes use the cyime_datetime filter,
    // which honours a negated option `_cyime_datetime_off`; the engine sets that
    // option when this is false. Default on, matching what rime_ice already did.
    bool date_time_candidates = true;
    // v 模式: typing v first gives digits/symbols (v2 -> 二 2️⃣ ²). It lives in
    // lua/v_filter.lua, which we gate with the `cyime_v_mode_off` option.
    bool v_mode = true;

    int font_size = 18;
    bool show_preedit = true;
    bool show_comment = false;
    // 「显示自造词角标」：自己打过的词（用户词典里有提交记录、整词、两字
    // 以上，且不在基础词典里）右上角画小铅笔。关掉只是不画，学习照常。
    bool show_created_badge = false;
    std::string comment_position = "below";
    // 候选排列：「horizontal」横排不换行 / 「vertical」竖排 / 「auto」按最大宽度换行。
    // 对应设置页「布局与显示 › 候选排列」，与 Windows 的三个取值一致。
    std::string candidate_layout = "auto";
    // 竖排与换行最大宽度（逻辑像素）。0 表示不限制。对应「竖排与换行最大宽度」。
    int candidate_max_width = 240;
    // 每页候选数（1-9）。对应「每页候选数」，通过切换到
    // cyime_<base>_<n> 档位实现——方案按 page_size 预生成了 3~9 共七套。
    int page_size = 5;
    // 悬停候选时显示「选词按键」提示（不占用候选行）。对应「显示操作提示」。
    bool show_action_hint = true;
    // 候选窗透明度，与悬浮工具栏共用（toolbar.opacity）。Windows 默认 85%。
    // 只在有合成器的桌面上有效；没有合成器时由窗口管理器忽略。
    double overlay_opacity = 0.85;
    std::string background = "#e8e8ea";
    std::string selected_background = "#ffffff";
    std::string text_color = "#202020";
    std::string accent = "#454545";
};

std::string config_dir();
std::string config_path();
AppConfig load_config();
void ensure_default_config();
