// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>

// 本地备份与恢复（对应设置页「备份与恢复」）。
//
// 备份包是 ZIP：cyime_backup/manifest.json、config.json、rime/cyime_phrases.txt；
// 勾选「包含个人词库与学习数据」时还带 Rime *.userdb、扩展词库状态/文件、
// 内置词库开关状态。不包含剪贴板、模型文件或 WebDAV 连接凭据。
namespace backup {

bool export_backup(const std::string &path, bool personal,
                   std::string *result_json, std::string *error);

// 恢复前自动备份当前状态；配置/我的短语按备份恢复，个人词库、扩展词库、
// 内置词库开关与本机合并。恢复后 reconcile、部署并写热重载标记。
bool restore_backup(const std::string &path, std::string *result_json,
                    std::string *error);

}  // namespace backup
