// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>

// Logging goes to stderr (so `ibus-daemon -v` and journald still see it) and to
// ~/.local/share/cyime-linux/logs/cyime-linux-engine.log. The file is truncated
// once it grows past a small cap so a long-running engine cannot fill the disk.
namespace logging {

std::string log_dir();
std::string log_path();

// Creates the log directory and opens the log file. Safe to call twice.
void init(const char *program);

// Writes one formatted line. Use the `info`/`warn`/`error` helpers below.
void write(const char *level, const char *format, ...)
    __attribute__((format(printf, 2, 3)));

void info(const char *format, ...) __attribute__((format(printf, 1, 2)));
void warn(const char *format, ...) __attribute__((format(printf, 1, 2)));
void error(const char *format, ...) __attribute__((format(printf, 1, 2)));

}  // namespace logging
