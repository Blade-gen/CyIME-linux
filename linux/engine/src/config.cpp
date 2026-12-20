// SPDX-License-Identifier: GPL-3.0-only

#include "config.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <nlohmann/json.hpp>

#include <algorithm>
#include <cctype>
#include <fstream>

namespace {
constexpr int kMinFontSize = 10;
constexpr int kMaxFontSize = 40;

bool valid_accent(const std::string &value)
{
    if (value.size() != 7 || value.front() != '#') {
        return false;
    }
    return std::all_of(value.begin() + 1, value.end(), [](unsigned char c) {
        return std::isxdigit(c) != 0;
    });
}

nlohmann::json defaults_json()
{
    return {
        {"version", 1},
        {"engine",
         {{"enabled_schemas", nlohmann::json::array()},
          {"schema", "luna_pinyin"},
          {"ascii_mode", false},
          {"chinese_punctuation", true},
          {"full_shape", false},
          {"paired_punctuation", true},
          {"numpad_t9", false},
          {"traditional", false},
          {"symbol_names", false},
          {"emoji", false},
          {"greek_letters", false},
          {"date_time_candidates", true},
          {"v_mode", true}}},
        {"candidate",
         {{"font_size", 18},
          {"show_preedit", true},
          {"show_comment", false},
          {"show_created_badge", false},
          {"comment_position", "below"},
          {"candidate_layout", "auto"},
          {"candidate_max_width", 240},
          {"page_size", 5},
          {"show_action_hint", true},
          {"background", "#e8e8ea"},
          {"selected_background", "#ffffff"},
          {"text_color", "#202020"}}},
        {"appearance",
         {{"mode", "light"}, {"preset", "pure_black"}, {"accent", "#454545"}}},
        // 悬浮工具栏（桌面浮动条）。引擎只关心 opacity：候选窗和工具栏共用
        // 同一个透明度，其余字段由设置面板/工具栏进程读写。
        {"toolbar",
         {{"enabled", false},
          {"dock", true},
          {"locked", false},
          {"bottom_bar", false},
          {"avoid_input", true},
          {"opacity", 0.85},
          {"idle_fade_seconds", 10},
          {"clipboard_mode", "cyime"}}},
    };
}

void write_default_file()
{
    const std::string dir = config_dir();
    g_mkdir_with_parents(dir.c_str(), 0700);

    const std::string target = config_path();
    const std::string temporary = target + ".tmp";
    std::ofstream out(temporary, std::ios::trunc);
    if (!out) {
        return;
    }
    out << defaults_json().dump(2) << '\n';
    out.close();
    if (!out) {
        g_unlink(temporary.c_str());
        return;
    }
    g_chmod(temporary.c_str(), 0600);
    g_rename(temporary.c_str(), target.c_str());
}
}  // namespace

std::string config_dir()
{
    return std::string(g_get_user_config_dir()) + "/cyime-linux";
}

std::string config_path()
{
    return config_dir() + "/config.json";
}

AppConfig load_config()
{
    AppConfig config;
    if (!g_file_test(config_path().c_str(), G_FILE_TEST_IS_REGULAR)) {
        return config;
    }

    std::ifstream in(config_path());
    if (!in) {
        return config;
    }

    nlohmann::json root;
    try {
        in >> root;
    } catch (const nlohmann::json::exception &) {
        return config;
    }
    if (!root.is_object()) {
        return config;
    }

    if (root.contains("engine") && root["engine"].is_object()) {
        const auto &engine = root["engine"];
        if (engine.contains("enabled_schemas") &&
            engine["enabled_schemas"].is_array()) {
            config.enabled_schemas.clear();
            for (const auto &item : engine["enabled_schemas"]) {
                if (item.is_string() && !item.get<std::string>().empty()) {
                    config.enabled_schemas.push_back(item.get<std::string>());
                }
            }
        }
        if (engine.contains("schema") && engine["schema"].is_string()) {
            config.schema = engine["schema"].get<std::string>();
        }
        if (engine.contains("ascii_mode") && engine["ascii_mode"].is_boolean()) {
            config.ascii_mode = engine["ascii_mode"].get<bool>();
        }
        if (engine.contains("chinese_punctuation") &&
            engine["chinese_punctuation"].is_boolean()) {
            config.chinese_punctuation =
                engine["chinese_punctuation"].get<bool>();
        }
        if (engine.contains("full_shape") && engine["full_shape"].is_boolean()) {
            config.full_shape = engine["full_shape"].get<bool>();
        }
        if (engine.contains("paired_punctuation") &&
            engine["paired_punctuation"].is_boolean()) {
            config.paired_punctuation =
                engine["paired_punctuation"].get<bool>();
        }
        if (engine.contains("numpad_t9") && engine["numpad_t9"].is_boolean()) {
            config.numpad_t9 = engine["numpad_t9"].get<bool>();
        }
        // Chinese output toggles. Absent keys keep their defaults (all off),
        // which matches what older config files expect.
        for (const auto &pair : std::initializer_list<std::pair<const char *, bool *>>{
                 {"traditional", &config.traditional},
                 {"symbol_names", &config.symbol_names},
                 {"emoji", &config.emoji},
                 {"greek_letters", &config.greek_letters},
                 {"date_time_candidates", &config.date_time_candidates},
                 {"v_mode", &config.v_mode}}) {
            if (engine.contains(pair.first) && engine[pair.first].is_boolean()) {
                *pair.second = engine[pair.first].get<bool>();
            }
        }
    }

    if (root.contains("candidate") && root["candidate"].is_object()) {
        const auto &candidate = root["candidate"];
        if (candidate.contains("font_size") && candidate["font_size"].is_number_integer()) {
            config.font_size = std::clamp(candidate["font_size"].get<int>(),
                                          kMinFontSize, kMaxFontSize);
        }
        if (candidate.contains("show_preedit") &&
            candidate["show_preedit"].is_boolean()) {
            config.show_preedit = candidate["show_preedit"].get<bool>();
        }
        if (candidate.contains("show_comment") &&
            candidate["show_comment"].is_boolean()) {
            config.show_comment = candidate["show_comment"].get<bool>();
        }
        if (candidate.contains("show_created_badge") &&
            candidate["show_created_badge"].is_boolean()) {
            config.show_created_badge =
                candidate["show_created_badge"].get<bool>();
        }
        // 「候选注释」三态。auto 目前等价于 show（引擎没有「按宽度收缩」的
        // 实现，那是 Windows 的行为），hide 才是真的关掉。
        if (candidate.contains("comment_mode") &&
            candidate["comment_mode"].is_string()) {
            const std::string mode = candidate["comment_mode"].get<std::string>();
            if (mode == "hide") {
                config.show_comment = false;
            } else if (mode == "show" || mode == "auto") {
                config.show_comment = true;
            }
        }
        if (candidate.contains("comment_position") &&
            candidate["comment_position"].is_string()) {
            const std::string position =
                candidate["comment_position"].get<std::string>();
            if (position == "below" || position == "right") {
                config.comment_position = position;
            }
        }
        // 候选排列。「auto」是按最大宽度换行，Windows 的默认。
        // 「wrap」是旧版本写下的值，含义与 auto 相同，一并接受。
        if (candidate.contains("candidate_layout") &&
            candidate["candidate_layout"].is_string()) {
            const std::string layout =
                candidate["candidate_layout"].get<std::string>();
            if (layout == "horizontal" || layout == "vertical" ||
                layout == "auto" || layout == "wrap") {
                config.candidate_layout = layout;
            }
        }
        if (candidate.contains("candidate_max_width") &&
            candidate["candidate_max_width"].is_number_integer()) {
            config.candidate_max_width =
                std::clamp(candidate["candidate_max_width"].get<int>(), 0, 2000);
        }
        // 每页候选数：方案按 page_size 预生成了 _3.._9 七套，这里只记用户选的值，
        // 由引擎在切换方案时挑对应档位。
        if (candidate.contains("page_size") &&
            candidate["page_size"].is_number_integer()) {
            config.page_size = std::clamp(candidate["page_size"].get<int>(), 1, 9);
        }
        if (candidate.contains("show_action_hint") &&
            candidate["show_action_hint"].is_boolean()) {
            config.show_action_hint = candidate["show_action_hint"].get<bool>();
        }
        if (candidate.contains("background") &&
            candidate["background"].is_string()) {
            const std::string color = candidate["background"].get<std::string>();
            if (valid_accent(color)) {
                config.background = color;
            }
        }
        if (candidate.contains("selected_background") &&
            candidate["selected_background"].is_string()) {
            const std::string color =
                candidate["selected_background"].get<std::string>();
            if (valid_accent(color)) {
                config.selected_background = color;
            }
        }
        if (candidate.contains("text_color") &&
            candidate["text_color"].is_string()) {
            const std::string color = candidate["text_color"].get<std::string>();
            if (valid_accent(color)) {
                config.text_color = color;
            }
        }
    }

    if (root.contains("appearance") && root["appearance"].is_object()) {
        const auto &appearance = root["appearance"];
        if (appearance.contains("accent") && appearance["accent"].is_string()) {
            const std::string accent = appearance["accent"].get<std::string>();
            if (valid_accent(accent)) {
                config.accent = accent;
            }
        }
    }

    // 候选窗与悬浮工具栏共用透明度。只在 0.2-1.0 范围内取值，越界按边界算。
    if (root.contains("toolbar") && root["toolbar"].is_object()) {
        const auto &toolbar = root["toolbar"];
        if (toolbar.contains("opacity") &&
            toolbar["opacity"].is_number()) {
            config.overlay_opacity =
                std::clamp(toolbar["opacity"].get<double>(), 0.2, 1.0);
        }
    }

    if (config.schema.empty()) {
        config.schema = "luna_pinyin";
    }
    return config;
}

void ensure_default_config()
{
    if (!g_file_test(config_path().c_str(), G_FILE_TEST_IS_REGULAR)) {
        write_default_file();
    }
}
