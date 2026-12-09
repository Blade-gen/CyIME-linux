// SPDX-License-Identifier: GPL-3.0-only

#include "relay.h"

#include "logging.h"

#include <openssl/evp.h>
#include <openssl/rand.h>

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <map>
#include <stdexcept>

namespace relay {

namespace {

constexpr char kMagic[4] = {'C', 'Y', 'R', '1'};

std::string lower(std::string value)
{
    std::transform(value.begin(), value.end(), value.begin(),
                   [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
    return value;
}

// RFC 3986 unreserved set: letters, digits, and - . _ ~ . Everything else is
// %XX, a space included (the Android client writes %20, never '+').
std::string escape(const std::string &text)
{
    std::string out;
    out.reserve(text.size());
    for (const unsigned char c : text) {
        const bool unreserved = std::isalnum(c) != 0 || c == '-' || c == '.' ||
                                c == '_' || c == '~';
        if (unreserved) {
            out += static_cast<char>(c);
        } else {
            char buffer[4];
            std::snprintf(buffer, sizeof(buffer), "%%%02X", c);
            out += buffer;
        }
    }
    return out;
}

// Percent-decoding that also tolerates a raw byte stream, like the Android
// unescape() which falls back to the literal character on a malformed escape.
std::string unescape(const std::string &text)
{
    std::string out;
    out.reserve(text.size());
    std::size_t i = 0;
    while (i < text.size()) {
        if (text[i] == '%' && i + 2 < text.size()) {
            const std::string hex = text.substr(i + 1, 2);
            char *end = nullptr;
            const long value = std::strtol(hex.c_str(), &end, 16);
            if (end != nullptr && *end == '\0' && value >= 0 && value <= 255) {
                out += static_cast<char>(value);
                i += 3;
                continue;
            }
        }
        out += text[i];
        ++i;
    }
    return out;
}

const char *kBase64UrlAlphabet =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

// "CYR1\n<group>\n<device>" — the GCM additional authenticated data.
std::string associated_data(const std::string &group_id, const std::string &device_id)
{
    return std::string(kMagic, sizeof(kMagic)) + "\n" + group_id + "\n" + device_id;
}

}  // namespace

std::string base64url_encode(const std::vector<unsigned char> &data)
{
    std::string out;
    out.reserve((data.size() + 2) / 3 * 4);
    std::size_t i = 0;
    while (i + 2 < data.size()) {
        const unsigned int value = (data[i] << 16) | (data[i + 1] << 8) | data[i + 2];
        out += kBase64UrlAlphabet[(value >> 18) & 0x3F];
        out += kBase64UrlAlphabet[(value >> 12) & 0x3F];
        out += kBase64UrlAlphabet[(value >> 6) & 0x3F];
        out += kBase64UrlAlphabet[value & 0x3F];
        i += 3;
    }
    if (i + 1 == data.size()) {
        const unsigned int value = data[i] << 16;
        out += kBase64UrlAlphabet[(value >> 18) & 0x3F];
        out += kBase64UrlAlphabet[(value >> 12) & 0x3F];
    } else if (i + 2 == data.size()) {
        const unsigned int value = (data[i] << 16) | (data[i + 1] << 8);
        out += kBase64UrlAlphabet[(value >> 18) & 0x3F];
        out += kBase64UrlAlphabet[(value >> 12) & 0x3F];
        out += kBase64UrlAlphabet[(value >> 6) & 0x3F];
    }
    return out;  // no padding, like Base64.getUrlEncoder().withoutPadding()
}

// Accepts the URL-safe alphabet, tolerates missing padding, and also maps '+'/'/'
// so a code that went through a standard-base64 encoder still parses.
bool base64url_decode(const std::string &text, std::vector<unsigned char> *out)
{
    std::vector<int> values;
    values.reserve(text.size());
    for (const unsigned char c : text) {
        if (c == '=') {
            continue;
        }
        const char *found = std::strchr(kBase64UrlAlphabet, c);
        if (found != nullptr) {
            values.push_back(static_cast<int>(found - kBase64UrlAlphabet));
        } else if (c == '+') {
            values.push_back(62);
        } else if (c == '/') {
            values.push_back(63);
        } else if (std::isspace(c) != 0) {
            continue;
        } else {
            return false;
        }
    }
    if (values.size() % 4 == 1) {
        return false;
    }

    out->clear();
    out->reserve(values.size() * 3 / 4);
    std::size_t i = 0;
    while (i + 3 < values.size()) {
        const unsigned int value = (static_cast<unsigned int>(values[i]) << 18) |
                                   (static_cast<unsigned int>(values[i + 1]) << 12) |
                                   (static_cast<unsigned int>(values[i + 2]) << 6) |
                                   static_cast<unsigned int>(values[i + 3]);
        out->push_back(static_cast<unsigned char>((value >> 16) & 0xFF));
        out->push_back(static_cast<unsigned char>((value >> 8) & 0xFF));
        out->push_back(static_cast<unsigned char>(value & 0xFF));
        i += 4;
    }
    const std::size_t remaining = values.size() - i;
    if (remaining == 2) {
        const unsigned int value = (static_cast<unsigned int>(values[i]) << 18) |
                                   (static_cast<unsigned int>(values[i + 1]) << 12);
        out->push_back(static_cast<unsigned char>((value >> 16) & 0xFF));
    } else if (remaining == 3) {
        const unsigned int value = (static_cast<unsigned int>(values[i]) << 18) |
                                   (static_cast<unsigned int>(values[i + 1]) << 12) |
                                   (static_cast<unsigned int>(values[i + 2]) << 6);
        out->push_back(static_cast<unsigned char>((value >> 16) & 0xFF));
        out->push_back(static_cast<unsigned char>((value >> 8) & 0xFF));
    }
    return true;
}

std::string sha256_hex(const std::string &text)
{
    unsigned char digest[EVP_MAX_MD_SIZE];
    unsigned int length = 0;
    if (EVP_Digest(text.data(), text.size(), digest, &length, EVP_sha256(), nullptr) != 1) {
        return std::string();
    }
    std::string out;
    out.reserve(length * 2);
    for (unsigned int i = 0; i < length; ++i) {
        char buffer[3];
        std::snprintf(buffer, sizeof(buffer), "%02x", digest[i]);
        out += buffer;
    }
    return out;
}

bool RelayItem::valid() const
{
    return version == 1 && stamp > 0 && type == "text" &&
           size <= kMaxTextBytes &&
           size == static_cast<std::int64_t>(text.size()) && hash == sha256_hex(text);
}

RelayItem RelayItem::from_text(const std::string &text, std::int64_t stamp,
                               const std::string &source)
{
    RelayItem item;
    item.stamp = stamp;
    item.text = text;
    item.hash = sha256_hex(text);
    item.size = static_cast<std::int64_t>(text.size());
    item.source = source;
    item.version = 1;
    item.type = "text";
    return item;
}

std::string RelayItem::to_json() const
{
    // Hand-rolled to keep the key order identical to the Android client's
    // JSONObject sequence, which makes a captured .cyr easy to compare.
    auto quoted = [](const std::string &value) {
        std::string out = "\"";
        for (const unsigned char c : value) {
            switch (c) {
            case '"':
                out += "\\\"";
                break;
            case '\\':
                out += "\\\\";
                break;
            case '\n':
                out += "\\n";
                break;
            case '\r':
                out += "\\r";
                break;
            case '\t':
                out += "\\t";
                break;
            case '\b':
                out += "\\b";
                break;
            case '\f':
                out += "\\f";
                break;
            default:
                if (c < 0x20) {
                    char buffer[8];
                    std::snprintf(buffer, sizeof(buffer), "\\u%04x", c);
                    out += buffer;
                } else {
                    out += static_cast<char>(c);
                }
            }
        }
        out += '"';
        return out;
    };

    std::string out = "{";
    out += "\"v\":" + std::to_string(version);
    out += ",\"stamp\":" + std::to_string(stamp);
    out += ",\"type\":" + quoted(type);
    out += ",\"text\":" + quoted(text);
    out += ",\"hash\":" + quoted(hash);
    out += ",\"size\":" + std::to_string(size);
    out += ",\"source\":" + (source.empty() ? std::string("null") : quoted(source));
    out += "}";
    return out;
}

bool RelayItem::from_json(const std::string &body, RelayItem *out)
{
    // A tiny scanner is enough for this flat object; pulling in a JSON library
    // here would not buy anything and the field set is fixed by the protocol.
    auto find_value = [&body](const std::string &key, std::string *value) {
        const std::string needle = "\"" + key + "\"";
        std::size_t at = body.find(needle);
        if (at == std::string::npos) {
            return false;
        }
        at = body.find(':', at + needle.size());
        if (at == std::string::npos) {
            return false;
        }
        ++at;
        while (at < body.size() &&
               (body[at] == ' ' || body[at] == '\t' || body[at] == '\n' ||
                body[at] == '\r')) {
            ++at;
        }
        if (at >= body.size()) {
            return false;
        }
        if (body[at] == '"') {
            ++at;
            std::string result;
            while (at < body.size() && body[at] != '"') {
                if (body[at] == '\\' && at + 1 < body.size()) {
                    const char next = body[at + 1];
                    switch (next) {
                    case 'n':
                        result += '\n';
                        break;
                    case 'r':
                        result += '\r';
                        break;
                    case 't':
                        result += '\t';
                        break;
                    case 'b':
                        result += '\b';
                        break;
                    case 'f':
                        result += '\f';
                        break;
                    case 'u': {
                        if (at + 5 < body.size()) {
                            const std::string hex = body.substr(at + 2, 4);
                            const long code = std::strtol(hex.c_str(), nullptr, 16);
                            // Encode as UTF-8; surrogate pairs are not produced by
                            // this protocol (it only escapes control characters).
                            if (code < 0x80) {
                                result += static_cast<char>(code);
                            } else if (code < 0x800) {
                                result += static_cast<char>(0xC0 | (code >> 6));
                                result += static_cast<char>(0x80 | (code & 0x3F));
                            } else {
                                result += static_cast<char>(0xE0 | (code >> 12));
                                result += static_cast<char>(0x80 | ((code >> 6) & 0x3F));
                                result += static_cast<char>(0x80 | (code & 0x3F));
                            }
                            at += 4;
                        }
                        break;
                    }
                    default:
                        result += next;
                    }
                    at += 2;
                    continue;
                }
                result += body[at];
                ++at;
            }
            *value = std::move(result);
            return true;
        }

        // Number or literal.
        std::size_t end = at;
        while (end < body.size() && body[end] != ',' && body[end] != '}' &&
               body[end] != ' ' && body[end] != '\n' && body[end] != '\r') {
            ++end;
        }
        *value = body.substr(at, end - at);
        return true;
    };

    std::string text;
    std::string hash;
    std::string size_text;
    std::string stamp_text;
    std::string version_text;
    std::string type;
    if (!find_value("text", &text) || !find_value("hash", &hash) ||
        !find_value("size", &size_text) || !find_value("stamp", &stamp_text)) {
        return false;
    }
    find_value("v", &version_text);
    find_value("type", &type);

    RelayItem item;
    item.text = std::move(text);
    item.hash = std::move(hash);
    item.size = std::atoll(size_text.c_str());
    item.stamp = std::atoll(stamp_text.c_str());
    item.version = version_text.empty() ? 1 : std::atoi(version_text.c_str());
    item.type = type.empty() ? "text" : type;
    std::string source;
    if (find_value("source", &source) && source != "null") {
        item.source = std::move(source);
    }
    *out = std::move(item);
    return true;
}

std::string RelayCode::to_uri() const
{
    return "cyime://relay?v=1&g=" + group_id + "&k=" + base64url_encode(key) +
           "&u=" + escape(url);
}

RelayCode RelayCode::parse(const std::string &text)
{
    std::string trimmed = text;
    // Tolerate surrounding whitespace and a trailing newline from a paste.
    const std::size_t first = trimmed.find_first_not_of(" \t\r\n");
    const std::size_t last = trimmed.find_last_not_of(" \t\r\n");
    if (first == std::string::npos) {
        throw std::invalid_argument("这不是 CyIME 的同步码。");
    }
    trimmed = trimmed.substr(first, last - first + 1);

    if (trimmed.rfind("cyime://relay?", 0) != 0) {
        throw std::invalid_argument("这不是 CyIME 的同步码。");
    }

    const std::string query = trimmed.substr(trimmed.find('?') + 1);
    std::map<std::string, std::string> fields;
    std::size_t at = 0;
    while (at <= query.size()) {
        const std::size_t next = query.find('&', at);
        const std::string part = query.substr(
            at, next == std::string::npos ? std::string::npos : next - at);
        const std::size_t equals = part.find('=');
        if (equals != std::string::npos) {
            const std::string key = part.substr(0, equals);
            const std::string value = unescape(part.substr(equals + 1));
            // First occurrence wins, matching the Android groupBy/first().
            if (fields.find(key) == fields.end()) {
                fields[key] = value;
            }
        }
        if (next == std::string::npos) {
            break;
        }
        at = next + 1;
    }

    if (fields["v"] != "1") {
        throw std::invalid_argument("同步码版本不支持，请把两边都更新到最新版。");
    }

    RelayCode code;
    code.group_id = canonical_uuid(fields["g"]);
    if (code.group_id.empty()) {
        throw std::invalid_argument("同步码不完整。");
    }

    std::string key_text = fields["k"];
    while (!key_text.empty() && key_text.back() == '=') {
        key_text.pop_back();
    }
    if (!base64url_decode(key_text, &code.key) ||
        code.key.size() != envelope::kKeySize) {
        throw std::invalid_argument("同步码不完整。");
    }

    code.url = fields["u"];
    return code;
}

std::string envelope::seal(const std::vector<unsigned char> &key,
                           const std::string &group_id, const std::string &device_id,
                           const RelayItem &item)
{
    if (key.size() != kKeySize) {
        throw std::runtime_error("relay key must be 32 bytes");
    }
    const std::string plain = item.to_json();
    const std::size_t overhead = sizeof(kMagic) + kNonceSize + kTagSize;
    if (plain.size() + overhead > kMaxFileBytes) {
        throw std::runtime_error("加密文件超过 512 KiB，未同步。");
    }

    std::vector<unsigned char> nonce(kNonceSize);
    if (RAND_bytes(nonce.data(), static_cast<int>(nonce.size())) != 1) {
        throw std::runtime_error("无法生成随机数");
    }

    EVP_CIPHER_CTX *context = EVP_CIPHER_CTX_new();
    if (context == nullptr) {
        throw std::runtime_error("无法创建加密上下文");
    }

    std::string output;
    output.resize(plain.size() + kTagSize);
    const std::string aad = associated_data(group_id, device_id);
    int produced = 0;
    int total = 0;
    bool ok = EVP_EncryptInit_ex(context, EVP_aes_256_gcm(), nullptr, nullptr, nullptr) == 1 &&
              EVP_CIPHER_CTX_ctrl(context, EVP_CTRL_GCM_SET_IVLEN,
                                  static_cast<int>(kNonceSize), nullptr) == 1 &&
              EVP_EncryptInit_ex(context, nullptr, nullptr, key.data(), nonce.data()) == 1 &&
              EVP_EncryptUpdate(context, nullptr, &produced,
                                reinterpret_cast<const unsigned char *>(aad.data()),
                                static_cast<int>(aad.size())) == 1 &&
              EVP_EncryptUpdate(context, reinterpret_cast<unsigned char *>(output.data()),
                                &produced,
                                reinterpret_cast<const unsigned char *>(plain.data()),
                                static_cast<int>(plain.size())) == 1;
    if (ok) {
        total = produced;
        ok = EVP_EncryptFinal_ex(
                 context, reinterpret_cast<unsigned char *>(output.data()) + total,
                 &produced) == 1;
        total += produced;
    }
    if (ok) {
        ok = EVP_CIPHER_CTX_ctrl(context, EVP_CTRL_GCM_GET_TAG,
                                 static_cast<int>(kTagSize),
                                 output.data() + total) == 1;
    }
    EVP_CIPHER_CTX_free(context);

    if (!ok) {
        throw std::runtime_error("加密失败");
    }
    output.resize(static_cast<std::size_t>(total) + kTagSize);

    std::string file(kMagic, sizeof(kMagic));
    file.append(reinterpret_cast<const char *>(nonce.data()), nonce.size());
    file += output;
    return file;
}

bool envelope::open(const std::vector<unsigned char> &key, const std::string &group_id,
                    const std::string &device_id, const std::string &file,
                    RelayItem *out)
{
    const std::size_t overhead = sizeof(kMagic) + kNonceSize + kTagSize;
    if (key.size() != kKeySize || file.size() < overhead ||
        file.size() > kMaxFileBytes) {
        return false;
    }
    if (std::memcmp(file.data(), kMagic, sizeof(kMagic)) != 0) {
        return false;
    }

    const unsigned char *nonce =
        reinterpret_cast<const unsigned char *>(file.data() + sizeof(kMagic));
    const std::size_t cipher_size = file.size() - overhead;
    const unsigned char *cipher = nonce + kNonceSize;
    const unsigned char *tag = cipher + cipher_size;

    EVP_CIPHER_CTX *context = EVP_CIPHER_CTX_new();
    if (context == nullptr) {
        return false;
    }

    std::string plain;
    plain.resize(cipher_size);
    const std::string aad = associated_data(group_id, device_id);
    int produced = 0;
    int total = 0;
    bool ok = EVP_DecryptInit_ex(context, EVP_aes_256_gcm(), nullptr, nullptr, nullptr) == 1 &&
              EVP_CIPHER_CTX_ctrl(context, EVP_CTRL_GCM_SET_IVLEN,
                                  static_cast<int>(kNonceSize), nullptr) == 1 &&
              EVP_DecryptInit_ex(context, nullptr, nullptr, key.data(), nonce) == 1 &&
              EVP_DecryptUpdate(context, nullptr, &produced,
                                reinterpret_cast<const unsigned char *>(aad.data()),
                                static_cast<int>(aad.size())) == 1;
    if (ok && cipher_size > 0) {
        ok = EVP_DecryptUpdate(context, reinterpret_cast<unsigned char *>(plain.data()),
                               &produced, cipher, static_cast<int>(cipher_size)) == 1;
    }
    if (ok) {
        total = produced;
        ok = EVP_CIPHER_CTX_ctrl(context, EVP_CTRL_GCM_SET_TAG,
                                 static_cast<int>(kTagSize),
                                 const_cast<unsigned char *>(tag)) == 1;
    }
    if (ok) {
        ok = EVP_DecryptFinal_ex(
                 context, reinterpret_cast<unsigned char *>(plain.data()) + total,
                 &produced) == 1;
        total += produced;
    }
    EVP_CIPHER_CTX_free(context);

    if (!ok) {
        return false;  // wrong key, wrong group/device, or tampered file
    }
    plain.resize(static_cast<std::size_t>(total));

    RelayItem item;
    if (!RelayItem::from_json(plain, &item)) {
        return false;
    }
    if (!item.valid()) {
        return false;
    }
    *out = std::move(item);
    return true;
}

std::string canonical_uuid(const std::string &text)
{
    std::string hex;
    hex.reserve(32);
    for (const unsigned char c : text) {
        if (c == '-') {
            continue;
        }
        if (std::isxdigit(c) == 0) {
            return std::string();
        }
        hex += static_cast<char>(std::tolower(c));
    }
    if (hex.size() != 32) {
        return std::string();
    }
    return hex.substr(0, 8) + "-" + hex.substr(8, 4) + "-" + hex.substr(12, 4) +
           "-" + hex.substr(16, 4) + "-" + hex.substr(20, 12);
}

std::string random_uuid()
{
    unsigned char bytes[16];
    if (RAND_bytes(bytes, sizeof(bytes)) != 1) {
        // Fall back to the clock; a collision here only costs a re-pairing.
        const auto now = static_cast<unsigned long long>(
            std::chrono::system_clock::now().time_since_epoch().count());
        for (std::size_t i = 0; i < sizeof(bytes); ++i) {
            bytes[i] = static_cast<unsigned char>((now >> (i * 8)) & 0xFF);
        }
    }
    bytes[6] = static_cast<unsigned char>((bytes[6] & 0x0F) | 0x40);  // version 4
    bytes[8] = static_cast<unsigned char>((bytes[8] & 0x3F) | 0x80);  // variant

    char buffer[37];
    std::snprintf(buffer, sizeof(buffer),
                  "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
                  bytes[0], bytes[1], bytes[2], bytes[3], bytes[4], bytes[5],
                  bytes[6], bytes[7], bytes[8], bytes[9], bytes[10], bytes[11],
                  bytes[12], bytes[13], bytes[14], bytes[15]);
    return std::string(buffer);
}

std::vector<RelayEntry> parse_relay_list(const std::string &xml)
{
    // Find the text of the first element whose local name matches. Prefixes vary
    // between servers (d:, D:, none), so only the local name is compared.
    auto tag_text = [](const std::string &block, const std::string &name) {
        std::size_t at = 0;
        while (true) {
            at = block.find('<', at);
            if (at == std::string::npos) {
                return std::string();
            }
            if (at + 1 < block.size() && block[at + 1] == '/') {
                at += 2;  // closing tag, keep scanning
                continue;
            }
            std::size_t name_start = at + 1;
            std::size_t name_end = name_start;
            while (name_end < block.size() &&
                   (std::isalnum(static_cast<unsigned char>(block[name_end])) != 0 ||
                    block[name_end] == ':' || block[name_end] == '_' ||
                    block[name_end] == '-')) {
                ++name_end;
            }
            const std::string qualified =
                block.substr(name_start, name_end - name_start);
            const std::size_t colon = qualified.rfind(':');
            const std::string local =
                colon == std::string::npos ? qualified : qualified.substr(colon + 1);
            if (local != name) {
                at = name_end;
                continue;
            }
            const std::size_t gt = block.find('>', name_end);
            if (gt == std::string::npos) {
                return std::string();
            }
            if (gt > 0 && block[gt - 1] == '/') {
                return std::string();  // self-closing: no text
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

    std::vector<RelayEntry> entries;
    std::size_t at = 0;
    while (true) {
        // Find the next <...response ...> opening tag.
        std::size_t response_at = std::string::npos;
        std::size_t search = at;
        while (true) {
            const std::size_t lt = xml.find('<', search);
            if (lt == std::string::npos) {
                break;
            }
            if (lt + 1 < xml.size() && xml[lt + 1] == '/') {
                search = lt + 2;
                continue;
            }
            std::size_t name_end = lt + 1;
            while (name_end < xml.size() &&
                   (std::isalnum(static_cast<unsigned char>(xml[name_end])) != 0 ||
                    xml[name_end] == ':' || xml[name_end] == '_' ||
                    xml[name_end] == '-')) {
                ++name_end;
            }
            const std::string qualified = xml.substr(lt + 1, name_end - lt - 1);
            const std::size_t colon = qualified.rfind(':');
            const std::string local =
                colon == std::string::npos ? qualified : qualified.substr(colon + 1);
            if (local == "response") {
                response_at = lt;
                break;
            }
            search = name_end;
        }
        if (response_at == std::string::npos) {
            break;
        }

        const std::size_t gt = xml.find('>', response_at);
        if (gt == std::string::npos) {
            break;
        }
        // Walk forward to the matching </...response>.
        const std::size_t close = xml.find("</", gt);
        std::size_t block_end = std::string::npos;
        std::size_t scan = close;
        while (scan != std::string::npos) {
            const std::size_t scan_gt = xml.find('>', scan);
            if (scan_gt == std::string::npos) {
                break;
            }
            const std::string closing = xml.substr(scan + 2, scan_gt - scan - 2);
            const std::size_t ccolon = closing.rfind(':');
            const std::string clocal =
                ccolon == std::string::npos ? closing : closing.substr(ccolon + 1);
            if (clocal == "response") {
                block_end = scan;
                break;
            }
            scan = xml.find("</", scan_gt);
        }
        if (block_end == std::string::npos) {
            break;
        }

        const std::string block = xml.substr(gt + 1, block_end - gt - 1);
        at = block_end + 2;

        std::string href = tag_text(block, "href");
        if (href.empty()) {
            continue;
        }
        // Drop a trailing slash and any percent-encoding the server applied.
        while (!href.empty() && href.back() == '/') {
            href.pop_back();
        }
        const std::size_t slash = href.rfind('/');
        const std::string name = slash == std::string::npos ? href : href.substr(slash + 1);
        if (name.size() <= 4 || lower(name.substr(name.size() - 4)) != ".cyr") {
            continue;
        }
        const std::string device = canonical_uuid(name.substr(0, name.size() - 4));
        if (device.empty()) {
            continue;
        }

        RelayEntry entry;
        entry.device_id = device;
        const std::string etag = tag_text(block, "getetag");
        const std::string modified = tag_text(block, "getlastmodified");
        const std::string length = tag_text(block, "getcontentlength");
        entry.length = std::atoll(length.c_str());
        entry.version = !etag.empty() ? etag
                                      : modified + "/" + std::to_string(entry.length);
        entries.push_back(std::move(entry));
    }
    return entries;
}

}  // namespace relay
