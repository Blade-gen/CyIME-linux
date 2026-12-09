// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cstdint>
#include <deque>
#include <mutex>
#include <string>
#include <vector>

// Local clipboard history: the entries this machine copied, kept on disk so they
// survive a restart. Only plain text is stored; entries are de-duplicated by
// content and capped by both a count and an age.
struct ClipboardEntry {
    std::string text;
    std::string hash;   // sha256 of text, the identity used for de-duplication
    std::string source; // "local" or the peer device name
    std::int64_t stamp = 0;   // milliseconds since the epoch
    bool pinned = false;      // pinned entries never expire and never evict

    std::int64_t bytes() const { return static_cast<std::int64_t>(text.size()); }

    // Came from another device, so it counts against the remote budget.
    bool remote() const { return !source.empty() && source != "local"; }
};

// Settings the panel edits. Kept separate from the WebDAV account so history can
// be on while sync is off (and the other way round).
struct ClipboardHistorySettings {
    bool enabled = false;
    int limit = 300;        // entries; pinned ones count toward it but never drop
    int keep_days = 30;     // 0 means "keep forever"
    // Entries that came from another device get their own budget so a busy phone
    // cannot push this machine's own copies out of the history.
    int remote_limit = 100;

    bool valid() const
    {
        return limit > 0 && limit <= 5000 && keep_days >= 0 && remote_limit >= 0 &&
               remote_limit <= 5000;
    }
};

// JSON file at ~/.local/share/cyime-linux/clipboard-history.json (0600: clipboard
// text is sensitive). All methods are thread safe: the sync worker records
// entries while the settings panel reads them.
class ClipboardHistory {
public:
    ClipboardHistory();

    ClipboardHistorySettings settings();
    void set_settings(const ClipboardHistorySettings &settings);

    // Records a new entry unless it duplicates the newest one. Returns false when
    // history is off or the entry was dropped as a duplicate.
    bool record(const std::string &text, const std::string &source,
                std::int64_t stamp);

    // Newest first. `query` filters on a case-insensitive substring; an empty
    // query returns everything.
    std::vector<ClipboardEntry> entries(const std::string &query, bool pinned_only);

    bool set_pinned(const std::string &hash, bool pinned);
    bool remove(const std::string &hash);
    // Bulk delete for the row checkboxes; returns how many were removed. Pinned
    // entries are removed too: the user picked them explicitly.
    int remove_many(const std::vector<std::string> &hashes);
    // Drops every unpinned entry; pinned ones stay.
    int clear_unpinned();

    // Path of the backing file, for messages.
    static std::string path();

private:
    void load_locked();
    void save_locked();
    void prune_locked();

    std::mutex mutex_;
    std::deque<ClipboardEntry> entries_;
    ClipboardHistorySettings settings_;
    bool loaded_ = false;
};
