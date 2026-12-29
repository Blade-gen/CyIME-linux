// SPDX-License-Identifier: GPL-3.0-only
#include "wordbook.h"

#include "schemes.h"

#include <glib.h>
#include <glib/gstdio.h>

#include <nlohmann/json.hpp>

#include <algorithm>
#include <cctype>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <set>
#include <utility>
#include <vector>

namespace wordbook {
namespace {

struct CatalogEntry {
    const char *id;
    const char *name;
    const char *category;
};

// 与 Android CellDictionaryCatalog 一致（名字、分类、顺序）。
const CatalogEntry kBuiltinCatalog[] = {
    {"builtin_arknights", "明日方舟", "电子游戏"},
    {"builtin_dota2", "Dota2", "电子游戏"},
    {"builtin_cs2", "CS2 / CSGO", "电子游戏"},
    {"builtin_gacha", "抽卡游戏", "电子游戏"},
    {"builtin_genshin", "原神", "电子游戏"},
    {"builtin_hsr", "崩坏：星穹铁道", "电子游戏"},
    {"builtin_wuwa", "鸣潮", "电子游戏"},
    {"builtin_endfield", "明日方舟：终末地", "电子游戏"},
    {"builtin_zzz", "绝区零", "电子游戏"},
    {"builtin_honkai3", "崩坏3", "电子游戏"},
    {"builtin_bluearchive", "蔚蓝档案", "电子游戏"},
    {"builtin_onmyoji", "阴阳师", "电子游戏"},
    {"builtin_programming", "编程常用", "编程与 AI"},
    {"builtin_llm", "大模型", "编程与 AI"},
    {"builtin_ml", "机器学习", "编程与 AI"},
    {"builtin_math", "数学", "自然科学"},
    {"builtin_wenshi", "文史", "人文科学"},
    {"builtin_movie", "电影", "娱乐"},
    {"builtin_anime", "动漫", "娱乐"},
};

constexpr const char *kPackName = "user_cyime_builtin_cells";
// 「我的短语」单独存一个文件，不用 rime-ice 模板自带的 custom_phrase.txt：
// 那个文件里有 35 条示例短语（输入 u 出「有」、输入 ig 出「一个」…），直接
// 拿来当用户短语会在打开功能时改变正常输入。Windows 的短语也是独立存储。
constexpr const char *kPhrasesDictName = "cyime_phrases";
constexpr const char *kManagedBegin = "# >>> CYIME MANAGED DICTIONARY PATCH";
constexpr const char *kManagedEnd = "# <<< CYIME MANAGED DICTIONARY PATCH";

std::string trim_copy(const std::string &value)
{
    const auto begin = value.find_first_not_of(" \t\r\n");
    if (begin == std::string::npos) {
        return {};
    }
    const auto end = value.find_last_not_of(" \t\r\n");
    return value.substr(begin, end - begin + 1);
}

bool read_file(const std::string &path, std::string *out)
{
    gchar *contents = nullptr;
    gsize length = 0;
    GError *error = nullptr;
    if (!g_file_get_contents(path.c_str(), &contents, &length, &error)) {
        if (error != nullptr) {
            g_error_free(error);
        }
        return false;
    }
    out->assign(contents, length);
    g_free(contents);
    return true;
}

bool write_file(const std::string &path, const std::string &contents)
{
    const auto slash = path.find_last_of('/');
    if (slash != std::string::npos && slash > 0) {
        const std::string parent = path.substr(0, slash);
        g_mkdir_with_parents(parent.c_str(), 0700);
    }
    return g_file_set_contents(path.c_str(), contents.data(),
                               static_cast<gssize>(contents.size()), nullptr) != FALSE;
}

bool dir_exists(const std::string &path)
{
    return g_file_test(path.c_str(), G_FILE_TEST_IS_DIR) != FALSE;
}

std::vector<std::string> split_lines(const std::string &text)
{
    std::vector<std::string> lines;
    std::size_t start = 0;
    while (start <= text.size()) {
        const std::size_t at = text.find('\n', start);
        std::string line = at == std::string::npos
                               ? text.substr(start)
                               : text.substr(start, at - start);
        if (!line.empty() && line.back() == '\r') {
            line.pop_back();
        }
        if (at == std::string::npos) {
            if (!line.empty()) {
                lines.push_back(line);
            }
            break;
        }
        lines.push_back(std::move(line));
        start = at + 1;
    }
    return lines;
}

std::string join_lines(const std::vector<std::string> &lines)
{
    std::string out;
    for (const auto &line : lines) {
        out += line;
        out += '\n';
    }
    return out;
}

std::string executable_dir()
{
    gchar *target = g_file_read_link("/proc/self/exe", nullptr);
    if (target == nullptr) {
        return {};
    }
    std::string path(target);
    g_free(target);
    const auto slash = path.find_last_of('/');
    if (slash == std::string::npos) {
        return {};
    }
    return path.substr(0, slash);
}

std::string data_root()
{
    return std::string(g_get_user_data_dir()) + "/cyime-linux";
}

std::string builtin_state_path()
{
    return data_root() + "/cyime-builtins.json";
}

std::string custom_phrase_path()
{
    return user_dir() + "/" + kPhrasesDictName + ".txt";
}

bool known_builtin(const std::string &id)
{
    for (const auto &entry : kBuiltinCatalog) {
        if (id == entry.id) {
            return true;
        }
    }
    return false;
}

int count_dict_words(const std::string &path)
{
    std::string text;
    if (!read_file(path, &text)) {
        return 0;
    }
    int count = 0;
    bool body = false;
    for (const auto &raw : split_lines(text)) {
        const std::string line = trim_copy(raw);
        if (!body) {
            if (line == "...") {
                body = true;
            }
            continue;
        }
        if (line.empty() || line[0] == '#') {
            continue;
        }
        if (raw.find('\t') != std::string::npos) {
            ++count;
        }
    }
    return count;
}

std::vector<std::string> parse_enabled_state(const std::string &path,
                                             bool *ok)
{
    *ok = false;
    std::string text;
    if (!read_file(path, &text)) {
        return {};
    }
    try {
        const nlohmann::json root = nlohmann::json::parse(text);
        if (!root.is_object() || !root.contains("enabled") ||
            !root["enabled"].is_array()) {
            return {};
        }
        std::vector<std::string> ids;
        for (const auto &item : root["enabled"]) {
            if (!item.is_string()) {
                continue;
            }
            const std::string id = item.get<std::string>();
            if (known_builtin(id)) {
                ids.push_back(id);
            }
        }
        *ok = true;
        return ids;
    } catch (const nlohmann::json::exception &) {
        return {};
    }
}

// 还没有状态文件时看主词典 import_tables 里已经内置了哪些（当前安装包里的
// cyime.dict.yaml 直接 import 了 cell_builtin_arknights）。面板据此显示初始开关。
std::vector<std::string> detect_enabled_from_main_dict()
{
    std::string text;
    if (!read_file(user_dir() + "/cyime.dict.yaml", &text)) {
        return {};
    }
    std::vector<std::string> ids;
    for (const auto &raw : split_lines(text)) {
        const std::string line = trim_copy(raw);
        if (line.size() <= 14 || line.compare(0, 2, "- ") != 0) {
            continue;
        }
        const std::string name = trim_copy(line.substr(2));
        if (name.compare(0, 13, "cell_builtin_") != 0) {
            continue;
        }
        const std::string id = name.substr(5);  // cell_builtin_x -> builtin_x
        if (known_builtin(id) &&
            std::find(ids.begin(), ids.end(), id) == ids.end()) {
            ids.push_back(id);
        }
    }
    return ids;
}

std::string make_managed_block(bool has_phrases, bool has_packs)
{
    if (!has_phrases && !has_packs) {
        return {};
    }
    std::string out;
    out += "  ";
    out += kManagedBegin;
    out += "\n";
    if (has_phrases) {
        out += "  \"engine/translators/@before 0\": table_translator@custom_phrase\n";
        out += "  custom_phrase:\n";
        out += "    dictionary: \"\"\n";
        out += "    user_dict: ";
        out += kPhrasesDictName;
        out += "\n";
        out += "    db_class: stabledb\n";
        out += "    enable_completion: false\n";
        out += "    enable_sentence: false\n";
        out += "    initial_quality: 99\n";
    }
    if (has_packs) {
        out += "  \"translator/packs/+\": [\"";
        out += kPackName;
        out += "\"]\n";
    }
    out += "  ";
    out += kManagedEnd;
    out += "\n";
    return out;
}

bool only_patch_left(const std::vector<std::string> &lines)
{
    for (const auto &raw : lines) {
        const std::string line = trim_copy(raw);
        if (line.empty() || line[0] == '#') {
            continue;
        }
        if (line != "patch:") {
            return false;
        }
    }
    return true;
}

// 把 our managed block 同步进一个 <schema>.custom.yaml，保留其它内容。
bool patch_custom_yaml(const std::string &path, const std::string &block,
                       std::string *error)
{
    std::string text;
    const bool exists = read_file(path, &text);
    std::vector<std::string> lines = split_lines(text);

    int begin = -1;
    int end = -1;
    for (int i = 0; i < static_cast<int>(lines.size()); ++i) {
        const std::string t = trim_copy(lines[i]);
        if (t == kManagedBegin && begin < 0) {
            begin = i;
        } else if (t == kManagedEnd && begin >= 0 && end < 0) {
            end = i;
        }
    }

    std::vector<std::string> block_lines = split_lines(block);
    if (begin >= 0 && end > begin) {
        std::vector<std::string> out;
        out.insert(out.end(), lines.begin(), lines.begin() + begin);
        out.insert(out.end(), block_lines.begin(), block_lines.end());
        out.insert(out.end(), lines.begin() + end + 1, lines.end());
        lines.swap(out);
    } else if (!block_lines.empty()) {
        // 找到顶层 patch: 行；没有就追加一段。
        int patch_at = -1;
        for (int i = 0; i < static_cast<int>(lines.size()); ++i) {
            const std::string t = trim_copy(lines[i]);
            if (t == "patch:" ||
                (t.size() > 6 && t.compare(0, 6, "patch:") == 0 &&
                 (t[6] == ' ' || t[6] == '\t' || t[6] == '#'))) {
                patch_at = i;
                break;
            }
        }
        if (patch_at < 0) {
            std::string out = text;
            if (!out.empty() && out.back() != '\n') {
                out += '\n';
            }
            if (!out.empty()) {
                out += '\n';
            }
            out += "patch:\n";
            out += block;
            return write_file(path, out);
        }
        std::vector<std::string> out;
        out.insert(out.end(), lines.begin(), lines.begin() + patch_at + 1);
        out.insert(out.end(), block_lines.begin(), block_lines.end());
        out.insert(out.end(), lines.begin() + patch_at + 1, lines.end());
        lines.swap(out);
    } else if (begin < 0) {
        return true;  // 没有要写的内容，也没碰过这个文件
    }

    if (block_lines.empty() && only_patch_left(lines)) {
        g_remove(path.c_str());
        return true;
    }
    const std::string result = join_lines(lines);
    if (exists && result == text) {
        return true;
    }
    if (!write_file(path, result)) {
        if (error != nullptr) {
            *error = "无法写入 " + path;
        }
        return false;
    }
    return true;
}

bool uses_cyime_main_dict(const std::string &schema_text)
{
    for (const auto &raw : split_lines(schema_text)) {
        const std::string line = trim_copy(raw);
        if (line.compare(0, 11, "dictionary:") != 0) {
            continue;
        }
        std::string value = trim_copy(line.substr(11));
        if (value.size() >= 2 &&
            ((value.front() == '"' && value.back() == '"') ||
             (value.front() == '\'' && value.back() == '\''))) {
            value = value.substr(1, value.size() - 2);
        }
        return value == "cyime";
    }
    return false;
}

bool ends_with(const std::string &value, const std::string &suffix)
{
    return value.size() >= suffix.size() &&
           value.compare(value.size() - suffix.size(), suffix.size(), suffix) == 0;
}

std::string default_phrase_header()
{
    return "# Rime table\n"
           "# coding: utf-8\n"
           "#@/db_name\tcyime_phrases.txt\n"
           "#@/db_type\ttabledb\n"
           "#\n";
}

std::vector<Phrase> parse_phrase_text(const std::string &text)
{
    std::vector<Phrase> phrases;
    for (const auto &raw : split_lines(text)) {
        const std::string line = trim_copy(raw);
        if (line.empty() || line[0] == '#') {
            continue;
        }
        const std::size_t first = line.find('\t');
        if (first == std::string::npos) {
            continue;
        }
        Phrase phrase;
        phrase.word = line.substr(0, first);
        const std::size_t second = line.find('\t', first + 1);
        phrase.code = second == std::string::npos
                          ? line.substr(first + 1)
                          : line.substr(first + 1, second - first - 1);
        phrase.word = trim_copy(phrase.word);
        phrase.code = trim_copy(phrase.code);
        if (phrase.word.empty() || phrase.code.empty()) {
            continue;
        }
        if (second != std::string::npos) {
            const std::string weight_text = trim_copy(line.substr(second + 1));
            if (!weight_text.empty()) {
                char *end = nullptr;
                const long weight = std::strtol(weight_text.c_str(), &end, 10);
                if (end != weight_text.c_str()) {
                    phrase.has_weight = true;
                    phrase.weight = static_cast<int>(weight);
                }
            }
        }
        phrases.push_back(std::move(phrase));
    }
    return phrases;
}

bool load_phrases_json(const std::string &path, std::vector<Phrase> *out,
                       std::string *error)
{
    std::string text;
    if (!read_file(path, &text)) {
        if (error != nullptr) {
            *error = "无法读取 " + path;
        }
        return false;
    }
    try {
        const nlohmann::json root = nlohmann::json::parse(text);
        if (!root.is_array()) {
            if (error != nullptr) {
                *error = "短语数据不是数组";
            }
            return false;
        }
        std::vector<Phrase> phrases;
        for (const auto &item : root) {
            if (!item.is_object()) {
                continue;
            }
            Phrase phrase;
            phrase.word = item.value("word", std::string());
            phrase.code = item.value("code", std::string());
            phrase.word = trim_copy(phrase.word);
            phrase.code = trim_copy(phrase.code);
            if (phrase.word.empty() || phrase.code.empty()) {
                if (error != nullptr) {
                    *error = "短语或编码不能为空";
                }
                return false;
            }
            if (phrase.word.find_first_of("\t\r\n") != std::string::npos ||
                phrase.code.find_first_of("\t\r\n") != std::string::npos) {
                if (error != nullptr) {
                    *error = "短语里不能包含换行或制表符";
                }
                return false;
            }
            if (phrase.code.size() > 64) {
                if (error != nullptr) {
                    *error = "编码过长";
                }
                return false;
            }
            if (item.contains("weight") && item["weight"].is_number_integer()) {
                phrase.has_weight = true;
                phrase.weight = item["weight"].get<int>();
            }
            phrases.push_back(std::move(phrase));
        }
        if (phrases.size() > 1000) {
            if (error != nullptr) {
                *error = "最多 1,000 条短语";
            }
            return false;
        }
        *out = std::move(phrases);
        return true;
    } catch (const nlohmann::json::exception &exception) {
        if (error != nullptr) {
            *error = std::string("解析短语数据失败：") + exception.what();
        }
        return false;
    }
}

bool load_builtins_json(const std::string &path, std::vector<std::string> *out,
                        std::string *error)
{
    std::string text;
    if (!read_file(path, &text)) {
        if (error != nullptr) {
            *error = "无法读取 " + path;
        }
        return false;
    }
    try {
        const nlohmann::json root = nlohmann::json::parse(text);
        if (!root.is_array()) {
            if (error != nullptr) {
                *error = "内置词库数据不是数组";
            }
            return false;
        }
        std::vector<std::string> ids;
        for (const auto &item : root) {
            if (!item.is_string()) {
                continue;
            }
            const std::string id = item.get<std::string>();
            if (!known_builtin(id)) {
                if (error != nullptr) {
                    *error = "未知的内置词库：" + id;
                }
                return false;
            }
            if (std::find(ids.begin(), ids.end(), id) == ids.end()) {
                ids.push_back(id);
            }
        }
        // 按目录顺序归一，生成的 pack 稳定。
        std::vector<std::string> ordered;
        for (const auto &entry : kBuiltinCatalog) {
            if (std::find(ids.begin(), ids.end(), entry.id) != ids.end()) {
                ordered.emplace_back(entry.id);
            }
        }
        *out = std::move(ordered);
        return true;
    } catch (const nlohmann::json::exception &exception) {
        if (error != nullptr) {
            *error = std::string("解析内置词库数据失败：") + exception.what();
        }
        return false;
    }
}

}  // namespace

std::string user_dir()
{
    return schemes::user_dir();
}

std::string builtin_asset_dir()
{
    if (const char *env = g_getenv("CYIME_CELL_DICTS");
        env != nullptr && *env != '\0' && dir_exists(env)) {
        return env;
    }
    const std::string installed =
        "/usr/share/cyime-linux/schemes/cell_dictionaries";
    if (dir_exists(installed)) {
        return installed;
    }
    const std::string exe = executable_dir();
    if (!exe.empty()) {
        for (const char *tail :
             {"/../../share/cyime-linux/schemes/cell_dictionaries",
              "/../app/src/main/assets/cell_dictionaries"}) {
            const std::string candidate = exe + tail;
            if (dir_exists(candidate)) {
                return candidate;
            }
        }
    }
    const std::string user_scheme =
        data_root() + "/schemes/cell_dictionaries";
    if (dir_exists(user_scheme)) {
        return user_scheme;
    }
    return installed;
}

std::vector<Phrase> load_phrases()
{
    std::string text;
    if (!read_file(custom_phrase_path(), &text)) {
        return {};
    }
    return parse_phrase_text(text);
}

bool reconcile(std::string *error)
{
    const std::string dir = user_dir();
    g_mkdir_with_parents(dir.c_str(), 0700);

    const bool has_phrases = !load_phrases().empty();
    std::vector<std::string> applied_imports;
    for (const auto &info : imports()) {
        if (info.applied) {
            applied_imports.push_back(info.id);
        }
    }
    bool state_ok = false;
    const std::vector<std::string> state_ids =
        parse_enabled_state(builtin_state_path(), &state_ok);
    // 只要用户应用过导入词库，内置词库（至少当前内置的明日方舟）也必须
    // 交给 pack 控制：先落一份内置词库状态，再摘掉主词典里的内置 import。
    const bool builtins_managed = state_ok || !applied_imports.empty();
    std::vector<std::string> enabled =
        state_ok ? state_ids
                 : (builtins_managed ? detect_enabled_from_main_dict()
                                     : std::vector<std::string>{});
    if (!state_ok && builtins_managed) {
        nlohmann::json root;
        root["enabled"] = enabled;
        if (!write_file(builtin_state_path(), root.dump(2) + "\n")) {
            if (error != nullptr) {
                *error = "无法写入 " + builtin_state_path();
            }
            return false;
        }
    }
    const bool has_packs =
        builtins_managed && (!enabled.empty() || !applied_imports.empty());

    if (builtins_managed) {
        // 主词典里的 cell_builtin_arknights 改由 pack 控制：先摘掉，
        // 否则关闭「明日方舟」时它还会从主词典里出来。
        const std::string dict_path = dir + "/cyime.dict.yaml";
        std::string dict_text;
        if (read_file(dict_path, &dict_text)) {
            std::vector<std::string> kept;
            bool changed = false;
            for (const auto &line : split_lines(dict_text)) {
                if (trim_copy(line) == "- cell_builtin_arknights") {
                    changed = true;
                    continue;
                }
                kept.push_back(line);
            }
            if (changed && !write_file(dict_path, join_lines(kept))) {
                if (error != nullptr) {
                    *error = "无法更新 " + dict_path;
                }
                return false;
            }
        }

        if (has_packs) {
            for (const auto &id : enabled) {
                const std::string name = std::string("cell_") + id;
                const std::string source =
                    builtin_asset_dir() + "/" + name + ".dict.yaml";
                const std::string target = dir + "/" + name + ".dict.yaml";
                std::string dict_body;
                if (!read_file(source, &dict_body)) {
                    if (error != nullptr) {
                        *error = "找不到内置词库文件：" + source;
                    }
                    return false;
                }
                if (!write_file(target, dict_body)) {
                    if (error != nullptr) {
                        *error = "无法写入 " + target;
                    }
                    return false;
                }
            }
            for (const auto &id : applied_imports) {
                const std::string name = std::string("cell_") + id;
                const std::string source = imported_file_path(id);
                const std::string target = dir + "/" + name + ".dict.yaml";
                std::string dict_body;
                if (!read_file(source, &dict_body)) {
                    if (error != nullptr) {
                        *error = "找不到导入词库文件：" + source;
                    }
                    return false;
                }
                if (!write_file(target, dict_body)) {
                    if (error != nullptr) {
                        *error = "无法写入 " + target;
                    }
                    return false;
                }
            }
        }

        const std::string pack_path =
            dir + "/" + std::string(kPackName) + ".dict.yaml";
        if (has_packs) {
            std::string pack =
                "---\nname: " + std::string(kPackName) +
                "\nversion: \"1\"\nsort: by_weight\n"
                "use_preset_vocabulary: false\nimport_tables:\n";
            for (const auto &id : enabled) {
                pack += "  - cell_" + id + "\n";
            }
            for (const auto &id : applied_imports) {
                pack += "  - cell_" + id + "\n";
            }
            pack += "...\n";
            if (!write_file(pack_path, pack)) {
                if (error != nullptr) {
                    *error = "无法写入 " + pack_path;
                }
                return false;
            }
        } else {
            g_remove(pack_path.c_str());
        }
    }

    const std::string block = make_managed_block(has_phrases, has_packs);
    GError *gerror = nullptr;
    GDir *dir_handle = g_dir_open(dir.c_str(), 0, &gerror);
    if (dir_handle == nullptr) {
        if (error != nullptr) {
            *error = "无法打开用户 Rime 目录";
        }
        if (gerror != nullptr) {
            g_error_free(gerror);
        }
        return false;
    }
    const std::string suffix = ".schema.yaml";
    while (const char *name = g_dir_read_name(dir_handle)) {
        const std::string file(name);
        if (!ends_with(file, suffix)) {
            continue;
        }
        std::string schema_text;
        if (!read_file(dir + "/" + file, &schema_text) ||
            !uses_cyime_main_dict(schema_text)) {
            continue;
        }
        const std::string stem = file.substr(0, file.size() - suffix.size());
        const std::string custom = dir + "/" + stem + ".custom.yaml";
        if (!patch_custom_yaml(custom, block, error)) {
            g_dir_close(dir_handle);
            return false;
        }
    }
    g_dir_close(dir_handle);
    return true;
}

static bool write_phrases_file(const std::vector<Phrase> &phrases,
                               std::string *error)
{
    std::string header;
    std::string old_text;
    if (read_file(custom_phrase_path(), &old_text)) {
        for (const auto &line : split_lines(old_text)) {
            const std::string trimmed = trim_copy(line);
            if (trimmed.empty() || trimmed[0] == '#') {
                header += line;
                header += '\n';
                continue;
            }
            break;
        }
    }
    if (header.empty()) {
        header = default_phrase_header();
    }
    std::string body;
    for (const auto &phrase : phrases) {
        body += phrase.word;
        body += '\t';
        body += phrase.code;
        if (phrase.has_weight) {
            body += '\t';
            body += std::to_string(phrase.weight);
        }
        body += '\n';
    }
    if (!write_file(custom_phrase_path(), header + body)) {
        if (error != nullptr) {
            *error = "无法写入 " + custom_phrase_path();
        }
        return false;
    }
    return true;
}

bool save_phrases_json_file(const std::string &path, std::string *error)
{
    std::vector<Phrase> phrases;
    if (!load_phrases_json(path, &phrases, error)) {
        return false;
    }
    if (!write_phrases_file(phrases, error)) {
        return false;
    }
    return reconcile(error);
}

bool import_phrases_text_file(const std::string &path,
                              std::string *result_json, std::string *error)
{
    std::string text;
    if (!read_file(path, &text)) {
        if (error != nullptr) {
            *error = "无法读取短语文件：" + path;
        }
        return false;
    }
    if (text.size() > 4 * 1024 * 1024) {
        if (error != nullptr) {
            *error = "短语文件过大（最多 4 MB）";
        }
        return false;
    }
    if (text.size() >= 3 &&
        static_cast<unsigned char>(text[0]) == 0xEF &&
        static_cast<unsigned char>(text[1]) == 0xBB &&
        static_cast<unsigned char>(text[2]) == 0xBF) {
        text.erase(0, 3);
    }
    if (!g_utf8_validate(text.data(), static_cast<gssize>(text.size()), nullptr)) {
        if (error != nullptr) {
            *error = "短语文件不是有效的 UTF-8 文本";
        }
        return false;
    }

    std::vector<Phrase> incoming;
    int line_no = 0;
    for (const auto &raw : split_lines(text)) {
        ++line_no;
        const std::string trimmed = trim_copy(raw);
        if (trimmed.empty() || trimmed[0] == '#') {
            continue;
        }
        const std::size_t tab = raw.find('\t');
        if (tab == std::string::npos) {
            if (error != nullptr) {
                *error = "第 " + std::to_string(line_no) +
                         " 行格式有误：每行应为「编码<Tab>短语」";
            }
            return false;
        }
        std::string code = trim_copy(raw.substr(0, tab));
        std::string word = trim_copy(raw.substr(tab + 1));
        bool valid_code = !code.empty() && code.size() <= 32;
        for (unsigned char c : code) {
            if (c < 'a' || c > 'z') {
                valid_code = false;
                break;
            }
        }
        if (!valid_code) {
            if (error != nullptr) {
                *error = "第 " + std::to_string(line_no) +
                         " 行编码无效：需为 1–32 个小写字母";
            }
            return false;
        }
        if (word.empty()) {
            if (error != nullptr) {
                *error = "第 " + std::to_string(line_no) + " 行短语为空";
            }
            return false;
        }
        if (word.find('\t') != std::string::npos ||
            word.find_first_of("\r\n") != std::string::npos) {
            if (error != nullptr) {
                *error = "第 " + std::to_string(line_no) +
                         " 行短语里不能有 Tab 或换行";
            }
            return false;
        }
        Phrase phrase;
        phrase.word = word;
        phrase.code = code;
        incoming.push_back(std::move(phrase));
    }
    if (incoming.empty()) {
        if (error != nullptr) {
            *error = "文件里没有可导入的短语";
        }
        return false;
    }

    std::vector<Phrase> existing = load_phrases();
    std::set<std::pair<std::string, std::string>> keys;
    for (const auto &phrase : existing) {
        keys.insert({phrase.word, phrase.code});
    }
    int added = 0;
    for (const auto &phrase : incoming) {
        if (keys.insert({phrase.word, phrase.code}).second) {
            existing.push_back(phrase);
            ++added;
        }
    }
    if (existing.size() > 1000) {
        if (error != nullptr) {
            *error = "导入后将超过 1,000 条短语（现有 " +
                     std::to_string(existing.size() - added) + " 条，新增 " +
                     std::to_string(added) + " 条）";
        }
        return false;
    }
    if (added > 0) {
        if (!write_phrases_file(existing, error)) {
            return false;
        }
        if (!reconcile(error)) {
            return false;
        }
    }
    if (result_json != nullptr) {
        nlohmann::json result;
        result["added"] = added;
        result["total"] = existing.size();
        *result_json = result.dump();
    }
    return true;
}

bool export_phrases_text_file(const std::string &path,
                              std::string *result_json, std::string *error)
{
    const std::vector<Phrase> phrases = load_phrases();
    std::string text;
    for (const auto &phrase : phrases) {
        text += phrase.code;
        text += '\t';
        text += phrase.word;
        text += '\n';
    }
    if (!write_file(path, text)) {
        if (error != nullptr) {
            *error = "无法写入导出文件：" + path;
        }
        return false;
    }
    if (result_json != nullptr) {
        nlohmann::json result;
        result["count"] = phrases.size();
        result["path"] = path;
        *result_json = result.dump();
    }
    return true;
}

std::vector<BuiltinDictionary> builtins()
{
    const std::vector<std::string> enabled = enabled_builtins();
    std::vector<BuiltinDictionary> list;
    for (const auto &entry : kBuiltinCatalog) {
        BuiltinDictionary info;
        info.id = entry.id;
        info.name = entry.name;
        info.category = entry.category;
        info.words = count_dict_words(builtin_asset_dir() + "/cell_" + info.id +
                                      ".dict.yaml");
        info.enabled = std::find(enabled.begin(), enabled.end(), info.id) !=
                       enabled.end();
        list.push_back(std::move(info));
    }
    return list;
}

std::vector<std::string> enabled_builtins()
{
    bool state_ok = false;
    const std::vector<std::string> state_ids =
        parse_enabled_state(builtin_state_path(), &state_ok);
    if (state_ok) {
        return state_ids;
    }
    return detect_enabled_from_main_dict();
}

bool save_builtins_json_file(const std::string &path, std::string *error)
{
    std::vector<std::string> ids;
    if (!load_builtins_json(path, &ids, error)) {
        return false;
    }
    nlohmann::json root;
    root["enabled"] = ids;
    if (!write_file(builtin_state_path(), root.dump(2) + "\n")) {
        if (error != nullptr) {
            *error = "无法写入 " + builtin_state_path();
        }
        return false;
    }
    return reconcile(error);
}

bool apply_imports(std::string *error)
{
    // 应用导入词库时要生成包含词库的 pack，因此内置词库也得进入受管状态
    // （第一次通常会带上当前已内置的明日方舟），之后两者由同一个 pack 控制。
    bool state_ok = false;
    (void)parse_enabled_state(builtin_state_path(), &state_ok);
    if (!state_ok) {
        const std::vector<std::string> enabled = detect_enabled_from_main_dict();
        nlohmann::json root;
        root["enabled"] = enabled;
        if (!write_file(builtin_state_path(), root.dump(2) + "\n")) {
            if (error != nullptr) {
                *error = "无法写入 " + builtin_state_path();
            }
            return false;
        }
    }
    if (!mark_imports_applied(error)) {
        return false;
    }
    return reconcile(error);
}

std::string status_json()
{
    nlohmann::json root;

    nlohmann::json phrase_array = nlohmann::json::array();
    for (const auto &phrase : load_phrases()) {
        nlohmann::json item;
        item["word"] = phrase.word;
        item["code"] = phrase.code;
        item["weight"] = phrase.has_weight ? nlohmann::json(phrase.weight)
                                           : nlohmann::json(nullptr);
        phrase_array.push_back(std::move(item));
    }
    root["phrases"] = std::move(phrase_array);

    nlohmann::json builtin_array = nlohmann::json::array();
    for (const auto &info : builtins()) {
        nlohmann::json item;
        item["id"] = info.id;
        item["name"] = info.name;
        item["category"] = info.category;
        item["words"] = info.words;
        item["enabled"] = info.enabled;
        builtin_array.push_back(std::move(item));
    }
    root["builtins"] = std::move(builtin_array);

    nlohmann::json import_array = nlohmann::json::array();
    bool imports_pending = false;
    for (const auto &info : imports()) {
        nlohmann::json item;
        item["id"] = info.id;
        item["name"] = info.name;
        item["category"] = info.category;
        item["count"] = info.count;
        item["skipped"] = info.skipped;
        item["selected"] = info.selected;
        item["applied"] = info.applied;
        imports_pending = imports_pending || (info.selected != info.applied);
        import_array.push_back(std::move(item));
    }
    root["imports"] = std::move(import_array);
    root["imports_pending"] = imports_pending;
    return root.dump();
}

bool write_reload_marker()
{
    const std::string dir =
        std::string(g_get_user_cache_dir()) + "/cyime-linux";
    g_mkdir_with_parents(dir.c_str(), 0700);
    return write_file(dir + "/rime-reload",
                      std::to_string(g_get_real_time()));
}

}  // namespace wordbook
