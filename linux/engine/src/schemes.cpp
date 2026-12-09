// SPDX-License-Identifier: GPL-3.0-only

#include "schemes.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <nlohmann/json.hpp>

#include <algorithm>
#include <fstream>
#include <set>
#include <sstream>

namespace {

constexpr const char *kSystemDataDir = "/usr/share/rime-data";
constexpr const char *kSchemaSuffix = ".schema.yaml";
constexpr const char *kListKey = "schema_list:";

std::string trim(const std::string &value)
{
    const auto begin = value.find_first_not_of(" \t\r\n");
    if (begin == std::string::npos) {
        return {};
    }
    const auto end = value.find_last_not_of(" \t\r\n");
    return value.substr(begin, end - begin + 1);
}

// Drops a trailing `# comment` that is not inside quotes. rime-ice annotates
// every schema_list entry, so `- schema: rime_ice   # 雾凇拼音` must still
// yield the bare id.
std::string strip_comment(const std::string &value)
{
    bool in_single = false;
    bool in_double = false;
    for (std::size_t i = 0; i < value.size(); ++i) {
        const char c = value[i];
        if (c == '\'' && !in_double) {
            in_single = !in_single;
        } else if (c == '"' && !in_single) {
            in_double = !in_double;
        } else if (c == '#' && !in_single && !in_double) {
            return value.substr(0, i);
        }
    }
    return value;
}

std::string unquote(const std::string &value)
{
    if (value.size() >= 2) {
        const char first = value.front();
        const char last = value.back();
        if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
            return value.substr(1, value.size() - 2);
        }
    }
    return value;
}

// Rime schemas keep their identity inside a `schema:` block:
//
//   schema:
//     schema_id: luna_pinyin
//     name: 朙月拼音
//
// So we enter that block and only look at its indented children. `name:` also
// appears elsewhere (translators, punctuators), hence scoping to the block.
struct SchemaMeta {
    std::string id;
    std::string name;
};

SchemaMeta read_schema_meta(const std::string &path)
{
    SchemaMeta meta;
    std::ifstream in(path);
    if (!in) {
        return meta;
    }

    bool in_schema_block = false;
    std::string line;
    while (std::getline(in, line)) {
        if (line.empty() || line.front() == '#') {
            continue;
        }
        const bool top_level = line.front() != ' ' && line.front() != '\t';
        if (top_level) {
            in_schema_block = (line.rfind("schema:", 0) == 0);
            continue;
        }
        if (!in_schema_block) {
            continue;
        }
        const std::string body = trim(line);
        if (meta.id.empty() && body.rfind("schema_id:", 0) == 0) {
            meta.id = unquote(trim(body.substr(10)));
        } else if (meta.name.empty() && body.rfind("name:", 0) == 0) {
            meta.name = unquote(trim(body.substr(5)));
        }
    }
    return meta;
}

// Schemes that only exist so another schema can look things up (dictionaries,
// shape-code tables, indexes). Upstream keeps the same list in
// CyimeInputDefaults.dependencies and hides them from the scheme picker, so we
// mirror it here: they still ship, they are just not user-selectable.
bool is_dependency_schema(const std::string &id)
{
    static const std::set<std::string> kDependencies = {
        "cyime_t9_english", "cyime_k14_english", "cyime_cn_en", "cyime_omission",
        "cyime_letter_swap", "cyime_digit_edit", "cyime_digit_tap", "melt_eng",
        "radical_pinyin", "numbers", "handwriting", "stroke_phrase",
        "cyime_aux_zrm", "cyime_aux_flypy", "flypydz", "flypyok",
    };
    return kDependencies.count(id) != 0;
}

bool has_suffix(const std::string &value, const std::string &suffix)
{
    return value.size() >= suffix.size() &&
           value.compare(value.size() - suffix.size(), suffix.size(), suffix) == 0;
}

std::string stem_of(const std::string &filename)
{
    return filename.substr(0, filename.size() - std::string(kSchemaSuffix).size());
}

std::vector<std::string> read_file_lines(const std::string &path)
{
    std::vector<std::string> lines;
    std::ifstream in(path);
    if (!in) {
        return lines;
    }
    std::string line;
    while (std::getline(in, line)) {
        lines.push_back(line);
    }
    return lines;
}

// Extracts the values under `schema_list:` (`- schema: xxx` entries).
std::vector<std::string> parse_schema_list(const std::vector<std::string> &lines)
{
    std::vector<std::string> ids;
    bool in_list = false;
    for (const auto &raw : lines) {
        const std::string line = raw;
        if (line.rfind(kListKey, 0) == 0) {
            in_list = true;
            continue;
        }
        if (!in_list) {
            continue;
        }
        // The list ends at the next column-0 key or a document separator.
        if (!line.empty() && line.front() != ' ' && line.front() != '\t') {
            break;
        }
        const auto pos = line.find("- schema:");
        if (pos == std::string::npos) {
            continue;
        }
        const std::string id = unquote(trim(strip_comment(line.substr(pos + 9))));
        if (!id.empty()) {
            ids.push_back(id);
        }
    }
    return ids;
}

bool write_file_atomic(const std::string &path, const std::string &content,
                       std::string *error)
{
    const std::string temporary = path + ".tmp";
    {
        std::ofstream out(temporary, std::ios::trunc);
        if (!out) {
            if (error != nullptr) {
                *error = "cannot write " + temporary;
            }
            return false;
        }
        out << content;
        out.close();
        if (!out) {
            g_unlink(temporary.c_str());
            if (error != nullptr) {
                *error = "cannot write " + temporary;
            }
            return false;
        }
    }
    g_chmod(temporary.c_str(), 0600);
    if (g_rename(temporary.c_str(), path.c_str()) != 0) {
        g_unlink(temporary.c_str());
        if (error != nullptr) {
            *error = "cannot replace " + path;
        }
        return false;
    }
    return true;
}

}  // namespace

namespace schemes {

std::string user_dir()
{
    return std::string(g_get_user_data_dir()) + "/cyime-linux/rime";
}

std::string system_dir()
{
    return kSystemDataDir;
}

std::string user_default_yaml()
{
    return user_dir() + "/default.yaml";
}

static bool any_schema_in(const std::string &dir)
{
    GDir *handle = g_dir_open(dir.c_str(), 0, nullptr);
    if (handle == nullptr) {
        return false;
    }
    bool found = false;
    const gchar *name = nullptr;
    while ((name = g_dir_read_name(handle)) != nullptr) {
        if (has_suffix(name, kSchemaSuffix)) {
            found = true;
            break;
        }
    }
    g_dir_close(handle);
    return found;
}

bool system_data_available()
{
    // default.yaml alone is not enough: it lists schemas that must exist too.
    // Both missing means the engine would start with zero schemes and accept
    // keystrokes that go nowhere.
    return g_file_test((system_dir() + "/default.yaml").c_str(),
                       G_FILE_TEST_IS_REGULAR) &&
           any_schema_in(system_dir());
}

std::vector<SchemeInfo> scan()
{
    std::vector<SchemeInfo> result;
    std::set<std::string> seen;

    for (const auto &dir : {user_dir(), system_dir()}) {
        GDir *handle = g_dir_open(dir.c_str(), 0, nullptr);
        if (handle == nullptr) {
            continue;
        }
        const gchar *name = nullptr;
        while ((name = g_dir_read_name(handle)) != nullptr) {
            const std::string filename = name;
            if (!has_suffix(filename, kSchemaSuffix)) {
                continue;
            }
            const std::string id_from_file = stem_of(filename);
            const std::string path = dir + "/" + filename;

            const SchemaMeta meta = read_schema_meta(path);
            const std::string id = meta.id.empty() ? id_from_file : meta.id;
            if (!seen.insert(id).second) {
                continue;  // the user directory already provided this one
            }
            if (is_dependency_schema(id)) {
                continue;  // helper schema, not an input method
            }

            SchemeInfo info;
            info.id = id;
            info.name = meta.name.empty() ? id : meta.name;
            info.source = (dir == user_dir()) ? "user" : "system";
            result.push_back(std::move(info));
        }
        g_dir_close(handle);
    }

    std::sort(result.begin(), result.end(),
              [](const SchemeInfo &a, const SchemeInfo &b) {
                  return a.name < b.name;
              });
    return result;
}

std::vector<std::string> enabled_ids()
{
    const std::string ours = user_default_yaml();
    if (g_file_test(ours.c_str(), G_FILE_TEST_IS_REGULAR)) {
        const auto ids = parse_schema_list(read_file_lines(ours));
        if (!ids.empty()) {
            return ids;
        }
    }
    return parse_schema_list(read_file_lines(system_dir() + "/default.yaml"));
}

std::vector<SchemeInfo> scan_with_enabled()
{
    auto list = scan();
    const auto active = enabled_ids();
    const std::set<std::string> active_set(active.begin(), active.end());
    for (auto &item : list) {
        item.enabled = active_set.count(item.id) != 0;
    }
    return list;
}

bool write_enabled(const std::vector<std::string> &ids, std::string *error)
{
    const std::string target = user_default_yaml();

    if (ids.empty()) {
        // Back to the distro default.
        g_unlink(target.c_str());
        return true;
    }

    // Rewrite the file that is already in effect. A scheme package such as
    // rime-ice ships its own default.yaml with menu/key-binding tweaks; basing
    // our edit on the system file would silently throw those away.
    std::string base_path = target;
    auto lines = read_file_lines(base_path);
    if (lines.empty()) {
        base_path = system_dir() + "/default.yaml";
        lines = read_file_lines(base_path);
    }
    if (lines.empty()) {
        if (error != nullptr) {
            *error = "cannot read " + base_path;
        }
        return false;
    }

    // Replace the whole schema_list block, keeping every other key untouched.
    std::vector<std::string> out;
    std::size_t index = 0;
    bool replaced = false;
    while (index < lines.size()) {
        if (lines[index].rfind(kListKey, 0) == 0) {
            out.push_back(kListKey);
            for (const auto &id : ids) {
                out.push_back("  - schema: " + id);
            }
            replaced = true;
            ++index;
            while (index < lines.size()) {
                const std::string &line = lines[index];
                if (!line.empty() && line.front() != ' ' && line.front() != '\t') {
                    break;
                }
                ++index;
            }
            continue;
        }
        out.push_back(lines[index]);
        ++index;
    }

    if (!replaced) {
        out.push_back(kListKey);
        for (const auto &id : ids) {
            out.push_back("  - schema: " + id);
        }
    }

    std::ostringstream buffer;
    for (const auto &line : out) {
        buffer << line << '\n';
    }

    if (g_mkdir_with_parents(user_dir().c_str(), 0700) != 0) {
        if (error != nullptr) {
            *error = "cannot create " + user_dir();
        }
        return false;
    }
    return write_file_atomic(target, buffer.str(), error);
}

std::string to_json(const std::vector<SchemeInfo> &list)
{
    nlohmann::json array = nlohmann::json::array();
    for (const auto &item : list) {
        array.push_back({{"id", item.id},
                         {"name", item.name},
                         {"source", item.source},
                         {"enabled", item.enabled}});
    }
    return array.dump();
}

}  // namespace schemes
