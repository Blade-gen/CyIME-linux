// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <string>
#include <vector>

#include "config.h"

// Rime-level punctuation behaviour that cannot be toggled with an option.
//
// `full_shape` is a built-in librime option and is applied through set_option
// (see RimeEngine::apply_config). Paired punctuation ("(" inserting "()" with
// the caret between them) has no option: it is decided by `pair:` entries in the
// punctuator config, which every schema pulls in via
// `__include: default:/punctuator`. So the only way to switch it is to patch the
// user config and redeploy.
namespace punctuation {

// Path of the patch file this module owns. Written as a *.custom.yaml so Rime
// merges it over default.yaml, and so `--enable-schemes` (which rewrites
// default.yaml) cannot clobber it.
std::string patch_path();

// True when the patch file exists and currently turns pairing off.
bool pairing_disabled();

// Writes (or removes) the patch that disables `pair:` for the four paired
// punctuation marks. Returns false with a message on failure.
//
// Rime's default is to pair, which is what the Windows client does when
// 「输入成对符号」is on, so disabling is the only thing this needs to express.
bool set_paired_punctuation(bool enabled, std::string *error);

}  // namespace punctuation
