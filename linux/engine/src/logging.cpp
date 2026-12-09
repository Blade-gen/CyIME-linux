// SPDX-License-Identifier: GPL-3.0-only

#include "logging.h"

#include <glib.h>
#include <glib/gstdio.h>

#include <cstdarg>
#include <cerrno>
#include <cstdio>
#include <mutex>

namespace {
// Keep the log small: this runs inside the input method, not a service.
constexpr long kMaxLogBytes = 512 * 1024;
constexpr int kKeepLines = 2000;

std::mutex g_mutex;
FILE *g_file = nullptr;
std::string g_program = "cyime-linux";

// Keep the tail rather than dropping the file: the lines just before a crash
// are usually the interesting ones.
std::string read_tail(const std::string &path)
{
    gchar *contents = nullptr;
    gsize length = 0;
    if (!g_file_get_contents(path.c_str(), &contents, &length, nullptr)) {
        return {};
    }
    std::string all(contents, length);
    g_free(contents);

    gsize start = all.size();
    int newlines = 0;
    while (start > 0 && newlines <= kKeepLines) {
        --start;
        if (all[start] == '\n') {
            ++newlines;
        }
    }
    return all.substr(start);
}

void rotate_if_needed()
{
    if (g_file == nullptr) {
        return;
    }
    if (std::ftell(g_file) < kMaxLogBytes) {
        return;
    }

    std::fflush(g_file);
    std::fclose(g_file);
    g_file = nullptr;

    const std::string path = logging::log_path();
    const std::string tail = read_tail(path);

    FILE *fresh = g_fopen(path.c_str(), "w");
    if (fresh == nullptr) {
        return;
    }
    std::fwrite(tail.data(), 1, tail.size(), fresh);
    std::fflush(fresh);
    g_file = fresh;
}
}  // namespace

namespace logging {

std::string log_dir()
{
    return std::string(g_get_user_data_dir()) + "/cyime-linux/logs";
}

std::string log_path()
{
    return log_dir() + "/cyime-linux-engine.log";
}

void init(const char *program)
{
    std::lock_guard<std::mutex> lock(g_mutex);
    if (program != nullptr) {
        g_program = program;
    }
    if (g_file != nullptr) {
        return;
    }
    g_mkdir_with_parents(log_dir().c_str(), 0700);
    g_file = g_fopen(log_path().c_str(), "a");
    if (g_file != nullptr) {
        g_chmod(log_path().c_str(), 0600);
    } else {
        std::fprintf(stderr, "%s: WARN: cannot open %s: %s\n",
                     g_program.c_str(), log_path().c_str(),
                     g_strerror(errno));
    }
}

void write(const char *level, const char *format, ...)
{
    va_list args;
    va_start(args, format);
    gchar *message = g_strdup_vprintf(format, args);
    va_end(args);

    GDateTime *now = g_date_time_new_now_local();
    gchar *stamp = now != nullptr
        ? g_date_time_format(now, "%Y-%m-%d %H:%M:%S")
        : g_strdup("?");
    if (now != nullptr) {
        g_date_time_unref(now);
    }

    std::fprintf(stderr, "%s: %s: %s\n", g_program.c_str(), level, message);

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_file != nullptr) {
        rotate_if_needed();
        if (g_file != nullptr) {
            std::fprintf(g_file, "%s %-5s %s\n", stamp, level, message);
            std::fflush(g_file);
        }
    }

    g_free(stamp);
    g_free(message);
}

void info(const char *format, ...)
{
    va_list args;
    va_start(args, format);
    gchar *message = g_strdup_vprintf(format, args);
    va_end(args);
    write("INFO", "%s", message);
    g_free(message);
}

void warn(const char *format, ...)
{
    va_list args;
    va_start(args, format);
    gchar *message = g_strdup_vprintf(format, args);
    va_end(args);
    write("WARN", "%s", message);
    g_free(message);
}

void error(const char *format, ...)
{
    va_list args;
    va_start(args, format);
    gchar *message = g_strdup_vprintf(format, args);
    va_end(args);
    write("ERROR", "%s", message);
    g_free(message);
}

}  // namespace logging
