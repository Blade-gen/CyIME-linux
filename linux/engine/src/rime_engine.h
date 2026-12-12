// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include <rime_api.h>

#include "config.h"

struct RimeCandidateInfo {
    std::string text;
    std::string comment;
};

struct RimeKeyResult {
    bool accepted = false;
    std::string commit;
    std::string preedit;
    int cursor = 0;
    std::vector<RimeCandidateInfo> candidates;
    int highlighted = -1;
    int page_no = 0;
    int page_size = 0;
    bool is_last_page = false;
};

class RimeEngine {
public:
    RimeEngine() = default;
    ~RimeEngine();

    RimeEngine(const RimeEngine &) = delete;
    RimeEngine &operator=(const RimeEngine &) = delete;

    bool initialize();
    void focus_in();
    void focus_out();
    void reset();

    RimeKeyResult process_key(std::uint32_t keyval, std::uint32_t state);
    RimeKeyResult select_candidate(std::size_t index);
    RimeKeyResult change_page(bool backward);
    void apply_config(const AppConfig &config);
    // True while a composition is in progress (pinyin being typed). Paired
    // punctuation uses this to stay out of the way: inside a composition the
    // quote key can be a syllable separator, so Rime must keep the key.
    bool is_composing() const;
    // Switch to `schema_id` if it exists. Used by the numpad-as-T9 switch, which
    // needs to change schema mid-session without a config save.
    bool select_schema(const std::string &schema_id);
    std::string schema_list_json();
    bool run_selftest();
    // Rebuild the compiled dictionaries. Rime reads punctuator tables at deploy
    // time, so a new *.custom.yaml only takes effect after this runs.
    bool redeploy();

private:
    bool ensure_session();
    RimeKeyResult collect_result(bool accepted);
    // Resolves the t9 plugin's C entry point. Kept as a runtime lookup so the
    // engine still builds and runs when the plugin is not installed.
    void load_t9_hooks();
    void flush_t9();

    RimeApi *api_ = nullptr;
    bool initialized_ = false;
    RimeSessionId session_ = 0;
    std::string shared_data_dir_;
    std::string user_data_dir_;
    std::string log_dir_;
    std::string current_schema_;
    // void (*)() from librime-t9; null when the plugin is absent.
    void (*t9_flush_)() = nullptr;
};
