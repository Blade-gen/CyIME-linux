// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>
#include <vector>

// Input-scheme discovery and the generated user `default.yaml`.
//
// librime takes exactly one shared_data_dir, and resolves files from
// user_data_dir first. That means we can add schemes (rime-ice / 雾凇拼音 and
// friends) without touching /usr/share/rime-data: drop the scheme files into
// the user directory and control the visible list through a user-level
// `default.yaml` whose schema_list we own.
namespace schemes {

struct SchemeInfo {
    std::string id;      // schema_id (falls back to the file stem)
    std::string name;    // human readable `name:` from the schema file
    std::string source;  // "user" or "system"
    bool enabled = false;
};

// ~/.local/share/cyime-linux/rime
std::string user_dir();
// /usr/share/rime-data
std::string system_dir();
// <user_dir>/default.yaml — the file we generate
std::string user_default_yaml();

// True when the system baseline (default.yaml + at least one schema) is there.
// A clean machine without rime-data installed would otherwise start an engine
// that silently does nothing.
bool system_data_available();

// Every `*.schema.yaml` found in the user directory, then the system one.
// Later duplicates do not override earlier ones, so user files win.
std::vector<SchemeInfo> scan();

// Marks `enabled` according to what our generated default.yaml currently lists.
// Falls back to the system list when we have not written one.
std::vector<SchemeInfo> scan_with_enabled();

// Scheme ids currently visible to rime, in order.
std::vector<std::string> enabled_ids();

// Rewrites <user_dir>/default.yaml so schema_list contains exactly `ids`.
// The rest of the system default.yaml is copied verbatim, because a user-level
// default.yaml fully replaces the system one (menu, key bindings, switcher).
// Passing an empty list removes our file and returns to the system default.
bool write_enabled(const std::vector<std::string> &ids, std::string *error);

// JSON array of {id, name, source, enabled}; used by `--schemes`.
std::string to_json(const std::vector<SchemeInfo> &list);

}  // namespace schemes
