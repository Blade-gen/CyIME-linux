// SPDX-License-Identifier: GPL-3.0-only
#include "backup.h"

#include "rime_engine.h"
#include "wordbook.h"

#include <glib.h>
#include <glib/gstdio.h>
#include <zlib.h>

#include <leveldb/c.h>
#include <nlohmann/json.hpp>
#include <rime/dict/user_db.h>

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <set>
#include <string>
#include <utility>
#include <vector>
#include <unistd.h>

namespace backup {
namespace {

constexpr const char *kFormat = "cyime.linux.backup.v1";
constexpr const char *kPrefix = "cyime_backup/";
constexpr std::uint64_t kMaxArchiveBytes = 256ULL * 1024 * 1024;

// ── 小工具 ─────────────────────────────────────────────────────────────────

std::string trim_copy(const std::string &value)
{
    const auto begin = value.find_first_not_of(" \t\r\n");
    if (begin == std::string::npos) {
        return {};
    }
    const auto end = value.find_last_not_of(" \t\r\n");
    return value.substr(begin, end - begin + 1);
}

bool read_file(const std::string &path, std::string *out)
{
    gchar *contents = nullptr;
    gsize length = 0;
    GError *error = nullptr;
    if (!g_file_get_contents(path.c_str(), &contents, &length, &error)) {
        if (error != nullptr) {
            g_error_free(error);
        }
        return false;
    }
    out->assign(contents, length);
    g_free(contents);
    return true;
}

bool write_file(const std::string &path, const std::string &contents, int mode = 0)
{
    const auto slash = path.find_last_of('/');
    if (slash != std::string::npos && slash > 0) {
        g_mkdir_with_parents(path.substr(0, slash).c_str(), 0700);
    }
    if (!g_file_set_contents(path.c_str(), contents.data(),
                             static_cast<gssize>(contents.size()), nullptr)) {
        return false;
    }
    if (mode != 0) {
        g_chmod(path.c_str(), mode);
    }
    return true;
}

bool dir_exists(const std::string &path)
{
    return g_file_test(path.c_str(), G_FILE_TEST_IS_DIR) != FALSE;
}

bool file_exists(const std::string &path)
{
    return g_file_test(path.c_str(), G_FILE_TEST_IS_REGULAR) != FALSE;
}

std::string config_dir()
{
    return std::string(g_get_user_config_dir()) + "/cyime-linux";
}

std::string data_dir()
{
    return std::string(g_get_user_data_dir()) + "/cyime-linux";
}

std::string cache_dir()
{
    return std::string(g_get_user_cache_dir()) + "/cyime-linux";
}

void remove_tree(const std::string &path)
{
    if (dir_exists(path)) {
        GDir *dir = g_dir_open(path.c_str(), 0, nullptr);
        if (dir != nullptr) {
            while (const char *name = g_dir_read_name(dir)) {
                remove_tree(path + "/" + name);
            }
            g_dir_close(dir);
        }
        g_rmdir(path.c_str());
    } else {
        g_remove(path.c_str());
    }
}

bool copy_tree(const std::string &source, const std::string &target)
{
    if (!dir_exists(source)) {
        return false;
    }
    g_mkdir_with_parents(target.c_str(), 0700);
    GDir *dir = g_dir_open(source.c_str(), 0, nullptr);
    if (dir == nullptr) {
        return false;
    }
    bool ok = true;
    while (const char *name = g_dir_read_name(dir)) {
        const std::string entry(name);
        // LevelDB 的 LOCK 是运行时锁文件，关闭数据库后可能已经不存在；
        // 它不是数据，复制它既无意义又会让 copy_tree 误判失败。
        if (entry == "LOCK") {
            continue;
        }
        const std::string from = source + "/" + entry;
        const std::string to = target + "/" + entry;
        if (dir_exists(from)) {
            ok = copy_tree(from, to) && ok;
        } else {
            std::string data;
            if (!read_file(from, &data) || !write_file(to, data)) {
                ok = false;
            }
        }
    }
    g_dir_close(dir);
    return ok;
}

void collect_files(const std::string &root, const std::string &relative,
                   const std::string &zip_prefix,
                   std::map<std::string, std::string> *files,
                   const std::set<std::string> &skip_names = {})
{
    const std::string path = relative.empty() ? root : root + "/" + relative;
    GDir *dir = g_dir_open(path.c_str(), 0, nullptr);
    if (dir == nullptr) {
        return;
    }
    while (const char *name = g_dir_read_name(dir)) {
        const std::string entry(name);
        if (skip_names.count(entry) != 0) {
            continue;
        }
        const std::string rel = relative.empty() ? entry : relative + "/" + entry;
        const std::string full = path + "/" + entry;
        if (dir_exists(full)) {
            collect_files(root, rel, zip_prefix, files, skip_names);
        } else {
            std::string data;
            if (read_file(full, &data)) {
                (*files)[zip_prefix + rel] = std::move(data);
            }
        }
    }
    g_dir_close(dir);
}

std::string iso_now()
{
    GDateTime *now = g_date_time_new_now_utc();
    gchar *text = g_date_time_format(now, "%Y-%m-%dT%H:%M:%SZ");
    std::string result = text != nullptr ? text : "";
    if (text != nullptr) {
        g_free(text);
    }
    g_date_time_unref(now);
    return result;
}

std::string stamp_now(const char *format)
{
    GDateTime *now = g_date_time_new_now_local();
    gchar *text = g_date_time_format(now, format);
    std::string result = text != nullptr ? text : "";
    if (text != nullptr) {
        g_free(text);
    }
    g_date_time_unref(now);
    return result;
}

// ── ZIP 读写（只用 stored 写入；读取支持 stored 和 deflate） ───────────────

void put16(std::string &out, std::uint16_t value)
{
    out.push_back(static_cast<char>(value & 0xff));
    out.push_back(static_cast<char>((value >> 8) & 0xff));
}

void put32(std::string &out, std::uint32_t value)
{
    out.push_back(static_cast<char>(value & 0xff));
    out.push_back(static_cast<char>((value >> 8) & 0xff));
    out.push_back(static_cast<char>((value >> 16) & 0xff));
    out.push_back(static_cast<char>((value >> 24) & 0xff));
}

std::uint16_t get16(const std::string &data, std::size_t at)
{
    if (at + 2 > data.size()) {
        return 0;
    }
    return static_cast<std::uint16_t>(
        static_cast<unsigned char>(data[at]) |
        (static_cast<std::uint16_t>(static_cast<unsigned char>(data[at + 1])) << 8));
}

std::uint32_t get32(const std::string &data, std::size_t at)
{
    if (at + 4 > data.size()) {
        return 0;
    }
    return static_cast<std::uint32_t>(static_cast<unsigned char>(data[at])) |
           (static_cast<std::uint32_t>(static_cast<unsigned char>(data[at + 1])) << 8) |
           (static_cast<std::uint32_t>(static_cast<unsigned char>(data[at + 2])) << 16) |
           (static_cast<std::uint32_t>(static_cast<unsigned char>(data[at + 3])) << 24);
}

std::uint32_t crc_of(const std::string &data)
{
    uLong crc = crc32(0L, Z_NULL, 0);
    std::size_t at = 0;
    while (at < data.size()) {
        const std::size_t chunk = std::min<std::size_t>(data.size() - at, 1u << 20);
        crc = crc32(crc, reinterpret_cast<const Bytef *>(data.data() + at),
                    static_cast<uInt>(chunk));
        at += chunk;
    }
    return static_cast<std::uint32_t>(crc);
}

bool make_zip(const std::map<std::string, std::string> &files, std::string *out,
              std::string *error)
{
    std::string body;
    struct Central {
        std::string name;
        std::uint32_t crc = 0;
        std::uint32_t size = 0;
        std::uint32_t offset = 0;
    };
    std::vector<Central> central;
    for (const auto &[name, data] : files) {
        if (data.size() > 0xffffffffULL || body.size() > 0xffffffffULL) {
            if (error != nullptr) {
                *error = "备份内容过大";
            }
            return false;
        }
        Central entry;
        entry.name = name;
        entry.crc = crc_of(data);
        entry.size = static_cast<std::uint32_t>(data.size());
        entry.offset = static_cast<std::uint32_t>(body.size());
        put32(body, 0x04034b50);
        put16(body, 20);
        put16(body, 0);
        put16(body, 0);  // stored
        put16(body, 0);
        put16(body, 0);
        put32(body, entry.crc);
        put32(body, entry.size);
        put32(body, entry.size);
        put16(body, static_cast<std::uint16_t>(name.size()));
        put16(body, 0);
        body += name;
        body += data;
        central.push_back(std::move(entry));
    }
    const std::uint32_t cd_offset = static_cast<std::uint32_t>(body.size());
    for (const auto &entry : central) {
        put32(body, 0x02014b50);
        put16(body, 20);
        put16(body, 20);
        put16(body, 0);
        put16(body, 0);
        put16(body, 0);
        put16(body, 0);
        put32(body, entry.crc);
        put32(body, entry.size);
        put32(body, entry.size);
        put16(body, static_cast<std::uint16_t>(entry.name.size()));
        put16(body, 0);
        put16(body, 0);
        put16(body, 0);
        put16(body, 0);
        put32(body, 0);
        put32(body, entry.offset);
        body += entry.name;
    }
    const std::uint32_t cd_size =
        static_cast<std::uint32_t>(body.size()) - cd_offset;
    put32(body, 0x06054b50);
    put16(body, 0);
    put16(body, 0);
    put16(body, static_cast<std::uint16_t>(central.size()));
    put16(body, static_cast<std::uint16_t>(central.size()));
    put32(body, cd_size);
    put32(body, cd_offset);
    put16(body, 0);
    *out = std::move(body);
    return true;
}

bool safe_entry_name(const std::string &name)
{
    if (name.empty() || name.front() == '/' || name.find('\\') != std::string::npos) {
        return false;
    }
    std::size_t start = 0;
    while (start <= name.size()) {
        const std::size_t slash = name.find('/', start);
        const std::string part = slash == std::string::npos
                                     ? name.substr(start)
                                     : name.substr(start, slash - start);
        if (part.empty() || part == "." || part == "..") {
            return false;
        }
        if (slash == std::string::npos) {
            break;
        }
        start = slash + 1;
    }
    return true;
}

bool inflate_raw(const char *input, std::size_t input_size, std::size_t expected,
                 std::string *out, std::string *error)
{
    z_stream stream{};
    if (inflateInit2(&stream, -MAX_WBITS) != Z_OK) {
        if (error != nullptr) {
            *error = "解压备份失败";
        }
        return false;
    }
    stream.next_in = reinterpret_cast<Bytef *>(const_cast<char *>(input));
    stream.avail_in = static_cast<uInt>(input_size);
    out->clear();
    out->reserve(expected + 16);
    unsigned char buffer[65536];
    int status = Z_OK;
    while (status == Z_OK) {
        stream.next_out = buffer;
        stream.avail_out = sizeof(buffer);
        status = inflate(&stream, Z_NO_FLUSH);
        const std::size_t produced = sizeof(buffer) - stream.avail_out;
        if (out->size() + produced > kMaxArchiveBytes) {
            inflateEnd(&stream);
            if (error != nullptr) {
                *error = "备份包解压后超过 256 MB";
            }
            return false;
        }
        out->append(reinterpret_cast<char *>(buffer), produced);
    }
    inflateEnd(&stream);
    if (status != Z_STREAM_END) {
        if (error != nullptr) {
            *error = "备份包解压失败";
        }
        return false;
    }
    return true;
}

bool read_zip(const std::string &path, std::map<std::string, std::string> *files,
              std::string *error)
{
    std::string data;
    if (!read_file(path, &data)) {
        if (error != nullptr) {
            *error = "无法读取备份文件：" + path;
        }
        return false;
    }
    if (data.size() < 22) {
        if (error != nullptr) {
            *error = "不是有效的备份文件（zip 不完整）";
        }
        return false;
    }
    std::size_t eocd = std::string::npos;
    const std::size_t lowest = data.size() > 65557 ? data.size() - 65557 : 0;
    for (std::size_t i = data.size() - 22;; --i) {
        if (data[i] == 'P' && data[i + 1] == 'K' && data[i + 2] == 5 &&
            data[i + 3] == 6) {
            eocd = i;
            break;
        }
        if (i == lowest) {
            break;
        }
    }
    if (eocd == std::string::npos) {
        if (error != nullptr) {
            *error = "不是有效的备份文件（找不到 zip 目录）";
        }
        return false;
    }
    const std::uint16_t total = get16(data, eocd + 10);
    const std::uint32_t cd_offset = get32(data, eocd + 16);
    std::size_t pos = cd_offset;
    std::uint64_t total_out = 0;
    for (int entry = 0; entry < total && pos + 46 <= data.size(); ++entry) {
        if (get32(data, pos) != 0x02014b50) {
            if (error != nullptr) {
                *error = "备份包的 zip 目录损坏";
            }
            return false;
        }
        const std::uint16_t flags = get16(data, pos + 8);
        const std::uint16_t method = get16(data, pos + 10);
        const std::uint32_t compressed = get32(data, pos + 20);
        const std::uint32_t uncompressed = get32(data, pos + 24);
        const std::uint16_t name_len = get16(data, pos + 28);
        const std::uint16_t extra_len = get16(data, pos + 30);
        const std::uint16_t comment_len = get16(data, pos + 32);
        const std::uint32_t local = get32(data, pos + 42);
        if (pos + 46 + name_len > data.size()) {
            if (error != nullptr) {
                *error = "备份包的 zip 目录损坏";
            }
            return false;
        }
        const std::string name = data.substr(pos + 46, name_len);
        pos += 46 + name_len + extra_len + comment_len;
        if (!safe_entry_name(name)) {
            if (error != nullptr) {
                *error = "备份包包含不安全的路径：" + name;
            }
            return false;
        }
        if (local + 30 > data.size() || get32(data, local) != 0x04034b50) {
            if (error != nullptr) {
                *error = "备份包的 zip 文件不完整";
            }
            return false;
        }
        const std::uint16_t local_name = get16(data, local + 26);
        const std::uint16_t local_extra = get16(data, local + 28);
        const std::size_t data_start = local + 30 + local_name + local_extra;
        if (data_start + compressed > data.size()) {
            if (error != nullptr) {
                *error = "备份包的 zip 文件不完整";
            }
            return false;
        }
        std::string content;
        if (method == 0) {
            content.assign(data.data() + data_start, compressed);
        } else if (method == 8) {
            if (!inflate_raw(data.data() + data_start, compressed, uncompressed,
                             &content, error)) {
                return false;
            }
        } else {
            if (error != nullptr) {
                *error = "备份包使用了不支持的压缩方式";
            }
            return false;
        }
        if ((flags & 0x1) != 0) {  // 加密条目不支持
            if (error != nullptr) {
                *error = "备份包有加密条目";
            }
            return false;
        }
        total_out += content.size();
        if (total_out > kMaxArchiveBytes) {
            if (error != nullptr) {
                *error = "备份包解压后超过 256 MB";
            }
            return false;
        }
        (*files)[name] = std::move(content);
    }
    return true;
}

// ── 导出 ───────────────────────────────────────────────────────────────────

bool export_internal(const std::string &path, bool personal,
                     std::string *result_json, std::string *error)
{
    const std::string cfg_path = config_dir() + "/config.json";
    const std::string rime = wordbook::user_dir();
    const std::string data = data_dir();
    std::map<std::string, std::string> files;

    std::string config_text;
    if (!read_file(cfg_path, &config_text)) {
        if (error != nullptr) {
            *error = "找不到设置文件：" + cfg_path;
        }
        return false;
    }
    try {
        const auto parsed = nlohmann::json::parse(config_text);
        if (!parsed.is_object()) {
            if (error != nullptr) {
                *error = "设置文件不是有效的 JSON";
            }
            return false;
        }
    } catch (const nlohmann::json::exception &) {
        if (error != nullptr) {
            *error = "设置文件不是有效的 JSON";
        }
        return false;
    }
    files[std::string(kPrefix) + "config.json"] = config_text;

    std::string phrases;
    const bool have_phrases = read_file(rime + "/cyime_phrases.txt", &phrases);
    files[std::string(kPrefix) + "rime/cyime_phrases.txt"] =
        have_phrases ? phrases : "";

    int userdb_count = 0;
    if (personal) {
        std::string state;
        if (read_file(data + "/dictionaries.json", &state)) {
            files[std::string(kPrefix) + "dictionaries.json"] = state;
        }
        collect_files(data + "/dictionaries", "", std::string(kPrefix) + "dictionaries/",
                      &files);
        if (read_file(data + "/cyime-builtins.json", &state)) {
            files[std::string(kPrefix) + "cyime-builtins.json"] = state;
        }
        GDir *dir = g_dir_open(rime.c_str(), 0, nullptr);
        if (dir != nullptr) {
            while (const char *name = g_dir_read_name(dir)) {
                const std::string entry(name);
                if (entry.size() <= 7 ||
                    entry.compare(entry.size() - 7, 7, ".userdb") != 0 ||
                    !dir_exists(rime + "/" + entry)) {
                    continue;
                }
                ++userdb_count;
                collect_files(rime + "/" + entry, "",
                              std::string(kPrefix) + "rime/userdb/" + entry + "/",
                              &files, {"LOCK", "LOG", "LOG.old"});
            }
            g_dir_close(dir);
        }
    }

    nlohmann::json manifest;
    manifest["format"] = kFormat;
    manifest["app"] = "cyime-linux";
    manifest["created_at"] = iso_now();
    manifest["includes_personal"] = personal;
    files[std::string(kPrefix) + "manifest.json"] = manifest.dump(2) + "\n";

    std::string zip;
    if (!make_zip(files, &zip, error)) {
        return false;
    }
    const std::string temp = path + ".tmp." + std::to_string(getpid());
    if (!write_file(temp, zip, 0600)) {
        if (error != nullptr) {
            *error = "无法写入备份文件：" + path;
        }
        return false;
    }
    if (g_rename(temp.c_str(), path.c_str()) != 0) {
        g_remove(temp.c_str());
        if (error != nullptr) {
            *error = "无法写入备份文件：" + path;
        }
        return false;
    }
    if (result_json != nullptr) {
        nlohmann::json result;
        result["path"] = path;
        result["includes_personal"] = personal;
        result["files"] = files.size();
        result["userdbs"] = userdb_count;
        *result_json = result.dump();
    }
    return true;
}

// ── Rime 用户词库合并 ──────────────────────────────────────────────────────

struct DbRow {
    int commits = 0;
    double dee = 0;
    unsigned long long tick = 0;
};

std::string meta_key(const std::string &name)
{
    return std::string(1, '\x01') + name;
}

unsigned long long parse_u64(const std::string &value)
{
    char *end = nullptr;
    const unsigned long long v = std::strtoull(value.c_str(), &end, 10);
    return end == value.c_str() ? 0 : v;
}

bool load_userdb(const std::string &path, std::map<std::string, DbRow> *rows,
                 std::map<std::string, std::string> *meta,
                 unsigned long long *max_tick, std::string *error)
{
    auto *options = leveldb_options_create();
    char *db_error = nullptr;
    auto *db = leveldb_open(options, path.c_str(), &db_error);
    if (db == nullptr) {
        if (error != nullptr) {
            *error = std::string("无法读取用户词库") +
                     (db_error != nullptr ? std::string("：") + db_error : "");
        }
        if (db_error != nullptr) {
            leveldb_free(db_error);
        }
        leveldb_options_destroy(options);
        return false;
    }
    auto *read_options = leveldb_readoptions_create();
    auto *it = leveldb_create_iterator(db, read_options);
    for (leveldb_iter_seek_to_first(it); leveldb_iter_valid(it);
         leveldb_iter_next(it)) {
        size_t kl = 0;
        size_t vl = 0;
        const char *k = leveldb_iter_key(it, &kl);
        const char *v = leveldb_iter_value(it, &vl);
        if (k == nullptr || v == nullptr) {
            continue;
        }
        const std::string key(k, kl);
        if (!key.empty() && static_cast<unsigned char>(key[0]) == 0x01) {
            (*meta)[key] = std::string(v, vl);
            continue;
        }
        rime::UserDbValue dv;
        if (!dv.Unpack(std::string(v, vl))) {
            continue;
        }
        DbRow row{dv.commits, dv.dee, static_cast<unsigned long long>(dv.tick)};
        (*rows)[key] = row;
        if (row.commits > 0) {
            *max_tick = std::max(*max_tick, row.tick);
        }
    }
    leveldb_iter_destroy(it);
    leveldb_close(db);
    leveldb_readoptions_destroy(read_options);
    leveldb_options_destroy(options);
    return true;
}

bool merge_userdb(const std::string &local_db, const std::string &backup_db,
                  const std::string &out_db, std::string *error)
{
    std::map<std::string, DbRow> local_rows, backup_rows, merged;
    std::map<std::string, std::string> local_meta, backup_meta;
    unsigned long long local_max = 0, backup_max = 0;
    const bool have_local = dir_exists(local_db);
    const bool have_backup = dir_exists(backup_db);
    if (have_local &&
        !load_userdb(local_db, &local_rows, &local_meta, &local_max, error)) {
        return false;
    }
    if (have_backup &&
        !load_userdb(backup_db, &backup_rows, &backup_meta, &backup_max, error)) {
        return false;
    }
    const unsigned long long local_tick =
        parse_u64(local_meta.count(meta_key("/tick")) ? local_meta[meta_key("/tick")] : "");
    const unsigned long long backup_tick =
        parse_u64(backup_meta.count(meta_key("/tick")) ? backup_meta[meta_key("/tick")] : "");
    const unsigned long long new_tick =
        std::max({local_tick, backup_tick, local_max, backup_max, 1ULL});

    // 个人数据恢复：两边都是学习历史，能合并就合并（同一 key 的次数相加，
    // 衰减值取较高者），两边的词都刷新到新的 tick，避免旧 tick 被衰减掉。
    for (const auto &[key, row] : backup_rows) {
        if (row.commits <= 0) {
            continue;
        }
        DbRow r = row;
        r.tick = new_tick;
        merged[key] = r;
    }
    for (const auto &[key, row] : local_rows) {
        auto it = merged.find(key);
        if (it != merged.end()) {
            it->second.commits =
                std::max(0, it->second.commits) + std::max(0, row.commits);
            if (row.dee > it->second.dee) {
                it->second.dee = row.dee;
            }
            it->second.tick = new_tick;
        } else {
            DbRow r = row;
            r.tick = new_tick;
            merged[key] = r;
        }
    }

    remove_tree(out_db);
    g_mkdir_with_parents(out_db.c_str(), 0700);
    auto *options = leveldb_options_create();
    leveldb_options_set_create_if_missing(options, 1);
    char *db_error = nullptr;
    auto *out = leveldb_open(options, out_db.c_str(), &db_error);
    if (out == nullptr) {
        if (error != nullptr) {
            *error = std::string("无法写入用户词库") +
                     (db_error != nullptr ? std::string("：") + db_error : "");
        }
        if (db_error != nullptr) {
            leveldb_free(db_error);
        }
        leveldb_options_destroy(options);
        return false;
    }
    auto *write_options = leveldb_writeoptions_create();
    std::map<std::string, std::string> meta =
        have_local ? local_meta : backup_meta;
    if (meta.count(meta_key("/db_name")) == 0) {
        meta[meta_key("/db_name")] = "cyime";
    }
    if (meta.count(meta_key("/db_type")) == 0) {
        meta[meta_key("/db_type")] = "userdb";
    }
    if (meta.count(meta_key("/rime_version")) == 0) {
        meta[meta_key("/rime_version")] = "1.17.0";
    }
    if (meta.count(meta_key("/user_id")) == 0) {
        meta[meta_key("/user_id")] = "533a2bb3-3d7e-46b0-a6f0-0251a45b04ac";
    }
    meta[meta_key("/tick")] = std::to_string(new_tick);
    char *put_error = nullptr;
    for (const auto &[key, value] : meta) {
        leveldb_put(out, write_options, key.data(), key.size(), value.data(),
                    value.size(), &put_error);
        if (put_error != nullptr) {
            leveldb_free(put_error);
            put_error = nullptr;
        }
    }
    for (const auto &[key, row] : merged) {
        rime::UserDbValue v;
        v.commits = row.commits;
        v.dee = (row.dee > 0 && std::isfinite(row.dee)) ? row.dee : 0.1;
        v.tick = row.tick;
        const std::string packed = v.Pack();
        leveldb_put(out, write_options, key.data(), key.size(), packed.data(),
                    packed.size(), &put_error);
        if (put_error != nullptr) {
            leveldb_free(put_error);
            put_error = nullptr;
        }
    }
    leveldb_compact_range(out, nullptr, 0, nullptr, 0);
    leveldb_writeoptions_destroy(write_options);
    leveldb_close(out);
    leveldb_options_destroy(options);
    return true;
}

// ── 状态合并 ───────────────────────────────────────────────────────────────

nlohmann::json load_json_object(const std::string &path)
{
    std::string text;
    if (!read_file(path, &text)) {
        return nullptr;
    }
    try {
        auto value = nlohmann::json::parse(text);
        return value.is_object() ? value : nlohmann::json(nullptr);
    } catch (const nlohmann::json::exception &) {
        return nullptr;
    }
}

std::set<std::string> string_set(const nlohmann::json &object, const char *key)
{
    std::set<std::string> result;
    if (object.is_object() && object.contains(key) && object[key].is_array()) {
        for (const auto &item : object[key]) {
            if (item.is_string()) {
                result.insert(item.get<std::string>());
            }
        }
    }
    return result;
}

bool merge_dictionary_states(const std::map<std::string, std::string> &files,
                             const std::string &data_dir, std::string *error)
{
    const std::string backup_state =
        std::string(kPrefix) + "dictionaries.json";
    nlohmann::json local =
        load_json_object(data_dir + "/dictionaries.json");
    nlohmann::json backup = nullptr;
    if (files.count(backup_state) != 0) {
        try {
            backup = nlohmann::json::parse(files.at(backup_state));
        } catch (const nlohmann::json::exception &) {
            if (error != nullptr) {
                *error = "备份里的扩展词库状态无效";
            }
            return false;
        }
        if (!backup.is_object()) {
            if (error != nullptr) {
                *error = "备份里的扩展词库状态无效";
            }
            return false;
        }
    }
    if (!backup.is_object() && !local.is_object()) {
        return true;
    }
    nlohmann::json merged = local.is_object() ? local : nlohmann::json::object();
    if (!merged.contains("imports") || !merged["imports"].is_array()) {
        merged["imports"] = nlohmann::json::array();
    }
    std::set<std::string> ids;
    for (const auto &item : merged["imports"]) {
        if (item.is_object() && item.contains("id") && item["id"].is_string()) {
            ids.insert(item["id"].get<std::string>());
        }
    }
    if (backup.is_object() && backup.contains("imports") &&
        backup["imports"].is_array()) {
        for (const auto &item : backup["imports"]) {
            if (!item.is_object() || !item.contains("id") ||
                !item["id"].is_string()) {
                continue;
            }
            const std::string id = item["id"].get<std::string>();
            if (ids.insert(id).second) {
                merged["imports"].push_back(item);
            }
        }
    }
    for (const char *key : {"selected", "applied"}) {
        auto values = string_set(merged, key);
        const auto from_backup =
            backup.is_object() ? string_set(backup, key) : std::set<std::string>{};
        values.insert(from_backup.begin(), from_backup.end());
        merged[key] = nlohmann::json::array();
        for (const auto &value : values) {
            merged[key].push_back(value);
        }
    }
    if (!write_file(data_dir + "/dictionaries.json", merged.dump(2) + "\n", 0600)) {
        if (error != nullptr) {
            *error = "无法写入扩展词库状态";
        }
        return false;
    }
    // 把备份里的规范化词表放进本地 store；同 id（同 sha）内容一致。
    const std::string prefix = std::string(kPrefix) + "dictionaries/";
    for (const auto &[name, content] : files) {
        if (name.compare(0, prefix.size(), prefix) != 0) {
            continue;
        }
        const std::string relative = name.substr(prefix.size());
        if (relative.empty() || relative.find('/') != std::string::npos) {
            continue;
        }
        if (!write_file(data_dir + "/dictionaries/" + relative, content, 0644)) {
            if (error != nullptr) {
                *error = "无法写入扩展词库文件：" + relative;
            }
            return false;
        }
    }
    return true;
}

bool merge_builtin_states(const std::map<std::string, std::string> &files,
                          const std::string &data_dir)
{
    const std::string backup_state = std::string(kPrefix) + "cyime-builtins.json";
    if (files.count(backup_state) == 0) {
        return true;
    }
    nlohmann::json backup = nullptr;
    nlohmann::json local =
        load_json_object(data_dir + "/cyime-builtins.json");
    try {
        backup = nlohmann::json::parse(files.at(backup_state));
    } catch (const nlohmann::json::exception &) {
        return true;
    }
    if (!backup.is_object()) {
        return true;
    }
    auto enabled = local.is_object() ? string_set(local, "enabled")
                                     : std::set<std::string>{};
    const auto from_backup = string_set(backup, "enabled");
    enabled.insert(from_backup.begin(), from_backup.end());
    nlohmann::json out;
    out["enabled"] = nlohmann::json::array();
    for (const auto &id : enabled) {
        out["enabled"].push_back(id);
    }
    return write_file(data_dir + "/cyime-builtins.json", out.dump(2) + "\n", 0600);
}

}  // namespace

bool export_backup(const std::string &path, bool personal,
                   std::string *result_json, std::string *error)
{
    return export_internal(path, personal, result_json, error);
}

bool restore_backup(const std::string &path, std::string *result_json,
                    std::string *error)
{
    std::map<std::string, std::string> files;
    if (!read_zip(path, &files, error)) {
        return false;
    }
    const std::string manifest_name = std::string(kPrefix) + "manifest.json";
    if (files.count(manifest_name) == 0) {
        if (error != nullptr) {
            *error = "不是 CyIME 的备份文件（缺少 manifest.json）";
        }
        return false;
    }
    bool personal = false;
    try {
        const auto manifest = nlohmann::json::parse(files.at(manifest_name));
        if (!manifest.is_object() ||
            manifest.value("format", std::string()) != kFormat) {
            if (error != nullptr) {
                *error = "不支持的备份文件格式";
            }
            return false;
        }
        personal = manifest.value("includes_personal", false);
    } catch (const nlohmann::json::exception &) {
        if (error != nullptr) {
            *error = "备份文件的 manifest.json 无效";
        }
        return false;
    }

    const std::string config_name = std::string(kPrefix) + "config.json";
    if (files.count(config_name) == 0) {
        if (error != nullptr) {
            *error = "备份缺少设置文件（config.json）";
        }
        return false;
    }
    try {
        const auto config = nlohmann::json::parse(files.at(config_name));
        if (!config.is_object()) {
            if (error != nullptr) {
                *error = "备份里的设置文件不是有效的 JSON";
            }
            return false;
        }
    } catch (const nlohmann::json::exception &) {
        if (error != nullptr) {
            *error = "备份里的设置文件不是有效的 JSON";
        }
        return false;
    }
    const std::string phrases_name = std::string(kPrefix) + "rime/cyime_phrases.txt";
    if (personal) {
        for (const auto &[name, content] : files) {
            if (name == std::string(kPrefix) + "dictionaries.json" ||
                name == std::string(kPrefix) + "cyime-builtins.json") {
                bool valid = false;
                try {
                    valid = nlohmann::json::parse(content).is_object();
                } catch (const nlohmann::json::exception &) {
                    valid = false;
                }
                if (!valid) {
                    if (error != nullptr) {
                        *error = "备份里的词库状态文件无效：" + name;
                    }
                    return false;
                }
            }
        }
    }

    // 恢复前自动备份当前配置（如果备份含个人数据，也把当前个人数据带上）。
    const std::string auto_path =
        data_dir() + "/backups/before-restore-" + stamp_now("%Y%m%d-%H%M%S") + ".zip";
    std::string auto_error;
    if (!export_internal(auto_path, personal, nullptr, &auto_error)) {
        if (error != nullptr) {
            *error = "恢复前自动备份失败：" + auto_error;
        }
        return false;
    }

    const std::string rime = wordbook::user_dir();
    g_mkdir_with_parents((config_dir()).c_str(), 0700);
    if (!write_file(config_dir() + "/config.json", files.at(config_name), 0600)) {
        if (error != nullptr) {
            *error = "无法写入设置文件";
        }
        return false;
    }
    if (files.count(phrases_name) != 0 &&
        !write_file(rime + "/cyime_phrases.txt", files.at(phrases_name))) {
        if (error != nullptr) {
            *error = "无法写入我的短语";
        }
        return false;
    }

    int merged_userdbs = 0;
    if (personal) {
        const std::string data = data_dir();
        g_mkdir_with_parents(data.c_str(), 0700);
        if (!merge_dictionary_states(files, data, error)) {
            return false;
        }
        if (!merge_builtin_states(files, data)) {
            if (error != nullptr) {
                *error = "无法写入内置词库状态";
            }
            return false;
        }

        // 把备份里的 userdb 解到临时目录，再与当前用户词库逐库合并。
        const std::string temp_root =
            cache_dir() + "/restore-userdb-" + std::to_string(getpid());
        remove_tree(temp_root);
        const std::string backup_prefix =
            std::string(kPrefix) + "rime/userdb/";
        std::set<std::string> db_names;
        for (const auto &[name, content] : files) {
            if (name.compare(0, backup_prefix.size(), backup_prefix) != 0) {
                continue;
            }
            const std::string rest = name.substr(backup_prefix.size());
            const std::size_t slash = rest.find('/');
            if (slash == std::string::npos || slash == 0) {
                continue;
            }
            const std::string db = rest.substr(0, slash);
            const std::string relative = rest.substr(slash + 1);
            if (relative.empty() || relative.find('/') != std::string::npos) {
                continue;  // userdb 是 LevelDB 平目录
            }
            db_names.insert(db);
            if (!write_file(temp_root + "/backup/" + db + "/" + relative, content)) {
                remove_tree(temp_root);
                if (error != nullptr) {
                    *error = "无法展开备份里的用户词库：" + db;
                }
                return false;
            }
        }

        for (const auto &db : db_names) {
            const std::string local_db = rime + "/" + db;
            const std::string local_copy = temp_root + "/local/" + db;
            const std::string merged = temp_root + "/merged/" + db;
            if (dir_exists(local_db) && !copy_tree(local_db, local_copy)) {
                remove_tree(temp_root);
                if (error != nullptr) {
                    *error = "无法读取当前用户词库：" + db;
                }
                return false;
            }
            if (!merge_userdb(local_copy, temp_root + "/backup/" + db, merged, error)) {
                remove_tree(temp_root);
                return false;
            }
            g_mkdir_with_parents(rime.c_str(), 0700);
            const std::string staging =
                rime + "/." + db + ".restore-new-" + std::to_string(getpid());
            remove_tree(staging);
            if (!copy_tree(merged, staging)) {
                remove_tree(staging);
                remove_tree(temp_root);
                if (error != nullptr) {
                    *error = "无法准备新的用户词库：" + db;
                }
                return false;
            }
            // 先在旁边把新库完整准备好，才替换旧库；旧库是我们刚才已成功合并
            // 的备份/副本中的一份，替换失败也不会把当前学习记录先删没。
            remove_tree(local_db);
            if (g_rename(staging.c_str(), local_db.c_str()) != 0) {
                if (!copy_tree(staging, local_db)) {
                    remove_tree(staging);
                    remove_tree(temp_root);
                    if (error != nullptr) {
                        *error = "无法写入用户词库：" + db;
                    }
                    return false;
                }
                remove_tree(staging);
            }
            ++merged_userdbs;
        }
        remove_tree(temp_root);
    }

    // 重新同步方案补丁/pack、部署，并让运行中的引擎重开 Rime（它会关闭旧
    // 的 userdb 再打开新的）。配置文件的改动由引擎的 config monitor 重载。
    if (!wordbook::reconcile(error)) {
        return false;
    }
    RimeEngine rime_engine;
    if (!rime_engine.initialize()) {
        if (error != nullptr) {
            *error = "恢复后 Rime 部署失败";
        }
        return false;
    }
    wordbook::write_reload_marker();

    if (result_json != nullptr) {
        nlohmann::json result;
        result["path"] = path;
        result["auto_backup"] = auto_path;
        result["includes_personal"] = personal;
        result["userdbs_merged"] = merged_userdbs;
        *result_json = result.dump();
    }
    return true;
}

}  // namespace backup
