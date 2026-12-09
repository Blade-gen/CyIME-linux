// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <vector>

#include <glibmm/dispatcher.h>
#include <glibmm/refptr.h>
#include <gtkmm/clipboard.h>

#include "relay.h"
#include "relay_store.h"
#include "webdav.h"

// One clipboard entry, byte-compatible with the Android client's Profile JSON
// (snake_case). The remote file is `clipboard/current.json` under the configured
// folder, shared with the phone, so the field names and hash rule must not drift.
struct ClipboardProfile {
    std::string type = "text";
    std::string hash;
    std::string text;
    bool has_data = false;
    std::string data_name;  // empty serialises as null
    long long size = 0;
    std::string source;  // empty serialises as null

    // Lowercase hex SHA-256 of the UTF-8 bytes, the same digest the Android
    // client computes for `hash`.
    static std::string sha256_hex(const std::string &text);

    // Builds a text profile, filling hash and size.
    static ClipboardProfile from_text(const std::string &text,
                                      const std::string &source);
};

// Serialise exactly like the Android client: keys in the same order, absent
// optional fields as JSON null.
std::string profile_to_json(const ClipboardProfile &profile);

// Parse the remote file. Returns false when there is nothing usable: an empty
// body, a non-text profile, or a plain-text legacy file with no text.
bool profile_from_json(const std::string &body, ClipboardProfile *out);

// Where the WebDAV account lives. Credentials never go into config.json: they
// sit in their own 0600 file, and the password is never logged.
struct WebDavSettings {
    // "relay" is the encrypted per-device protocol the phone and Windows clients
    // use (CyIME-Sync/<group>/clip/<device>.cyr); "plain" is the older single
    // clipboard/current.json file.
    std::string mode = "relay";
    bool enabled = false;
    std::string url;
    std::string user;
    std::string password;
    std::string folder = "CyIME";
    // relay only: from the cyime://relay code.
    std::string group_id;
    std::string relay_key;  // base64url, 32 bytes decoded
    // Stable id for this machine's .cyr file. Generated once and reused.
    std::string device_id;
    // How often to look for a remote change, in seconds.
    int pull_seconds = 5;

    bool configured() const;
    bool is_relay() const { return mode == "relay"; }

    DavConfig dav() const;

    // Decoded relay key; empty when it is missing or malformed.
    std::vector<unsigned char> relay_key_bytes() const;
};

// Load/save the WebDAV account. The file is created 0600; saving keeps the
// existing password when the new one is empty so the panel can round-trip
// without knowing the secret.
WebDavSettings load_webdav_settings();
bool save_webdav_settings(const WebDavSettings &settings, std::string *error);

// Path of the account file, for messages.
std::string webdav_settings_path();

// Parse a cyime://relay code and fill the account from it. Throws
// std::invalid_argument with a user-readable message.
WebDavSettings apply_relay_code(const std::string &code, WebDavSettings settings);

// Clipboard sync engine.
//
// Threading contract: GTK is not thread safe, so every clipboard read and write
// happens on the main loop, while all network I/O runs on a worker thread. The
// main loop polls the selection on a Glib timeout and hands a changed profile to
// the worker through `pending_`; the worker reports a pulled profile back through
// `dispatcher_`, whose handler runs on the main loop and writes the selection.
class ClipboardSync {
public:
    ClipboardSync();
    ~ClipboardSync();

    ClipboardSync(const ClipboardSync &) = delete;
    ClipboardSync &operator=(const ClipboardSync &) = delete;

    // Start the loop with the account currently on disk. Called once at startup.
    void start();

    // Re-read the account file; the worker picks up the new settings on its next
    // iteration. Called when the settings panel writes a new account.
    void reload();

    // Stop the worker and the timeout. Safe to call more than once.
    void stop();

    // Connection test for the settings panel. Blocking, so call it off the main
    // loop.
    static std::string test_connection(const WebDavSettings &settings);

    // Last error reported by the worker; empty when the last sync succeeded.
    std::string last_error();

    // This machine's name, written into `source` so the peer can tell entries
    // apart.
    static std::string device_name();

private:
    void on_timeout();      // main loop: read the selection, queue a push
    void on_dispatcher();   // main loop: apply a pulled profile
    void run();             // worker: push queued entries, pull remote changes
    void push_locked(const ClipboardProfile &profile);
    void pull_locked();
    void push_relay_locked(const ClipboardProfile &profile);
    void pull_relay_locked();
    void set_error(const std::string &message);

    // Main loop only: the X11 selection is read and written here, never on the
    // worker thread.
    bool read_clipboard(std::string *text);
    void write_clipboard(const std::string &text);

    std::thread worker_;
    std::atomic<bool> running_{false};
    mutable std::mutex mutex_;
    std::condition_variable wake_;
    std::optional<ClipboardProfile> pending_;
    std::optional<ClipboardProfile> incoming_;
    WebDavSettings settings_;
    std::string last_error_;
    std::string last_seen_hash_;  // selection text we already handled
    std::string remote_etag_;
    std::string applied_hash_;  // remote entry already written to the selection
    // relay protocol state
    std::int64_t relay_seen_ = 0;      // highest stamp this machine has seen
    std::int64_t relay_uploaded_ = 0;  // stamp of our own last upload
    std::map<std::string, std::string> relay_versions_;  // device -> ETag
    Glib::Dispatcher dispatcher_;
    Glib::RefPtr<Gtk::Clipboard> clipboard_;
    sigc::connection timeout_;
};
