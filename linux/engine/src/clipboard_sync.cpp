// SPDX-License-Identifier: GPL-3.0-only

#include "clipboard_sync.h"

#include "logging.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <glibmm/main.h>
#include <nlohmann/json.hpp>

#include <chrono>
#include <cstdio>
#include <fstream>
#include <sstream>

namespace {

// Matches the Android client: entries larger than this stay on the local machine
// instead of going to the server.
constexpr long long kMaxTextBytes = 256 * 1024;
constexpr int kMinPullSeconds = 2;
constexpr int kMaxPullSeconds = 3600;
// How often the main loop looks at the X11 selection.
constexpr int kPollMs = 700;

const char *kClipboardFile = "clipboard/current.json";

std::string webdav_settings_path()
{
    return std::string(g_get_user_config_dir()) + "/cyime-linux/webdav.json";
}

}  // namespace

std::string ClipboardProfile::sha256_hex(const std::string &text)
{
    GChecksum *checksum = g_checksum_new(G_CHECKSUM_SHA256);
    if (checksum == nullptr) {
        return std::string();
    }
    g_checksum_update(checksum,
                      reinterpret_cast<const guchar *>(text.data()),
                      static_cast<gssize>(text.size()));
    std::string out = g_checksum_get_string(checksum);
    g_checksum_free(checksum);
    return out;
}

ClipboardProfile ClipboardProfile::from_text(const std::string &text,
                                             const std::string &source)
{
    ClipboardProfile profile;
    profile.type = "text";
    profile.text = text;
    profile.hash = sha256_hex(text);
    profile.has_data = false;
    profile.size = static_cast<long long>(text.size());
    profile.source = source;
    return profile;
}

std::string profile_to_json(const ClipboardProfile &profile)
{
    // Key order follows the Android client's JSONObject.put() sequence so a diff
    // of the two files stays readable; JSON itself does not care.
    nlohmann::json body;
    body["type"] = profile.type;
    body["hash"] = profile.hash;
    body["text"] = profile.text;
    body["has_data"] = profile.has_data;
    body["data_name"] = profile.data_name.empty() ? nlohmann::json(nullptr)
                                                  : nlohmann::json(profile.data_name);
    body["size"] = profile.size;
    body["source"] = profile.source.empty() ? nlohmann::json(nullptr)
                                            : nlohmann::json(profile.source);
    return body.dump();
}

bool profile_from_json(const std::string &body, ClipboardProfile *out)
{
    if (body.empty()) {
        return false;
    }

    nlohmann::json json;
    try {
        json = nlohmann::json::parse(body);
    } catch (const nlohmann::json::exception &) {
        // A legacy client wrote the bare text; treat the whole file as the entry.
        ClipboardProfile profile = ClipboardProfile::from_text(body, std::string());
        if (profile.text.empty()) {
            return false;
        }
        *out = std::move(profile);
        return true;
    }

    if (!json.is_object()) {
        return false;
    }
    if (json.contains("type") && json["type"].is_string() &&
        json["type"].get<std::string>() != "text") {
        return false;  // images/files are not synced in this version
    }
    if (!json.contains("text") || !json["text"].is_string()) {
        return false;
    }

    const std::string text = json["text"].get<std::string>();
    std::string source;
    if (json.contains("source") && json["source"].is_string()) {
        source = json["source"].get<std::string>();
    }

    // Recompute the hash from the text: the other end may have written a stale
    // or missing hash, and de-duplication keys off this value.
    *out = ClipboardProfile::from_text(text, source);
    return true;
}

bool WebDavSettings::configured() const
{
    return url.rfind("http://", 0) == 0 || url.rfind("https://", 0) == 0;
}

DavConfig WebDavSettings::dav() const
{
    DavConfig config;
    config.url = url;
    config.user = user;
    config.password = password;
    config.folder = folder.empty() ? "CyIME" : folder;
    return config;
}

WebDavSettings load_webdav_settings()
{
    WebDavSettings settings;
    const std::string path = webdav_settings_path();
    if (!g_file_test(path.c_str(), G_FILE_TEST_IS_REGULAR)) {
        return settings;
    }

    std::ifstream in(path);
    if (!in) {
        return settings;
    }
    nlohmann::json json;
    try {
        in >> json;
    } catch (const nlohmann::json::exception &) {
        return settings;
    }
    if (!json.is_object()) {
        return settings;
    }

    auto read_string = [&json](const char *key, std::string *target) {
        if (json.contains(key) && json[key].is_string()) {
            *target = json[key].get<std::string>();
        }
    };
    if (json.contains("enabled") && json["enabled"].is_boolean()) {
        settings.enabled = json["enabled"].get<bool>();
    }
    read_string("url", &settings.url);
    read_string("user", &settings.user);
    read_string("password", &settings.password);
    read_string("folder", &settings.folder);
    if (json.contains("pull_seconds") && json["pull_seconds"].is_number_integer()) {
        settings.pull_seconds = std::clamp(json["pull_seconds"].get<int>(),
                                           kMinPullSeconds, kMaxPullSeconds);
    }
    return settings;
}

bool save_webdav_settings(const WebDavSettings &settings, std::string *error)
{
    const std::string path = webdav_settings_path();
    const std::string dir = std::string(g_get_user_config_dir()) + "/cyime-linux";
    g_mkdir_with_parents(dir.c_str(), 0700);

    nlohmann::json json;
    json["enabled"] = settings.enabled;
    json["url"] = settings.url;
    json["user"] = settings.user;
    json["password"] = settings.password;
    json["folder"] = settings.folder;
    json["pull_seconds"] = settings.pull_seconds;

    const std::string temporary = path + ".tmp";
    {
        std::ofstream out(temporary, std::ios::trunc);
        if (!out) {
            if (error != nullptr) {
                *error = "无法写入 " + temporary;
            }
            return false;
        }
        out << json.dump(2) << '\n';
        out.close();
        if (!out) {
            g_unlink(temporary.c_str());
            if (error != nullptr) {
                *error = "写入 " + temporary + " 失败";
            }
            return false;
        }
    }
    // The account file holds a password: keep it private.
    g_chmod(temporary.c_str(), 0600);
    if (g_rename(temporary.c_str(), path.c_str()) != 0) {
        g_unlink(temporary.c_str());
        if (error != nullptr) {
            *error = "无法替换 " + path;
        }
        return false;
    }
    return true;
}

std::string ClipboardSync::device_name()
{
    const char *host = g_get_host_name();
    if (host != nullptr && *host != '\0') {
        return std::string("linux-") + host;
    }
    return "linux";
}

ClipboardSync::ClipboardSync() = default;

ClipboardSync::~ClipboardSync()
{
    stop();
}

void ClipboardSync::start()
{
    if (running_.exchange(true)) {
        return;
    }

    settings_ = load_webdav_settings();

    clipboard_ = Gtk::Clipboard::get(GDK_SELECTION_CLIPBOARD);
    // A pulled entry must not bounce straight back out as a fresh push.
    dispatcher_.connect([this] { on_dispatcher(); });

    if (!settings_.enabled || !settings_.configured()) {
        logging::info("clipboard sync is off");
        running_ = false;
        return;
    }

    timeout_ = Glib::signal_timeout().connect(
        [this]() { on_timeout(); return true; }, kPollMs);

    worker_ = std::thread([this] { run(); });
    logging::info("clipboard sync started (folder %s, every %ds)",
                  settings_.folder.c_str(), settings_.pull_seconds);
}

void ClipboardSync::reload()
{
    {
        std::lock_guard<std::mutex> lock(mutex_);
        settings_ = load_webdav_settings();
        // The account changed, so the cached ETag no longer describes the remote.
        remote_etag_.clear();
    }
    wake_.notify_all();
}

void ClipboardSync::stop()
{
    if (!running_.exchange(false)) {
        return;
    }
    timeout_.disconnect();
    wake_.notify_all();
    if (worker_.joinable()) {
        worker_.join();
    }
    logging::info("clipboard sync stopped");
}

std::string ClipboardSync::last_error()
{
    std::lock_guard<std::mutex> lock(mutex_);
    return last_error_;
}

void ClipboardSync::set_error(const std::string &message)
{
    std::lock_guard<std::mutex> lock(mutex_);
    last_error_ = message;
}

bool ClipboardSync::read_clipboard(std::string *text)
{
    if (!clipboard_) {
        return false;
    }
    // Only plain text is synced; wait_for_text returns null when the selection
    // holds an image or nothing at all.
    const Glib::ustring value = clipboard_->wait_for_text();
    if (value.empty()) {
        return false;
    }
    *text = value;
    return true;
}

void ClipboardSync::write_clipboard(const std::string &text)
{
    if (!clipboard_) {
        return;
    }
    clipboard_->set_text(text);
    clipboard_->store();
}

void ClipboardSync::on_timeout()
{
    if (!settings_.enabled || !settings_.configured()) {
        return;
    }

    std::string text;
    if (!read_clipboard(&text) || text.empty()) {
        return;
    }
    if (static_cast<long long>(text.size()) > kMaxTextBytes) {
        return;  // too large to sync, keep it local
    }

    const std::string hash = ClipboardProfile::sha256_hex(text);
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (hash == last_seen_hash_) {
            return;  // unchanged since the last poll
        }
        last_seen_hash_ = hash;
        // An entry we just pulled is already on the server.
        if (hash == applied_hash_) {
            return;
        }
        pending_ = ClipboardProfile::from_text(text, device_name());
    }
    wake_.notify_all();
}

void ClipboardSync::on_dispatcher()
{
    std::optional<ClipboardProfile> profile;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        profile = std::move(incoming_);
        incoming_.reset();
    }
    if (!profile) {
        return;
    }

    // Remember it so the next poll does not push it back.
    last_seen_hash_ = profile->hash;
    applied_hash_ = profile->hash;
    write_clipboard(profile->text);
    logging::info("clipboard received from %s",
                  profile->source.empty() ? "peer" : profile->source.c_str());
}

void ClipboardSync::push_locked(const ClipboardProfile &profile)
{
    if (!settings_.enabled || !settings_.configured()) {
        return;
    }
    try {
        WebDavClient client(settings_.dav());
        DavResponse response =
            client.put(kClipboardFile, profile_to_json(profile),
                       "application/json; charset=utf-8");
        if (!response.ok()) {
            const std::string message = dav_status_message(response.status);
            set_error(message);
            logging::warn("clipboard push failed: %s", message.c_str());
            return;
        }
        // Our own write must not be pulled back; remember the new ETag.
        if (!response.etag.empty()) {
            remote_etag_ = response.etag;
        }
        set_error(std::string());
        logging::info("clipboard pushed (%lld bytes)", profile.size);
    } catch (const DavException &failure) {
        set_error(failure.what());
        logging::warn("clipboard push failed: %s", failure.what());
    }
}

void ClipboardSync::pull_locked()
{
    if (!settings_.enabled || !settings_.configured()) {
        return;
    }
    try {
        WebDavClient client(settings_.dav());
        DavResponse response = client.get(kClipboardFile, remote_etag_);
        if (response.status == 304 || response.status == 404) {
            return;  // unchanged, or nothing there yet
        }
        if (!response.ok()) {
            const std::string message = dav_status_message(response.status);
            set_error(message);
            logging::warn("clipboard pull failed: %s", message.c_str());
            return;
        }
        if (!response.etag.empty()) {
            remote_etag_ = response.etag;
        }

        ClipboardProfile profile;
        if (!profile_from_json(response.body, &profile)) {
            return;
        }
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (profile.hash == last_seen_hash_ || profile.hash == applied_hash_) {
                return;  // already have it
            }
            incoming_ = std::move(profile);
        }
        set_error(std::string());
        // Hand it to the main loop; GTK is not thread safe.
        dispatcher_.emit();
    } catch (const DavException &failure) {
        set_error(failure.what());
        logging::warn("clipboard pull failed: %s", failure.what());
    }
}

void ClipboardSync::run()
{
    auto last_pull = std::chrono::steady_clock::now() -
                     std::chrono::hours(1);

    while (running_) {
        std::optional<ClipboardProfile> to_push;
        int pull_seconds = 5;
        bool enabled = false;
        {
            std::unique_lock<std::mutex> lock(mutex_);
            wake_.wait_for(lock, std::chrono::milliseconds(500), [this] {
                return !running_ || pending_.has_value();
            });
            if (!running_) {
                break;
            }
            if (pending_) {
                to_push = std::move(pending_);
                pending_.reset();
            }
            pull_seconds = std::clamp(settings_.pull_seconds, kMinPullSeconds,
                                      kMaxPullSeconds);
            enabled = settings_.enabled && settings_.configured();
        }

        if (to_push) {
            push_locked(*to_push);
        }
        if (!enabled) {
            continue;
        }

        const auto now = std::chrono::steady_clock::now();
        if (now - last_pull >= std::chrono::seconds(pull_seconds)) {
            last_pull = now;
            pull_locked();
        }
    }
}

std::string ClipboardSync::test_connection(const WebDavSettings &settings)
{
    if (!settings.configured()) {
        return "先填服务器地址（以 https:// 开头）";
    }
    WebDavClient client(settings.dav());
    return client.test();
}
