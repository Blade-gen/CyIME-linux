// SPDX-License-Identifier: GPL-3.0-only
#include "learned_marks.h"

// 这些头文件来自仓库里的 librime fork 源码，不是系统的 1.10 头文件。
// 本文件在 CMake 里单独为该源文件加 fork 的 include 目录。
#include <rime/candidate.h>
#include <rime/config.h>
#include <rime/context.h>
#include <rime/dict/reverse_lookup_dictionary.h>
#include <rime/dict/vocabulary.h>
#include <rime/gear/translator_commons.h>
#include <rime/menu.h>
#include <rime/schema.h>
#include <rime/service.h>

#include <memory>
#include <utility>

namespace learned_marks {
namespace {

std::string g_cached_dict;
std::unique_ptr<rime::ReverseLookupDictionary> g_reverse;

}  // namespace

void reset_cache()
{
    g_reverse.reset();
    g_cached_dict.clear();
}

std::vector<bool> marks(std::uintptr_t session_id, const std::string &schema_id,
                        std::size_t offset, std::size_t count)
{
    std::vector<bool> result(count, false);
    if (session_id == 0 || count == 0) {
        return result;
    }
    auto session = rime::Service::instance().GetSession(
        static_cast<rime::SessionId>(session_id));
    if (!session) {
        return result;
    }
    rime::Context *context = session->context();
    if (context == nullptr || context->composition().empty()) {
        return result;
    }
    auto menu = context->composition().back().menu;
    if (!menu) {
        return result;
    }

    // 逆查词典：当前方案 translator/dictionary 给定的主词库里有没有这个词。
    // 基础词典里已有的词不算自造词（Android 同逻辑：否则常见词几乎都带角标）。
    std::string dict_name;
    if (session->schema() != nullptr && session->schema()->config() != nullptr) {
        session->schema()->config()->GetString("translator/dictionary", &dict_name);
    }
    const std::string cache_key = dict_name;
    if (cache_key != g_cached_dict) {
        g_reverse.reset();
        g_cached_dict.clear();
        if (!dict_name.empty()) {
            auto *component = dynamic_cast<rime::ReverseLookupDictionaryComponent *>(
                rime::ReverseLookupDictionary::Require("reverse_lookup_dictionary"));
            if (component != nullptr) {
                std::unique_ptr<rime::ReverseLookupDictionary> reverse(
                    component->Create(dict_name));
                if (reverse && reverse->Load()) {
                    g_reverse = std::move(reverse);
                }
            }
            g_cached_dict = dict_name;
        }
    }

    for (std::size_t i = 0; i < count && offset + i < menu->candidate_count(); ++i) {
        auto genuine = rime::Candidate::GetGenuineCandidate(menu->GetCandidateAt(offset + i));
        if (!genuine) {
            continue;
        }
        const rime::DictEntry *entry = nullptr;
        if (auto sentence = rime::As<rime::Sentence>(genuine)) {
            if (sentence->components().size() == 1) {
                entry = &sentence->components().front();
            }
        } else if (auto phrase = rime::As<rime::Phrase>(genuine)) {
            entry = &phrase->entry();
        }
        if (entry == nullptr || entry->commit_count <= 0) {
            continue;
        }
        std::size_t chars = 0;
        for (unsigned char c : entry->text) {
            chars += (c & 0xC0) != 0x80;
        }
        if (chars < 2) {
            continue;
        }
        std::string code;
        const bool in_system_dictionary =
            g_reverse && g_reverse->ReverseLookup(entry->text, &code);
        result[i] = !in_system_dictionary;
    }
    (void)schema_id;
    return result;
}

}  // namespace learned_marks
