// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>
#include <vector>

// 词库管理：自定义短语（custom_phrase.txt）与内置词库（cell_dictionaries）。
//
// 面板通过 `--dictionary status|set-phrases|set-builtins` 调这里；文件写入与
// 方案补丁都在这个模块里统一处理，面板不直接解析 Rime 配置。
namespace wordbook {

struct Phrase {
    std::string word;
    std::string code;
    bool has_weight = false;
    int weight = 0;
};

struct BuiltinDictionary {
    std::string id;       // builtin_dota2
    std::string name;     // Dota2
    std::string category; // 电子游戏
    int words = 0;
    bool enabled = false;
};

// ~/.local/share/cyime-linux/rime
std::string user_dir();
// 内置词库资产所在目录（安装后 /usr/share/cyime-linux/schemes/cell_dictionaries）
std::string builtin_asset_dir();

std::vector<Phrase> load_phrases();
// 从 JSON 文件读取短语数组并写回 custom_phrase.txt，同时更新方案补丁。
bool save_phrases_json_file(const std::string &path, std::string *error);

std::vector<BuiltinDictionary> builtins();
std::vector<std::string> enabled_builtins();
// 从 JSON 文件读取内置词库 id 数组，写状态文件/字典包/方案补丁。
bool save_builtins_json_file(const std::string &path, std::string *error);

// 把当前短语/内置词库状态同步到各方案 custom.yaml（受管块）与 pack 文件。
bool reconcile(std::string *error);

// `--dictionary status` 的 JSON。
std::string status_json();

// 部署完成后写一个时间戳标记，让运行中的引擎重载当前方案。
bool write_reload_marker();

}  // namespace wordbook
