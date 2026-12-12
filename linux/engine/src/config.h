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
    int font_size = 17;
    bool show_preedit = true;
    bool show_comment = false;
    std::string comment_position = "below";
    std::string background = "#e8e8ea";
    std::string selected_background = "#ffffff";
    std::string text_color = "#202020";
    std::string accent = "#454545";
};

std::string config_dir();
std::string config_path();
AppConfig load_config();
void ensure_default_config();
