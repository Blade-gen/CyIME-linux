// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>
#include <vector>

#include "relay.h"
#include "webdav.h"

// Storage for one relay group on a WebDAV server:
// {url}/CyIME-Sync/<group>/clip/<device>.cyr
//
// This is the encrypted protocol the Android and Windows clients use, not the
// plain `clipboard/current.json` one. Both live in this engine; the settings file
// picks which one runs.
class RelayStore {
public:
    RelayStore(DavConfig config, std::string group_id);

    // Creates CyIME-Sync/, CyIME-Sync/<group>/ and .../clip/ one level at a
    // time; an existing collection answers 405 and is not an error.
    bool ensure_folder(std::string *error);

    bool put(const std::string &device_id, const std::string &file, std::string *error);

    // Empty when the folder does not exist yet.
    std::vector<relay::RelayEntry> list(std::string *error);

    // False when the file is missing or too large to be a relay file.
    bool get(const std::string &device_id, std::string *file, std::string *error);

    const std::string &group_id() const { return group_id_; }

private:
    std::string folder_path() const;  // relative: CyIME-Sync/<group>/clip/
    std::string file_path(const std::string &device_id) const;
    // Absolute URL for a relay-relative path. The relay hangs off the WebDAV base
    // directly, without the backup folder, matching the Android client.
    std::string resolve(const std::string &relative) const;

    DavConfig config_;
    std::string group_id_;
};
