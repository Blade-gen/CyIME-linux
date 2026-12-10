// SPDX-License-Identifier: GPL-3.0-only

#include "punctuation.h"

#include "logging.h"

#include <glib.h>
#include <glib/gstdio.h>

#include <fstream>
#include <sstream>

namespace {

// Rime only defines `pair:` for the two quote marks — brackets are plain string
// mappings (`'(' : （`), so there is nothing to unpair there. Patching the quotes
// is therefore the whole of 「输入成对符号」on the Rime side.
//
// The patch has to replace the whole `full_shape` / `half_shape` node with a
// nested block. A slashed path (`punctuator/full_shape/'"'`) does NOT reach the
// table that rime_ice pulls in via `__include: default:/punctuator` — verified by
// deploying both forms and checking whether `pair:` survived in build/*.schema.yaml.
const char *kPatchBody = R"YAML(# Written by CyIME-linux; do not edit by hand.
#
# Turns off Rime's paired punctuation (typing ' inserting ‘’ with the caret in
# the middle). Rime defines `pair:` for the two quote marks in default.yaml, and
# every schema inherits that table via `__include: default:/punctuator`, so
# patching it here covers all schemes at once.
#
# Deleting this file restores the default (pairing on).
patch:
  punctuator:
    full_shape:
      '''':
        commit: '‘'
      '"':
        commit: '“'
    half_shape:
      '''':
        commit: '‘'
      '"':
        commit: '“'
)YAML";

}  // namespace

std::string punctuation::patch_path()
{
    return std::string(g_get_user_data_dir()) +
           "/cyime-linux/rime/default.custom.yaml";
}

bool punctuation::pairing_disabled()
{
    return g_file_test(patch_path().c_str(), G_FILE_TEST_IS_REGULAR);
}

bool punctuation::set_paired_punctuation(bool enabled, std::string *error)
{
    const std::string path = patch_path();
    if (enabled) {
        // Pairing is Rime's own default, so "enabled" just means "no patch".
        if (g_file_test(path.c_str(), G_FILE_TEST_EXISTS)) {
            if (g_unlink(path.c_str()) != 0) {
                if (error != nullptr) {
                    *error = "无法删除 " + path;
                }
                return false;
            }
            logging::info("paired punctuation re-enabled (removed patch)");
        }
        return true;
    }

    const std::string dir = std::string(g_get_user_data_dir()) + "/cyime-linux/rime";
    g_mkdir_with_parents(dir.c_str(), 0700);

    const std::string temporary = path + ".tmp";
    {
        std::ofstream out(temporary, std::ios::trunc);
        if (!out) {
            if (error != nullptr) {
                *error = "无法写入 " + temporary;
            }
            return false;
        }
        out << kPatchBody;
        out.close();
        if (!out) {
            g_unlink(temporary.c_str());
            if (error != nullptr) {
                *error = "写入 " + temporary + " 失败";
            }
            return false;
        }
    }
    if (g_rename(temporary.c_str(), path.c_str()) != 0) {
        g_unlink(temporary.c_str());
        if (error != nullptr) {
            *error = "无法替换 " + path;
        }
        return false;
    }
    logging::info("paired punctuation disabled (wrote %s)", path.c_str());
    return true;
}
