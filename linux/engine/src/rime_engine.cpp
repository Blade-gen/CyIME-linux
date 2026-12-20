// SPDX-License-Identifier: GPL-3.0-only

#include "rime_engine.h"

#include <glib.h>
#include <glib/gstdio.h>

#include <dlfcn.h>

#include <nlohmann/json.hpp>

#include "logging.h"
#include "learned_marks.h"

#include <algorithm>
#include <cstdio>
#include <cstring>
#include <regex>

// C entry point exported by librime-t9 (app/src/main/jni/librime-t9/src/t9_c_api.h).
// Declared here rather than included so the engine does not need the fork's
// private librime headers or the T9Processor class definition.
//
// Weak: a build without the fork (no CYIME_RIME_FORK) links the distro librime and
// has no t9 plugin, so a strong reference would fail to link. Weak resolves to null
// in that build, which `flush_t9()` checks.
extern "C" void cyime_t9_flush(void) __attribute__((weak));

namespace {
constexpr const char *kSharedDataDir = "/usr/share/rime-data";
constexpr const char *kDistributionName = "CyIME Linux";
constexpr const char *kDistributionCodeName = "cyime-linux";
constexpr const char *kDistributionVersion = "0.1.2";
constexpr const char *kAppName = "rime.cyime-linux";

// Module list handed to librime. `plugins` makes librime scan the rime-plugins/
// directory next to librime.so, which is where librime-t9 and librime-lua land;
// `t9` then registers t9_processor and friends. `default` and `gears` have to be
// listed explicitly because providing `modules` at all replaces librime's own
// default list. Non-const because RimeTraits::modules is `const char**`.
const char *kModules[] = {"default", "gears", "plugins", "t9", nullptr};
}  // namespace

RimeEngine::~RimeEngine()
{
    if (api_ == nullptr) {
        return;
    }
    learned_marks::reset_cache();
    if (session_ != 0) {
        api_->destroy_session(session_);
        session_ = 0;
    }
    if (initialized_) {
        api_->finalize();
    }
    api_ = nullptr;
}

bool RimeEngine::initialize()
{
    if (api_ != nullptr) {
        return session_ != 0;
    }

    api_ = rime_get_api();
    if (api_ == nullptr) {
        g_printerr("cyime-linux-engine: rime_get_api() failed\n");
        return false;
    }

    const char *data_home = g_get_user_data_dir();
    shared_data_dir_ = kSharedDataDir;
    user_data_dir_ = std::string(data_home) + "/cyime-linux/rime";
    log_dir_ = std::string(data_home) + "/cyime-linux/logs";
    if (g_mkdir_with_parents(user_data_dir_.c_str(), 0700) != 0) {
        g_printerr("cyime-linux-engine: cannot create %s\n", user_data_dir_.c_str());
        return false;
    }
    if (g_mkdir_with_parents(log_dir_.c_str(), 0700) != 0) {
        g_printerr("cyime-linux-engine: cannot create %s\n", log_dir_.c_str());
        return false;
    }

    RimeTraits traits = {};
    RIME_STRUCT_INIT(RimeTraits, traits);
    traits.shared_data_dir = shared_data_dir_.c_str();
    traits.user_data_dir = user_data_dir_.c_str();
    traits.distribution_name = kDistributionName;
    traits.distribution_code_name = kDistributionCodeName;
    traits.distribution_version = kDistributionVersion;
    traits.app_name = kAppName;
    traits.min_log_level = 1;
    traits.log_dir = log_dir_.c_str();
    // `plugins` is NOT part of librime's default module list, so it has to be
    // named explicitly or the external plugins in lib/rime-plugins/ are never
    // scanned. `default` and `gears` must be listed too: setting `modules` at all
    // replaces the built-in default, and dropping them loses every stock
    // processor/translator (script_translator included).
    traits.modules = kModules;

    api_->setup(&traits);
    api_->initialize(&traits);
    initialized_ = true;
    api_->start_maintenance(True);
    api_->join_maintenance_thread();

    // The plugin is dlopen'ed by librime during initialize(), so this has to run
    // after that call.
    load_t9_hooks();
    learned_marks::reset_cache();

    // 记下已部署的方案，供 apply_config 判断能否切到某个 page_size 档位。
    // 必须在这里主动查一次：schema_list_json() 只在 --schemes 时调用。
    refresh_deployed_schemas();

    return ensure_session();
}

void RimeEngine::refresh_deployed_schemas()
{
    deployed_schemas_.clear();
    if (api_ == nullptr) {
        return;
    }
    RimeSchemaList list = {};
    if (api_->get_schema_list(&list)) {
        for (size_t i = 0; i < list.size; ++i) {
            if (list.list[i].schema_id != nullptr) {
                deployed_schemas_.insert(list.list[i].schema_id);
            }
        }
        api_->free_schema_list(&list);
    }
    logging::info("deployed schemas: %zu", deployed_schemas_.size());
}

bool RimeEngine::ensure_session()
{
    if (api_ == nullptr) {
        return false;
    }
    if (session_ != 0) {
        return true;
    }
    session_ = api_->create_session();
    if (session_ == 0) {
        g_printerr("cyime-linux-engine: cannot create Rime session\n");
        return false;
    }
    return true;
}

void RimeEngine::focus_in()
{
    ensure_session();
}

void RimeEngine::focus_out()
{
    reset();
}

void RimeEngine::reset()
{
    if (api_ != nullptr && session_ != 0) {
        api_->clear_composition(session_);
    }
}

RimeKeyResult RimeEngine::process_key(std::uint32_t keyval, std::uint32_t state)
{
    if (!ensure_session()) {
        return {};
    }

    // Rime uses the X11 modifier bits; IBus uses the same low bits.
    const int mask = static_cast<int>(state & 0xffu);
    const bool accepted = api_->process_key(session_, static_cast<int>(keyval), mask) != 0;

    // T9 is asynchronous: its processor only queues what should reach Rime, and
    // this call performs it. Skipping it leaves every key "accepted" while the
    // preedit stays empty, which is exactly how the T9 port first looked broken.
    // The Android client does the same after each key (RimeEngine.kt:1128/1294).
    // Harmless for non-T9 schemas: the plugin reports no active processor.
    flush_t9();

    return collect_result(accepted);
}

void RimeEngine::load_t9_hooks()
{
    // The plugin exports plain C entry points (cyime_t9_flush / cyime_t9_available
    // in librime-t9/src/t9_c_api.cc), and CMake links librime-t9.so directly when
    // building against the fork. So this is a normal symbol reference, not a
    // runtime lookup: RTLD_NOLOAD on a path librime dlopen'ed does not reliably
    // resolve, and the plugin must be loaded before this runs anyway (librime
    // loads it during initialize()).
    t9_flush_ = &cyime_t9_flush;
    g_printerr("cyime-linux-engine: t9 plugin hooked\n");
}

void RimeEngine::flush_t9()
{
    if (t9_flush_ == nullptr) {
        return;
    }
    t9_flush_();
}

RimeKeyResult RimeEngine::select_candidate(std::size_t index)
{
    if (!ensure_session()) {
        return {};
    }
    const bool accepted = api_->select_candidate_on_current_page(session_, index) != 0;
    return collect_result(accepted);
}

RimeKeyResult RimeEngine::change_page(bool backward)
{
    if (!ensure_session()) {
        return {};
    }
    const bool accepted = api_->change_page(session_, backward ? True : False) != 0;
    return collect_result(accepted);
}

void RimeEngine::apply_config(const AppConfig &config)
{
    if (!ensure_session()) {
        return;
    }

    // 方案名 + 每页候选数 -> 实际档位。
    //
    // CyIME 的每种输入法预生成了 7 套同名方案（cyime_pinyin_3 … _9），
    // 彼此只差 schema_id 和 menu/page_size。设置页的「每页候选数」不应该
    // 去改菜单配置（那要重新部署），而是直接切到对应档位——与 Windows
    // 的做法一致，切换是即时的。
    //
    // **但只能切到「已部署」的档位。** Rime 只部署 schema_list 里列出的方案，
    // 而 rime_api 的 select_schema() 对不存在的 id 也返回 true（实测
    // cyime_pinyin_5 与 nonexistent_x 都返回 1 但零候选），所以不能靠返回值
    // 判断成败——切到未部署的档位会让整个输入法彻底打不出字。
    // 这里改成先查已部署方案列表，找不到就不切，退回用户原本选的那个。
    std::string wanted = config.schema;
    {
        static const std::regex kCyimeBase(R"(^cyime_([a-z]+)(?:_[0-9])?$)");
        std::smatch m;
        if (std::regex_match(wanted, m, kCyimeBase)) {
            const int page = std::clamp(config.page_size, 3, 9);
            const std::string candidate =
                "cyime_" + m[1].str() + "_" + std::to_string(page);
            // 只有确实部署过的档位才切过去。
            if (deployed_schemas_.count(candidate) != 0) {
                wanted = candidate;
            } else {
                // 该档位没部署：保持当前方案不变。若当前方案已是同一输入法的
                // 别的档位，也照样留着——用户至少还能打字。
                wanted = config.schema;
            }
        }
    }

    if (!wanted.empty() && wanted != current_schema_) {
        api_->select_schema(session_, wanted.c_str());
        current_schema_ = wanted;
    }
    logging::info("apply_config: traditional=%d emoji=%d symbol=%d greek=%d",
                  config.traditional ? 1 : 0, config.emoji ? 1 : 0,
                  config.symbol_names ? 1 : 0, config.greek_letters ? 1 : 0);
    api_->set_option(session_, "ascii_mode", config.ascii_mode ? True : False);
    api_->set_option(session_, "ascii_punct",
                     config.chinese_punctuation ? False : True);
    // Built-in option: punctuation and spaces go full-width, letters and digits
    // stay half-width. No redeploy needed, so the toggle takes effect at once.
    api_->set_option(session_, "full_shape", config.full_shape ? True : False);

    // Chinese output toggles. These are plain Rime options: the schema decides
    // whether a matching simplifier/filter exists, so setting an option the
    // current schema does not declare is harmless. Names are documented in
    // config.h; symbol_names and greek_letters are CyIME's own (declared by its
    // schemes and lua filters), the other two are Rime's.
    api_->set_option(session_, "traditionalization",
                     config.traditional ? True : False);
    api_->set_option(session_, "emoji", config.emoji ? True : False);
    api_->set_option(session_, "cyime_symbol_names",
                     config.symbol_names ? True : False);
    api_->set_option(session_, "cyime_greek_letters",
                     config.greek_letters ? True : False);

    // These two are on by default in Rime, so the switch works by *turning them
    // off*: the consumers read a negated option.
    //   _cyime_datetime_off  CyIME's cyime_datetime filter (rime_ice instead uses
    //                        date_translator, which has no switch — see docs)
    //   cyime_v_mode_off     lua/v_filter.lua, patched to honour it
    api_->set_option(session_, "_cyime_datetime_off",
                     config.date_time_candidates ? False : True);
    api_->set_option(session_, "cyime_v_mode_off",
                     config.v_mode ? False : True);
}

bool RimeEngine::select_schema(const std::string &schema_id)
{
    if (!ensure_session() || schema_id.empty()) {
        return false;
    }
    if (schema_id == current_schema_) {
        return true;
    }
    if (!api_->select_schema(session_, schema_id.c_str())) {
        return false;
    }
    current_schema_ = schema_id;
    return true;
}

bool RimeEngine::reopen_for_redeploy()
{
    if (api_ == nullptr || !initialized_ || user_data_dir_.empty()) {
        return false;
    }
    const std::string previous_schema = current_schema_;

    // Finalize the old service (its ConfigComponent cached the compiled schema
    // and dictionary tables), then initialize again from the freshly deployed
    // user data. Skip maintenance here: the --dictionary CLI already deployed
    // with full_check before writing the reload marker.
    api_->finalize();
    session_ = 0;
    initialized_ = false;
    api_ = nullptr;
    deployed_schemas_.clear();

    api_ = rime_get_api();
    if (api_ == nullptr) {
        return false;
    }
    RimeTraits traits = {};
    RIME_STRUCT_INIT(RimeTraits, traits);
    traits.shared_data_dir = shared_data_dir_.c_str();
    traits.user_data_dir = user_data_dir_.c_str();
    traits.distribution_name = kDistributionName;
    traits.distribution_code_name = kDistributionCodeName;
    traits.distribution_version = kDistributionVersion;
    traits.app_name = kAppName;
    traits.min_log_level = 1;
    traits.log_dir = log_dir_.c_str();
    traits.modules = kModules;
    api_->setup(&traits);
    api_->initialize(&traits);
    initialized_ = true;
    load_t9_hooks();
    learned_marks::reset_cache();
    refresh_deployed_schemas();

    if (!ensure_session()) {
        return false;
    }
    if (!previous_schema.empty()) {
        if (!api_->select_schema(session_, previous_schema.c_str())) {
            return false;
        }
        current_schema_ = previous_schema;
    }
    return true;
}

bool RimeEngine::redeploy()
{
    if (api_ == nullptr || !initialized_) {
        return false;
    }
    // Rime compiles the YAML tables (including the punctuator) at deploy time, so
    // a freshly written *.custom.yaml is invisible until this runs. full_check
    // forces a rebuild even when config_version did not change.
    api_->start_maintenance(True);
    api_->join_maintenance_thread();
    return true;
}

std::string RimeEngine::schema_list_json()
{
    if (api_ == nullptr) {
        return "[]";
    }

    RimeSchemaList list = {};
    nlohmann::json result = nlohmann::json::array();
    if (api_->get_schema_list(&list)) {
        for (size_t i = 0; i < list.size; ++i) {
            const std::string id =
                list.list[i].schema_id != nullptr ? list.list[i].schema_id : "";
            // 顺便记下哪些方案真的部署过：apply_config 切档位时要靠这个判断，
            // 否则会切到一个不存在的档位（select_schema 对不存在的 id 也返回
            // true，但没有任何候选，等于输入法废掉）。
            if (!id.empty()) {
                deployed_schemas_.insert(id);
            }
            result.push_back({
                {"id", id},
                {"name", list.list[i].name != nullptr ? list.list[i].name : ""},
            });
        }
        api_->free_schema_list(&list);
    }
    return result.dump();
}

bool RimeEngine::is_composing() const
{
    if (api_ == nullptr || session_ == 0) {
        return false;
    }
    // api_ is const here only in the sense that we do not modify it; librime's
    // get_context takes a non-const session id, hence the cast on the copy.
    RimeSessionId session = session_;
    RIME_STRUCT(RimeContext, context);
    if (!api_->get_context(session, &context)) {
        return false;
    }
    const bool composing = context.composition.preedit != nullptr &&
                           context.composition.preedit[0] != '\0';
    api_->free_context(&context);
    return composing;
}

RimeKeyResult RimeEngine::collect_result(bool accepted)
{
    RimeKeyResult result;
    result.accepted = accepted;

    RIME_STRUCT(RimeCommit, commit);
    if (api_->get_commit(session_, &commit)) {
        if (commit.text != nullptr) {
            result.commit = commit.text;
        }
        api_->free_commit(&commit);
    }

    RIME_STRUCT(RimeContext, context);
    if (api_->get_context(session_, &context)) {
        if (context.composition.preedit != nullptr) {
            result.preedit = context.composition.preedit;
            result.cursor = context.composition.cursor_pos;
        }

        const RimeMenu &menu = context.menu;
        result.page_no = menu.page_no;
        result.page_size = menu.page_size;
        result.is_last_page = menu.is_last_page != 0;
        result.highlighted = menu.highlighted_candidate_index;
        if (menu.candidates != nullptr) {
            for (int i = 0; i < menu.num_candidates; ++i) {
                RimeCandidateInfo candidate;
                if (menu.candidates[i].text != nullptr) {
                    candidate.text = menu.candidates[i].text;
                }
                if (menu.candidates[i].comment != nullptr) {
                    candidate.comment = menu.candidates[i].comment;
                }
                result.candidates.push_back(std::move(candidate));
            }
        }
        api_->free_context(&context);
    }

    if (!result.candidates.empty() && result.page_size > 0) {
        // 自造词角标：候选是否为自己学过、基础词典里没有的整词。
        const std::size_t offset =
            static_cast<std::size_t>(std::max(0, result.page_no)) *
            static_cast<std::size_t>(result.page_size);
        const std::vector<bool> learned = learned_marks::marks(
            static_cast<std::uintptr_t>(session_), current_schema_, offset,
            result.candidates.size());
        for (std::size_t i = 0; i < result.candidates.size() && i < learned.size(); ++i) {
            result.candidates[i].learned = learned[i];
        }
    }

    if (!result.commit.empty()) {
        result.accepted = true;
    }
    return result;
}

bool RimeEngine::run_selftest()
{
    const std::uint32_t keys[] = {0x6e, 0x69, 0x68, 0x61, 0x6f, 0x20};
    std::string committed;
    for (std::uint32_t key : keys) {
        RimeKeyResult result = process_key(key, 0);
        committed += result.commit;
    }
    reset();

    std::printf("selftest commit: %s\n", committed.c_str());
    return committed == "你好";
}
