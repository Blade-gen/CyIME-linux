// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cstdint>
#include <set>
#include <string>
#include <vector>

#include <rime_api.h>

#include "config.h"

struct RimeCandidateInfo {
    std::string text;
    std::string comment;
    // 自己打过的整词（用户学习词、两字以上、基础词典没有）：候选角标用。
    bool learned = false;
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
    // 外部 --redeploy 之后重开 Rime 服务：finalize + initialize（不再跑
    // maintenance），重建 session 并切回原方案。必须整段重建而不能只
    // select_schema：ConfigComponent 按配置 id 缓存已编译的 schema 数据，
    // 重新 select 同一个 schema 拿到的还是旧缓存，新短语/词库不会出现。
    bool reopen_for_redeploy();
    // 当前实际使用的方案 id（含 page_size 档位后缀）。工具栏的状态提示要用。
    std::string current_schema() const { return current_schema_; }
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
    // 重新读取「已部署的方案」列表。初始化后与 redeploy 之后各调一次。
    void refresh_deployed_schemas();

    RimeApi *api_ = nullptr;
    bool initialized_ = false;
    RimeSessionId session_ = 0;
    std::string shared_data_dir_;
    std::string user_data_dir_;
    std::string log_dir_;
    std::string current_schema_;
    // 已部署的方案 id。Rime 只编译 schema_list 里列出的方案，而
    // select_schema() 对不存在的 id 也返回 true（实测），所以切档位前必须
    // 用这份集合判断，否则会切到没有候选的空方案、整个输入法打不出字。
    std::set<std::string> deployed_schemas_;
    // void (*)() from librime-t9; null when the plugin is absent.
    void (*t9_flush_)() = nullptr;
};
