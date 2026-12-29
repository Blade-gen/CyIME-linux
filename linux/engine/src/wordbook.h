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

struct ImportedDictionary {
    std::string id;        // local_<sha256 前 24 位>
    std::string name;      // 原文件名（或 SCEL/JSON 里的名称）
    std::string category;  // 本地导入
    int count = 0;
    int skipped = 0;
    std::string sha256;
    bool selected = false; // 面板上勾选（想启用）
    bool applied = false;  // 已写进 pack，当前生效
};

// ~/.local/share/cyime-linux/rime
std::string user_dir();
// 内置词库资产所在目录（安装后 /usr/share/cyime-linux/schemes/cell_dictionaries）
std::string builtin_asset_dir();

std::vector<Phrase> load_phrases();
// 从 JSON 文件读取短语数组并写回 custom_phrase.txt，同时更新方案补丁。
bool save_phrases_json_file(const std::string &path, std::string *error);
// 导入/导出 UTF-8 短语文本：每行 `编码<Tab>短语`。导入合并现有短语，
// 格式有误或超过 1,000 条时不修改现有数据。
bool import_phrases_text_file(const std::string &path,
                              std::string *result_json, std::string *error);
bool export_phrases_text_file(const std::string &path,
                              std::string *result_json, std::string *error);

std::vector<BuiltinDictionary> builtins();
std::vector<std::string> enabled_builtins();
// 从 JSON 文件读取内置词库 id 数组，写状态文件/字典包/方案补丁。
bool save_builtins_json_file(const std::string &path, std::string *error);

// 扩展词库（第 3 阶段）：导入文件、勾选、移除、应用、导出我学到的词。
// 导入文件支持：文本（词 拼音 / 拼音 词）、Rime .dict.yaml、CyIME JSON、
// 搜狗 SCEL、微软拼音 .dctx、Gboard 导出的 zip。
std::vector<ImportedDictionary> imports();
// 已导入词库的规范化 Rime 词表（~/.local/share/cyime-linux/dictionaries/）
std::string imported_file_path(const std::string &id);
bool import_file(const std::string &path, std::string *result_json,
                 std::string *error);
bool select_import(const std::string &id, bool enabled, std::string *error);
bool remove_import(const std::string &id, std::string *error);
// 把 selected 记成 applied（apply_imports 在写完内置词库状态后调用）。
bool mark_imports_applied(std::string *error);
// 把 selected 里的导入词库同步为 applied 并写 pack/补丁（之后由 CLI 部署）。
bool apply_imports(std::string *error);
// 把当前方案（cyime）学到的词导出成 UTF-8 文本：词<TAB>拼音<TAB>次数。
bool export_learned(const std::string &output_path, std::string *result_json,
                    std::string *error);

// 把当前短语/内置词库状态同步到各方案 custom.yaml（受管块）与 pack 文件。
bool reconcile(std::string *error);

// `--dictionary status` 的 JSON。
std::string status_json();

// 部署完成后写一个时间戳标记，让运行中的引擎重载当前方案。
bool write_reload_marker();

}  // namespace wordbook
