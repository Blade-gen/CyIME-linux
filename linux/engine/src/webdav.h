// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <exception>
#include <map>
#include <string>
#include <vector>

// A WebDAV endpoint plus the account that owns it. The remote layout mirrors the
// Android client (see app/src/main/java/com/kingzcheung/xime/webdav/WebDav.kt):
// {url}/{folder}/clipboard/current.json, so the two ends share one account.
struct DavConfig {
    std::string url;
    std::string user;
    std::string password;
    std::string folder = "CyIME";

    bool configured() const;
    // {url}/{folder}/{relative}; `relative` ending in '/' (or empty) marks a
    // directory. Each segment is encoded on its own so Chinese folder names and
    // spaces work.
    std::string resolve(const std::string &relative) const;
};

struct DavResponse {
    int status = 0;
    std::string body;
    std::string etag;

    bool ok() const { return status >= 200 && status <= 299; }
};

// One PROPFIND entry. `href` is the absolute path on the server, already decoded.
struct DavEntry {
    std::string href;
    std::string name;
    long long size = -1;
    long long modified = 0;
    bool directory = false;
};

// The server refused the request or could not be reached. Carries the HTTP
// status so callers can pick a human-readable message.
class DavException : public std::exception {
public:
    explicit DavException(std::string message, int status = 0)
        : message_(std::move(message)), status_(status)
    {
    }

    const char *what() const noexcept override { return message_.c_str(); }
    int status() const { return status_; }

private:
    std::string message_;
    int status_ = 0;
};

// What the user should be told about a failed request; the wording matches the
// Android client so both ends report the same cause.
std::string dav_status_message(int status);

// Minimal WebDAV client: MKCOL/PROPFIND/PUT/GET over HTTP/1.1 on a GIO socket,
// with TLS supplied by glib-networking. No libsoup or curl dependency.
class WebDavClient {
public:
    explicit WebDavClient(DavConfig config);

    DavResponse request(const std::string &method, const std::string &url,
                        const std::string &body = std::string(),
                        const std::string &content_type = "application/octet-stream",
                        const std::map<std::string, std::string> &headers = {});

    // Create every missing level of `relative_dir`. Jianguoyun answers 409 for a
    // PUT whose parent is missing, some servers answer 404.
    bool ensure_folder(const std::string &relative_dir, std::string *error);

    DavResponse put(const std::string &relative, const std::string &body,
                    const std::string &content_type, bool create_only = false);

    // Conditional GET: an empty `etag` means "no If-None-Match", so the server
    // sends the file (304 means nothing changed).
    DavResponse get(const std::string &relative, const std::string &etag);

    std::vector<DavEntry> list(const std::string &relative_dir);

    // Connection test: null when the account works, otherwise a message.
    std::string test();

    // Java's URLEncoder keeps [A-Za-z0-9._*-], encodes a space as '+', and the
    // Android client then rewrites '+' to %20. Matching it byte for byte keeps
    // both ends pointing at the same remote path.
    static std::string encode_segment(const std::string &segment);
    static std::string join(const std::string &base, const std::string &folder,
                            const std::string &relative);

private:
    DavConfig config_;
};

// Parse a PROPFIND 207 multistatus reply. Namespace prefixes differ between
// servers (d:, D:, none), so only local names are matched.
std::vector<DavEntry> parse_propfind(const std::string &xml);
