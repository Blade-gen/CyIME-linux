// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>

struct AppConfig {
    std::string schema = "luna_pinyin";
    bool ascii_mode = false;
    bool chinese_punctuation = true;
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
