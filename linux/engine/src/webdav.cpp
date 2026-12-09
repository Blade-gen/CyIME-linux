// SPDX-License-Identifier: GPL-3.0-only

#include "webdav.h"

#include "logging.h"

#include <gio/gio.h>

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstring>

namespace {

// Enough for a clipboard entry plus the small PROPFIND replies we parse.
constexpr gsize kMaxResponseBytes = 4 * 1024 * 1024;
constexpr int kTimeoutSeconds = 30;

// A URL split into the pieces an HTTP/1.1 request line and Host header need.
struct UrlParts {
    bool tls = false;
    std::string host;
    std::string port;
    std::string path;  // includes the query string, always starts with '/'
};

bool parse_url(const std::string &url, UrlParts *out, std::string *error)
{
    const std::size_t scheme_end = url.find("://");
    if (scheme_end == std::string::npos) {
        *error = "服务器地址要以 http:// 或 https:// 开头";
        return false;
    }
    const std::string scheme = url.substr(0, scheme_end);
    if (scheme == "https") {
        out->tls = true;
    } else if (scheme == "http") {
        out->tls = false;
    } else {
        *error = "不支持的协议：" + scheme;
        return false;
    }

    const std::size_t authority_start = scheme_end + 3;
    const std::size_t path_start = url.find('/', authority_start);
    std::string authority = url.substr(authority_start, path_start == std::string::npos
                                                            ? std::string::npos
                                                            : path_start - authority_start);
    out->path = path_start == std::string::npos ? "/" : url.substr(path_start);

    // Strip any user:password@ prefix; credentials go in the Authorization header.
    const std::size_t at = authority.rfind('@');
    if (at != std::string::npos) {
        authority = authority.substr(at + 1);
    }

    if (!authority.empty() && authority.front() == '[') {
        // IPv6 literal: [::1]:8080
        const std::size_t close = authority.find(']');
        if (close == std::string::npos) {
            *error = "服务器地址里的 IPv6 括号不完整";
            return false;
        }
        out->host = authority.substr(1, close - 1);
        if (close + 1 < authority.size() && authority[close + 1] == ':') {
            out->port = authority.substr(close + 2);
        }
    } else {
        const std::size_t colon = authority.rfind(':');
        if (colon != std::string::npos) {
            out->host = authority.substr(0, colon);
            out->port = authority.substr(colon + 1);
        } else {
            out->host = authority;
        }
    }

    if (out->host.empty()) {
        *error = "服务器地址里没有主机名";
        return false;
    }
    if (out->port.empty()) {
        out->port = out->tls ? "443" : "80";
    }
    return true;
}

std::string base64(const std::string &input)
{
    static const char *kTable =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    out.reserve((input.size() + 2) / 3 * 4);
    std::size_t i = 0;
    while (i + 2 < input.size()) {
        const unsigned int value = (static_cast<unsigned char>(input[i]) << 16) |
                                   (static_cast<unsigned char>(input[i + 1]) << 8) |
                                   static_cast<unsigned char>(input[i + 2]);
        out += kTable[(value >> 18) & 0x3F];
        out += kTable[(value >> 12) & 0x3F];
        out += kTable[(value >> 6) & 0x3F];
        out += kTable[value & 0x3F];
        i += 3;
    }
    if (i + 1 == input.size()) {
        const unsigned int value = static_cast<unsigned char>(input[i]) << 16;
        out += kTable[(value >> 18) & 0x3F];
        out += kTable[(value >> 12) & 0x3F];
        out += "==";
    } else if (i + 2 == input.size()) {
        const unsigned int value = (static_cast<unsigned char>(input[i]) << 16) |
                                   (static_cast<unsigned char>(input[i + 1]) << 8);
        out += kTable[(value >> 18) & 0x3F];
        out += kTable[(value >> 12) & 0x3F];
        out += kTable[(value >> 6) & 0x3F];
        out += '=';
    }
    return out;
}

std::string lower(std::string value)
{
    std::transform(value.begin(), value.end(), value.begin(),
                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return value;
}

// Write every byte or fail; g_output_stream_write may accept less than asked.
bool write_all(GOutputStream *stream, const std::string &data, std::string *error)
{
    gsize offset = 0;
    while (offset < data.size()) {
        gsize written = 0;
        GError *gerror = nullptr;
        if (!g_output_stream_write_all(stream, data.data() + offset,
                                       data.size() - offset, &written, nullptr,
                                       &gerror)) {
            *error = gerror != nullptr ? gerror->message : "写入失败";
            if (gerror != nullptr) {
                g_error_free(gerror);
            }
            return false;
        }
        if (written == 0) {
            *error = "连接被对端关闭";
            return false;
        }
        offset += written;
    }
    return true;
}

struct HttpResponse {
    int status = 0;
    std::string headers;
    std::string body;
};

// Read until the peer closes or we have the whole body per Content-Length or
// chunked encoding. WebDAV replies are small, so a simple accumulate-then-parse
// loop is enough.
bool read_response(GInputStream *stream, HttpResponse *out, std::string *error)
{
    std::string raw;
    char buffer[8192];
    bool headers_done = false;
    std::size_t header_end = 0;

    while (true) {
        GError *gerror = nullptr;
        const gssize read = g_input_stream_read(stream, buffer, sizeof(buffer),
                                                nullptr, &gerror);
        if (read < 0) {
            *error = gerror != nullptr ? gerror->message : "读取失败";
            if (gerror != nullptr) {
                g_error_free(gerror);
            }
            return false;
        }
        if (read == 0) {
            break;  // peer closed
        }
        raw.append(buffer, static_cast<std::size_t>(read));
        if (raw.size() > kMaxResponseBytes) {
            *error = "服务器回复过大";
            return false;
        }

        if (!headers_done) {
            const std::size_t end = raw.find("\r\n\r\n");
            if (end != std::string::npos) {
                headers_done = true;
                header_end = end + 4;
            }
        }
        if (headers_done) {
            const std::string headers = raw.substr(0, header_end);
            const std::string body = raw.substr(header_end);
            const std::string lowered = lower(headers);

            if (lowered.find("transfer-encoding: chunked") != std::string::npos) {
                // A chunked body ends with the zero-length chunk; keep reading
                // until it shows up.
                if (body.find("\r\n0\r\n") != std::string::npos ||
                    body.compare(0, 5, "0\r\n\r\n") == 0) {
                    break;
                }
            } else {
                const std::size_t length_at = lowered.find("content-length:");
                if (length_at != std::string::npos) {
                    const std::size_t value_at = length_at + 15;
                    const std::size_t line_end = lowered.find("\r\n", value_at);
                    const std::string value =
                        lowered.substr(value_at, line_end == std::string::npos
                                                     ? std::string::npos
                                                     : line_end - value_at);
                    const long long expected = std::atoll(value.c_str());
                    if (expected >= 0 &&
                        body.size() >= static_cast<std::size_t>(expected)) {
                        break;
                    }
                } else if (out->status == 204 || out->status == 304) {
                    break;  // no body by definition
                }
            }
        }
    }

    const std::size_t line_end = raw.find("\r\n");
    if (line_end == std::string::npos) {
        *error = "服务器回复格式不对";
        return false;
    }
    // "HTTP/1.1 200 OK"
    const std::string status_line = raw.substr(0, line_end);
    const std::size_t first_space = status_line.find(' ');
    if (first_space == std::string::npos) {
        *error = "服务器回复里没有状态码";
        return false;
    }
    out->status = std::atoi(status_line.c_str() + first_space + 1);

    if (!headers_done) {
        out->headers = raw;
        out->body.clear();
        return true;
    }

    out->headers = raw.substr(0, header_end);
    std::string body = raw.substr(header_end);

    // Decode chunked transfer encoding if present.
    const std::string lowered_headers = lower(out->headers);
    if (lowered_headers.find("transfer-encoding: chunked") != std::string::npos) {
        std::string decoded;
        std::size_t at = 0;
        while (at < body.size()) {
            const std::size_t line = body.find("\r\n", at);
            if (line == std::string::npos) {
                break;
            }
            const std::string size_text = body.substr(at, line - at);
            const long long size = std::strtoll(size_text.c_str(), nullptr, 16);
            if (size <= 0) {
                break;
            }
            const std::size_t data_at = line + 2;
            if (data_at + static_cast<std::size_t>(size) > body.size()) {
                decoded += body.substr(data_at);
                break;
            }
            decoded += body.substr(data_at, static_cast<std::size_t>(size));
            at = data_at + static_cast<std::size_t>(size) + 2;
        }
        body = std::move(decoded);
    }

    out->body = std::move(body);
    return true;
}

// Pull one header value out of the raw header block (case-insensitive name).
std::string header_value(const std::string &headers, const std::string &name)
{
    const std::string lowered = lower(headers);
    const std::string needle = lower(name) + ":";
    std::size_t at = lowered.find("\r\n" + needle);
    std::size_t value_at = 0;
    if (at == std::string::npos) {
        if (lowered.compare(0, needle.size(), needle) != 0) {
            return std::string();
        }
        value_at = needle.size();
    } else {
        value_at = at + 2 + needle.size();
    }
    const std::size_t line_end = headers.find("\r\n", value_at);
    std::string value = headers.substr(value_at, line_end == std::string::npos
                                                    ? std::string::npos
                                                    : line_end - value_at);
    // trim
    const std::size_t first = value.find_first_not_of(" \t");
    const std::size_t last = value.find_last_not_of(" \t");
    if (first == std::string::npos) {
        return std::string();
    }
    return value.substr(first, last - first + 1);
}

const char *kPropfindBody =
    "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
    "<d:propfind xmlns:d=\"DAV:\"><d:prop>"
    "<d:getcontentlength/><d:getlastmodified/><d:resourcetype/>"
    "</d:prop></d:propfind>";

}  // namespace

bool DavConfig::configured() const
{
    return url.rfind("http://", 0) == 0 || url.rfind("https://", 0) == 0;
}

std::string DavConfig::resolve(const std::string &relative) const
{
    return WebDavClient::join(url, folder, relative);
}

std::string dav_status_message(int status)
{
    switch (status) {
    case 401:
        return "账号或密码不对（坚果云要用「第三方应用管理」里生成的应用密码，不是登录密码）";
    case 403:
        return "无权访问此文件夹（HTTP 403）";
    case 404:
        return "找不到指定地址，请检查服务器地址（HTTP 404）";
    case 405:
        return "服务器不支持此操作，请确认所填地址为 WebDAV 地址（HTTP 405）";
    case 409:
        return "服务器上的文件夹建不了（HTTP 409）";
    case 412:
        return "网盘已有同名备份，请稍后重试";
    case 413:
        return "文件太大，服务器不收（HTTP 413）";
    case 503:
        return "服务器限流：请求太频繁，坚果云免费版每 30 分钟限 600 次，等几分钟再试（HTTP 503）";
    case 507:
        return "网盘空间满了（HTTP 507）";
    default:
        return "服务器返回 HTTP " + std::to_string(status);
    }
}

std::string WebDavClient::encode_segment(const std::string &segment)
{
    std::string out;
    out.reserve(segment.size());
    for (const unsigned char c : segment) {
        const bool unreserved = std::isalnum(c) != 0 || c == '-' || c == '_' ||
                                c == '.' || c == '*' || c == '~';
        if (unreserved) {
            out += static_cast<char>(c);
        } else if (c == ' ') {
            out += "%20";  // Java's URLEncoder emits '+'; the client rewrites it
        } else {
            char encoded[4];
            std::snprintf(encoded, sizeof(encoded), "%%%02X", c);
            out += encoded;
        }
    }
    return out;
}

std::string WebDavClient::join(const std::string &base, const std::string &folder,
                               const std::string &relative)
{
    std::string root = base;
    while (!root.empty() && root.back() == '/') {
        root.pop_back();
    }

    std::vector<std::string> segments;
    auto split = [&segments](const std::string &text) {
        std::size_t at = 0;
        while (at <= text.size()) {
            const std::size_t next = text.find('/', at);
            const std::string piece =
                text.substr(at, next == std::string::npos ? std::string::npos
                                                          : next - at);
            if (!piece.empty()) {
                segments.push_back(piece);
            }
            if (next == std::string::npos) {
                break;
            }
            at = next + 1;
        }
    };
    split(folder);
    split(relative);

    const bool directory = relative.empty() || relative.back() == '/';
    std::string out = root;
    for (const auto &segment : segments) {
        out += "/" + encode_segment(segment);
    }
    if (directory) {
        out += '/';
    }
    return out;
}

WebDavClient::WebDavClient(DavConfig config) : config_(std::move(config)) {}

DavResponse WebDavClient::request(const std::string &method, const std::string &url,
                                  const std::string &body,
                                  const std::string &content_type,
                                  const std::map<std::string, std::string> &headers)
{
    UrlParts parts;
    std::string error;
    if (!parse_url(url, &parts, &error)) {
        throw DavException(error);
    }

    GSocketClient *client = g_socket_client_new();
    g_socket_client_set_timeout(client, kTimeoutSeconds);
    if (parts.tls) {
        // glib-networking supplies the TLS backend and verifies the certificate
        // against the system CA store, so https works without libsoup.
        g_socket_client_set_tls(client, TRUE);
    }
    GError *gerror = nullptr;
    GSocketConnection *connection = g_socket_client_connect_to_host(
        client, parts.host.c_str(),
        static_cast<guint16>(std::atoi(parts.port.c_str())), nullptr, &gerror);
    g_object_unref(client);
    if (connection == nullptr) {
        const std::string message =
            gerror != nullptr ? gerror->message : "连接失败";
        if (gerror != nullptr) {
            g_error_free(gerror);
        }
        throw DavException("连不上服务器：" + message);
    }

    GOutputStream *ostream = g_io_stream_get_output_stream(G_IO_STREAM(connection));
    GInputStream *istream = g_io_stream_get_input_stream(G_IO_STREAM(connection));

    std::string request;
    request += method + " " + parts.path + " HTTP/1.1\r\n";
    request += "Host: " + parts.host;
    const bool default_port = (parts.tls && parts.port == "443") ||
                              (!parts.tls && parts.port == "80");
    if (!default_port) {
        request += ":" + parts.port;
    }
    request += "\r\n";
    request += "User-Agent: cyime-linux/0.1\r\n";
    request += "Connection: close\r\n";
    if (!config_.user.empty() || !config_.password.empty()) {
        request += "Authorization: Basic " +
                   base64(config_.user + ":" + config_.password) + "\r\n";
    }
    for (const auto &entry : headers) {
        request += entry.first + ": " + entry.second + "\r\n";
    }
    if (method == "PUT" || method == "PROPFIND") {
        request += "Content-Type: " + content_type + "\r\n";
        request += "Content-Length: " + std::to_string(body.size()) + "\r\n";
    }
    request += "\r\n";
    request += body;

    bool ok = write_all(ostream, request, &error);
    HttpResponse response;
    if (ok) {
        ok = read_response(istream, &response, &error);
    }

    g_io_stream_close(G_IO_STREAM(connection), nullptr, nullptr);
    g_object_unref(connection);

    if (!ok) {
        throw DavException("连不上服务器：" + error);
    }

    DavResponse out;
    out.status = response.status;
    out.body = std::move(response.body);
    out.etag = header_value(response.headers, "ETag");
    return out;
}

bool WebDavClient::ensure_folder(const std::string &relative_dir, std::string *error)
{
    std::vector<std::string> segments;
    auto split = [&segments](const std::string &text) {
        std::size_t at = 0;
        while (at <= text.size()) {
            const std::size_t next = text.find('/', at);
            const std::string piece =
                text.substr(at, next == std::string::npos ? std::string::npos
                                                          : next - at);
            if (!piece.empty()) {
                segments.push_back(piece);
            }
            if (next == std::string::npos) {
                break;
            }
            at = next + 1;
        }
    };
    split(config_.folder);
    split(relative_dir);

    std::string current = config_.url;
    while (!current.empty() && current.back() == '/') {
        current.pop_back();
    }
    for (const auto &segment : segments) {
        current += "/" + encode_segment(segment);
        DavResponse response;
        try {
            response = request("MKCOL", current + "/");
        } catch (const DavException &failure) {
            *error = failure.what();
            return false;
        }
        // 201 created, 405 already there, redirects mean "exists".
        if (!response.ok() && response.status != 405 &&
            !(response.status >= 301 && response.status <= 308)) {
            *error = dav_status_message(response.status);
            return false;
        }
    }
    return true;
}

DavResponse WebDavClient::put(const std::string &relative, const std::string &body,
                              const std::string &content_type, bool create_only)
{
    const std::string url = config_.resolve(relative);
    std::map<std::string, std::string> headers;
    if (create_only) {
        headers["If-None-Match"] = "*";
    }
    DavResponse first = request("PUT", url, body, content_type, headers);
    if (first.ok() || (first.status != 409 && first.status != 404)) {
        return first;
    }
    std::string error;
    if (!ensure_folder(relative.substr(0, relative.rfind('/') == std::string::npos
                                             ? 0
                                             : relative.rfind('/')),
                       &error)) {
        throw DavException(error);
    }
    return request("PUT", url, body, content_type, headers);
}

DavResponse WebDavClient::get(const std::string &relative, const std::string &etag)
{
    std::map<std::string, std::string> headers;
    if (!etag.empty()) {
        headers["If-None-Match"] = etag;
    }
    return request("GET", config_.resolve(relative), std::string(),
                   "application/octet-stream", headers);
}

std::vector<DavEntry> WebDavClient::list(const std::string &relative_dir)
{
    const std::string dir = relative_dir.empty() || relative_dir.back() == '/'
                                ? relative_dir
                                : relative_dir + "/";
    DavResponse response =
        request("PROPFIND", config_.resolve(dir), kPropfindBody,
                "application/xml; charset=utf-8", {{"Depth", "1"}});
    if (response.status == 404) {
        return {};
    }
    if (!response.ok()) {
        throw DavException(dav_status_message(response.status), response.status);
    }
    std::vector<DavEntry> entries = parse_propfind(response.body);
    entries.erase(std::remove_if(entries.begin(), entries.end(),
                                 [](const DavEntry &entry) {
                                     return entry.directory;
                                 }),
                  entries.end());
    return entries;
}

std::string WebDavClient::test()
{
    if (!config_.configured()) {
        return "先填服务器地址（以 https:// 开头）";
    }
    try {
        DavResponse response = request("PROPFIND", config_.resolve(""),
                                       kPropfindBody,
                                       "application/xml; charset=utf-8",
                                       {{"Depth", "0"}});
        if (response.ok() || response.status == 404) {
            return std::string();
        }
        return dav_status_message(response.status);
    } catch (const DavException &failure) {
        return failure.what();
    }
}

std::vector<DavEntry> parse_propfind(const std::string &xml)
{
    // Only local names matter: servers use d:, D: or no prefix at all.
    auto tag_text = [](const std::string &block, const std::string &name) {
        const std::string open = "<";
        std::size_t at = 0;
        while (true) {
            at = block.find(open, at);
            if (at == std::string::npos) {
                return std::string();
            }
            const std::size_t name_start = at + 1;
            std::size_t name_end = name_start;
            while (name_end < block.size() &&
                   (std::isalnum(static_cast<unsigned char>(block[name_end])) != 0 ||
                    block[name_end] == ':' || block[name_end] == '_' ||
                    block[name_end] == '-')) {
                ++name_end;
            }
            const std::string qualified = block.substr(name_start, name_end - name_start);
            const std::string local = qualified.substr(
                qualified.find(':') == std::string::npos ? 0 : qualified.find(':') + 1);
            if (local != name) {
                at = name_start;
                continue;
            }
            const std::size_t gt = block.find('>', name_end);
            if (gt == std::string::npos) {
                return std::string();
            }
            if (gt > 0 && block[gt - 1] == '/') {
                return std::string();  // self-closing, no text
            }
            const std::size_t close = block.find("</", gt);
            if (close == std::string::npos) {
                return std::string();
            }
            std::string text = block.substr(gt + 1, close - gt - 1);
            const std::size_t first = text.find_first_not_of(" \t\r\n");
            const std::size_t last = text.find_last_not_of(" \t\r\n");
            if (first == std::string::npos) {
                return std::string();
            }
            return text.substr(first, last - first + 1);
        }
    };

    std::vector<DavEntry> entries;
    std::size_t at = 0;
    while (true) {
        at = xml.find("<", at);
        if (at == std::string::npos) {
            break;
        }
        std::size_t name_end = at + 1;
        while (name_end < xml.size() &&
               (std::isalnum(static_cast<unsigned char>(xml[name_end])) != 0 ||
                xml[name_end] == ':')) {
            ++name_end;
        }
        const std::string qualified = xml.substr(at + 1, name_end - at - 1);
        const std::string local = qualified.substr(
            qualified.find(':') == std::string::npos ? 0 : qualified.find(':') + 1);
        if (local != "response") {
            at = name_end;
            continue;
        }
        const std::size_t gt = xml.find('>', name_end);
        if (gt == std::string::npos) {
            break;
        }
        const std::size_t close = xml.find("</", gt);
        if (close == std::string::npos) {
            break;
        }
        const std::string block = xml.substr(gt + 1, close - gt - 1);
        at = close;

        const std::string raw_href = tag_text(block, "href");
        if (raw_href.empty()) {
            continue;
        }
        std::string href = raw_href;
        if (href.rfind("http://", 0) == 0 || href.rfind("https://", 0) == 0) {
            const std::size_t slash = href.find('/', href.find("://") + 3);
            href = slash == std::string::npos ? "/" : href.substr(slash);
        }

        DavEntry entry;
        entry.href = href;
        entry.directory = block.find("<collection") != std::string::npos ||
                          block.find(":collection") != std::string::npos ||
                          (!href.empty() && href.back() == '/');
        std::string trimmed = href;
        while (!trimmed.empty() && trimmed.back() == '/') {
            trimmed.pop_back();
        }
        entry.name = trimmed.substr(trimmed.rfind('/') == std::string::npos
                                        ? 0
                                        : trimmed.rfind('/') + 1);
        const std::string length = tag_text(block, "getcontentlength");
        entry.size = length.empty() ? -1 : std::atoll(length.c_str());
        entries.push_back(std::move(entry));
    }
    return entries;
}
