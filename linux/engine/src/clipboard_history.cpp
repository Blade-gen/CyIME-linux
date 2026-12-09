// SPDX-License-Identifier: GPL-3.0-only

#include "clipboard_history.h"

#include "clipboard_sync.h"
#include "logging.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <nlohmann/json.hpp>

#include <algorithm>
#include <cctype>
#include <fstream>

namespace {

constexpr int kDefaultLimit = 300;
constexpr int kDefaultKeepDays = 30;
constexpr std::size_t kMaxEntries = 5000;
// One entry cannot exceed the sync cap; anything larger never reaches history.
constexpr std::size_t kMaxTextBytes = 64 * 1024;

std::string lower(std::string value)
{
    std::transform(value.begin(), value.end(), value.begin(),
                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return value;
}

std::int64_t now_ms()
{
    return static_cast<std::int64_t>(g_get_real_time() / 1000);
}

}  // namespace

std::string ClipboardHistory::path()
{
    return std::string(g_get_user_data_dir()) +
           "/cyime-linux/clipboard-history.json";
}

ClipboardHistory::ClipboardHistory() = default;

void ClipboardHistory::load_locked()
{
    if (loaded_) {
        return;
    }
    loaded_ = true;

    const std::string file = path();
    if (!g_file_test(file.c_str(), G_FILE_TEST_IS_REGULAR)) {
        return;
    }
    std::ifstream in(file);
    if (!in) {
        return;
    }
    nlohmann::json root;
    try {
        in >> root;
    } catch (const nlohmann::json::exception &) {
        return;  // corrupt file: start empty rather than lose the app
    }
    if (!root.is_object()) {
        return;
    }

    if (root.contains("settings") && root["settings"].is_object()) {
        const auto &s = root["settings"];
        if (s.contains("enabled") && s["enabled"].is_boolean()) {
            settings_.enabled = s["enabled"].get<bool>();
        }
        if (s.contains("limit") && s["limit"].is_number_integer()) {
            settings_.limit = std::clamp(s["limit"].get<int>(), 1,
                                         static_cast<int>(kMaxEntries));
        }
        if (s.contains("keep_days") && s["keep_days"].is_number_integer()) {
            settings_.keep_days = std::max(0, s["keep_days"].get<int>());
        }
        if (s.contains("remote_limit") && s["remote_limit"].is_number_integer()) {
            settings_.remote_limit = std::clamp(s["remote_limit"].get<int>(), 0,
                                                static_cast<int>(kMaxEntries));
        }
    }

    if (root.contains("entries") && root["entries"].is_array()) {
        for (const auto &item : root["entries"]) {
            if (!item.is_object() || !item.contains("text") ||
                !item["text"].is_string()) {
                continue;
            }
            ClipboardEntry entry;
            entry.text = item["text"].get<std::string>();
            entry.hash = item.value("hash", ClipboardProfile::sha256_hex(entry.text));
            entry.source = item.value("source", std::string("local"));
            entry.stamp = item.value("stamp", now_ms());
            entry.pinned = item.value("pinned", false);
            if (entry.text.empty() || entry.text.size() > kMaxTextBytes) {
                continue;
            }
            entries_.push_back(std::move(entry));
            if (entries_.size() >= kMaxEntries) {
                break;
            }
        }
    }
    prune_locked();
}

void ClipboardHistory::save_locked()
{
    const std::string file = path();
    const std::string dir = std::string(g_get_user_data_dir()) + "/cyime-linux";
    g_mkdir_with_parents(dir.c_str(), 0700);

    nlohmann::json root;
    root["settings"] = {{"enabled", settings_.enabled},
                        {"limit", settings_.limit},
                        {"keep_days", settings_.keep_days},
                        {"remote_limit", settings_.remote_limit}};
    nlohmann::json list = nlohmann::json::array();
    for (const auto &entry : entries_) {
        list.push_back({{"text", entry.text},
                        {"hash", entry.hash},
                        {"source", entry.source},
                        {"stamp", entry.stamp},
                        {"pinned", entry.pinned}});
    }
    root["entries"] = std::move(list);

    const std::string temporary = file + ".tmp";
    {
        std::ofstream out(temporary, std::ios::trunc);
        if (!out) {
            logging::warn("cannot write %s", temporary.c_str());
            return;
        }
        out << root.dump() << '\n';
        out.close();
        if (!out) {
            g_unlink(temporary.c_str());
            logging::warn("cannot write %s", temporary.c_str());
            return;
        }
    }
    // Clipboard text is sensitive: keep the file private.
    g_chmod(temporary.c_str(), 0600);
    g_rename(temporary.c_str(), file.c_str());
}

void ClipboardHistory::prune_locked()
{
    if (settings_.keep_days > 0) {
        const std::int64_t cutoff =
            now_ms() - static_cast<std::int64_t>(settings_.keep_days) * 86400000LL;
        entries_.erase(
            std::remove_if(entries_.begin(), entries_.end(),
                           [cutoff](const ClipboardEntry &entry) {
                               // Pinned entries never expire.
                               return !entry.pinned && entry.stamp < cutoff;
                           }),
            entries_.end());
    }

    // Remote entries have their own budget: a busy phone must not push this
    // machine's own copies out. Drop the oldest unpinned remote entries first.
    if (settings_.remote_limit >= 0) {
        const std::size_t remote_cap =
            static_cast<std::size_t>(std::min(settings_.remote_limit,
                                              static_cast<int>(kMaxEntries)));
        std::size_t remote_count = 0;
        for (const auto &entry : entries_) {
            if (entry.remote()) {
                ++remote_count;
            }
        }
        while (remote_count > remote_cap) {
            auto victim = std::find_if(entries_.rbegin(), entries_.rend(),
                                       [](const ClipboardEntry &entry) {
                                           return entry.remote() && !entry.pinned;
                                       });
            if (victim == entries_.rend()) {
                break;  // the rest are pinned or local
            }
            entries_.erase(std::next(victim).base());
            --remote_count;
        }
    }

    // Count limit: drop the oldest unpinned entries, never a pinned one.
    const std::size_t limit =
        static_cast<std::size_t>(std::max(1, std::min(settings_.limit,
                                                      static_cast<int>(kMaxEntries))));
    while (entries_.size() > limit) {
        auto victim = std::find_if(entries_.rbegin(), entries_.rend(),
                                   [](const ClipboardEntry &entry) {
                                       return !entry.pinned;
                                   });
        if (victim == entries_.rend()) {
            break;  // everything left is pinned
        }
        entries_.erase(std::next(victim).base());
    }
}

ClipboardHistorySettings ClipboardHistory::settings()
{
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    return settings_;
}

void ClipboardHistory::set_settings(const ClipboardHistorySettings &settings)
{
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    settings_.enabled = settings.enabled;
    settings_.limit = std::clamp(settings.limit, 1, static_cast<int>(kMaxEntries));
    settings_.keep_days = std::max(0, settings.keep_days);
    settings_.remote_limit = std::clamp(settings.remote_limit, 0,
                                        static_cast<int>(kMaxEntries));
    prune_locked();
    save_locked();
}

bool ClipboardHistory::record(const std::string &text, const std::string &source,
                              std::int64_t stamp)
{
    if (text.empty() || text.size() > kMaxTextBytes) {
        return false;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    if (!settings_.enabled) {
        return false;
    }

    const std::string hash = ClipboardProfile::sha256_hex(text);
    // Re-copying the newest entry only refreshes it instead of adding a row.
    if (!entries_.empty() && entries_.front().hash == hash) {
        entries_.front().stamp = stamp > 0 ? stamp : now_ms();
        entries_.front().source = source;
        save_locked();
        return false;
    }
    // An older copy of the same text moves back to the front, keeping its pin.
    const bool was_pinned = [&]() {
        const auto found = std::find_if(entries_.begin(), entries_.end(),
                                        [&hash](const ClipboardEntry &entry) {
                                            return entry.hash == hash;
                                        });
        if (found == entries_.end()) {
            return false;
        }
        const bool pinned = found->pinned;
        entries_.erase(found);
        return pinned;
    }();

    ClipboardEntry entry;
    entry.text = text;
    entry.hash = hash;
    entry.source = source;
    entry.stamp = stamp > 0 ? stamp : now_ms();
    entry.pinned = was_pinned;
    entries_.push_front(std::move(entry));

    prune_locked();
    save_locked();
    return true;
}

std::vector<ClipboardEntry> ClipboardHistory::entries(const std::string &query,
                                                     bool pinned_only)
{
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    const std::string needle = lower(query);

    std::vector<ClipboardEntry> out;
    out.reserve(entries_.size());
    for (const auto &entry : entries_) {
        if (pinned_only && !entry.pinned) {
            continue;
        }
        if (!needle.empty() && lower(entry.text).find(needle) == std::string::npos) {
            continue;
        }
        out.push_back(entry);
    }
    return out;
}

bool ClipboardHistory::set_pinned(const std::string &hash, bool pinned)
{
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    const auto found = std::find_if(entries_.begin(), entries_.end(),
                                    [&hash](const ClipboardEntry &entry) {
                                        return entry.hash == hash;
                                    });
    if (found == entries_.end()) {
        return false;
    }
    found->pinned = pinned;
    save_locked();
    return true;
}

bool ClipboardHistory::remove(const std::string &hash)
{
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    const auto found = std::find_if(entries_.begin(), entries_.end(),
                                    [&hash](const ClipboardEntry &entry) {
                                        return entry.hash == hash;
                                    });
    if (found == entries_.end()) {
        return false;
    }
    entries_.erase(found);
    save_locked();
    return true;
}

int ClipboardHistory::remove_many(const std::vector<std::string> &hashes)
{
    if (hashes.empty()) {
        return 0;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    const std::size_t before = entries_.size();
    entries_.erase(
        std::remove_if(entries_.begin(), entries_.end(),
                       [&hashes](const ClipboardEntry &entry) {
                           return std::find(hashes.begin(), hashes.end(),
                                            entry.hash) != hashes.end();
                       }),
        entries_.end());
    const int removed = static_cast<int>(before - entries_.size());
    if (removed > 0) {
        save_locked();
    }
    return removed;
}

int ClipboardHistory::clear_unpinned()
{
    std::lock_guard<std::mutex> lock(mutex_);
    load_locked();
    const std::size_t before = entries_.size();
    entries_.erase(std::remove_if(entries_.begin(), entries_.end(),
                                  [](const ClipboardEntry &entry) {
                                      return !entry.pinned;
                                  }),
                   entries_.end());
    const int removed = static_cast<int>(before - entries_.size());
    if (removed > 0) {
        save_locked();
    }
    return removed;
}
