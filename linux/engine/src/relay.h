// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cstdint>
#include <map>
#include <string>
#include <vector>

// Cross-network clipboard relay, protocol v1, byte-compatible with the Android
// client (ClipboardRelay.kt) and the Windows port. Unlike the plain
// `clipboard/current.json` transport, every device writes only its own encrypted
// file:
//
//   {WebDAV 地址}/CyIME-Sync/<组 UUID>/clip/<设备 UUID>.cyr
//
// so the server never sees plaintext. The group id and the 32-byte key come from
// a `cyime://relay?...` code the user pastes (or scans) from another device.
namespace relay {

// One entry inside a .cyr file, after decryption.
struct RelayItem {
    // Milliseconds since the epoch; orders entries across devices. A received
    // entry keeps the sender's stamp.
    std::int64_t stamp = 0;
    std::string text;
    std::string hash;
    std::int64_t size = 0;
    std::string source;  // empty means JSON null
    int version = 1;
    std::string type = "text";

    static constexpr std::int64_t kMaxTextBytes = 64 * 1024;

    // Version 1, a text entry, and a size/hash that match the text exactly. The
    // Android client rejects anything else, so we must not upload it either.
    bool valid() const;

    static RelayItem from_text(const std::string &text, std::int64_t stamp,
                               const std::string &source);

    // Keys in the order the Android client writes them.
    std::string to_json() const;
    static bool from_json(const std::string &body, RelayItem *out);
};

// Lowercase hex SHA-256 of the UTF-8 bytes, matching ClipboardProfile.sha256Hex.
std::string sha256_hex(const std::string &text);

// `cyime://relay?v=1&g=<组>&k=<密钥 base64url>&u=<WebDAV 地址>`.
struct RelayCode {
    std::string group_id;  // canonical lowercase UUID
    std::vector<unsigned char> key;  // 32 bytes
    std::string url;

    RelayCode() = default;
    RelayCode(std::string group, std::vector<unsigned char> secret, std::string base)
        : group_id(std::move(group)), key(std::move(secret)), url(std::move(base))
    {
    }

    std::string to_uri() const;

    // Throws std::invalid_argument with a message the user can read.
    static RelayCode parse(const std::string &text);
};

// AES-256-GCM envelope: "CYR1" + 12-byte nonce + ciphertext + 16-byte tag, with
// the group and device ids as additional authenticated data. Renaming the file or
// moving it to another group makes it undecryptable.
namespace envelope {

constexpr std::size_t kKeySize = 32;
constexpr std::size_t kNonceSize = 12;
constexpr std::size_t kTagSize = 16;
constexpr std::size_t kMaxFileBytes = 512 * 1024;

// Throws std::runtime_error when the entry cannot be sealed (too large, or the
// crypto library fails).
std::string seal(const std::vector<unsigned char> &key,
                 const std::string &group_id, const std::string &device_id,
                 const RelayItem &item);

// False when the file is not a relay file, was tampered with, belongs to another
// group/device, or does not hold a valid item.
bool open(const std::vector<unsigned char> &key, const std::string &group_id,
          const std::string &device_id, const std::string &file,
          RelayItem *out);

}  // namespace envelope

// One file listed by PROPFIND. `version` is the ETag, or last-modified/length
// when the server sends no ETag.
struct RelayEntry {
    std::string device_id;
    std::string version;
    long long length = 0;
};

// PROPFIND reply -> the .cyr files whose names are device UUIDs. Entries whose
// name is not a UUID are ignored, exactly like the Android parser.
std::vector<RelayEntry> parse_relay_list(const std::string &xml);

// A random UUID (version 4) in canonical lowercase form. Used for the local
// device id, which has to look like the phone's.
std::string random_uuid();

// Canonical form of a UUID string, or an empty string when it is not one.
std::string canonical_uuid(const std::string &text);

// base64url without padding, and the inverse. Exposed so the settings file can
// store just the key part of a sync code.
std::string base64url_encode(const std::vector<unsigned char> &data);
bool base64url_decode(const std::string &text, std::vector<unsigned char> *out);

}  // namespace relay
