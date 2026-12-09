// SPDX-License-Identifier: GPL-3.0-only

#include "relay_store.h"

#include <algorithm>
#include <vector>

namespace {

constexpr const char *kRoot = "CyIME-Sync";
constexpr const char *kClip = "clip";

}  // namespace

RelayStore::RelayStore(DavConfig config, std::string group_id)
    : config_(std::move(config)), group_id_(std::move(group_id))
{
}

std::string RelayStore::folder_path() const
{
    return std::string(kRoot) + "/" + group_id_ + "/" + kClip + "/";
}

std::string RelayStore::file_path(const std::string &device_id) const
{
    return folder_path() + device_id + ".cyr";
}

// The relay lives at {url}/CyIME-Sync/... directly: the Android client builds it
// from the bare WebDAV base and never inserts the backup folder, so a URL that
// has "CyIME" configured for backups still shares the same relay location.
std::string RelayStore::resolve(const std::string &relative) const
{
    std::string root = config_.url;
    while (!root.empty() && root.back() == '/') {
        root.pop_back();
    }
    std::string out = root;
    std::size_t at = 0;
    while (at <= relative.size()) {
        const std::size_t next = relative.find('/', at);
        const std::string piece =
            relative.substr(at, next == std::string::npos ? std::string::npos : next - at);
        if (!piece.empty()) {
            out += "/" + WebDavClient::encode_segment(piece);
        }
        if (next == std::string::npos) {
            break;
        }
        at = next + 1;
    }
    if (relative.empty() || relative.back() == '/') {
        out += '/';
    }
    return out;
}

bool RelayStore::ensure_folder(std::string *error)
{
    // Walk CyIME-Sync, CyIME-Sync/<group>, CyIME-Sync/<group>/clip one level at a
    // time; an existing collection answers 405 and is fine.
    std::string current = config_.url;
    while (!current.empty() && current.back() == '/') {
        current.pop_back();
    }
    const std::string levels[3] = {std::string(kRoot), group_id_, std::string(kClip)};
    for (const auto &level : levels) {
        current += "/" + WebDavClient::encode_segment(level);
        DavResponse response;
        try {
            WebDavClient client(config_);
            response = client.request("MKCOL", current + "/");
        } catch (const DavException &failure) {
            *error = failure.what();
            return false;
        }
        if (!response.ok() && response.status != 405 &&
            !(response.status >= 301 && response.status <= 308)) {
            *error = dav_status_message(response.status);
            return false;
        }
    }
    return true;
}

bool RelayStore::put(const std::string &device_id, const std::string &file,
                     std::string *error)
{
    // Call request() with the absolute URL: WebDavClient::put() would run it
    // through config_.resolve() again and prepend the backup folder a second
    // time, which Jianguoyun answers with 400.
    WebDavClient client(config_);
    try {
        DavResponse response =
            client.request("PUT", resolve(file_path(device_id)), file,
                           "application/octet-stream");
        if (!response.ok()) {
            *error = dav_status_message(response.status);
            return false;
        }
        return true;
    } catch (const DavException &failure) {
        *error = failure.what();
        return false;
    }
}

std::vector<relay::RelayEntry> RelayStore::list(std::string *error)
{
    WebDavClient client(config_);
    try {
        DavResponse response =
            client.request("PROPFIND", resolve(folder_path()),
                           "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\">"
                           "<d:prop><d:getetag/><d:getlastmodified/>"
                           "<d:getcontentlength/></d:prop></d:propfind>",
                           "application/xml; charset=utf-8", {{"Depth", "1"}});
        if (response.status == 404) {
            return {};  // folder not created yet: no entries
        }
        if (!response.ok()) {
            *error = dav_status_message(response.status);
            return {};
        }
        return relay::parse_relay_list(response.body);
    } catch (const DavException &failure) {
        *error = failure.what();
        return {};
    }
}

bool RelayStore::get(const std::string &device_id, std::string *file,
                     std::string *error)
{
    WebDavClient client(config_);
    try {
        DavResponse response = client.request("GET", resolve(file_path(device_id)));
        if (response.status == 404) {
            return false;
        }
        if (!response.ok()) {
            *error = dav_status_message(response.status);
            return false;
        }
        // Anything larger cannot be a relay file; skip it instead of downloading
        // a huge object into memory.
        if (response.body.size() > relay::envelope::kMaxFileBytes) {
            return false;
        }
        *file = std::move(response.body);
        return true;
    } catch (const DavException &failure) {
        *error = failure.what();
        return false;
    }
}
