// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

// 自造词角标：判断当前页的候选中，哪些是用户自己学过、而基础词库
// 原本没有的整词（两字以上）。
//
// 内部访问 librime 的 Session/Context/Candidate；实现单独编译，使用 fork
// 源码的头文件（如 lib/rime 的 1.17 ABI），避免影响引擎其它只走公开 API
// 的代码。
namespace learned_marks {

std::vector<bool> marks(std::uintptr_t session_id,
                        const std::string &schema_id,
                        std::size_t offset, std::size_t count);

// Rime 服务重建（--redeploy 后的 reopen）时清掉缓存的逆查词典。
void reset_cache();

}  // namespace learned_marks
