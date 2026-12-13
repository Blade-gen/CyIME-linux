#!/usr/bin/env python3
"""把 CyIME 的 11 种输入法 × 7 个 page_size 档位全部写进 schema_list。

用法：python3 tools/enable-all-page-sizes.py [--user-dir DIR]

为什么需要它：设置页的「每页候选数」是切档位实现的（cyime_pinyin_3 …
cyime_pinyin_9 是七套独立方案，只差 menu/page_size）。而 Rime 只部署
schema_list 里列出的方案——档位没列进去，build/ 下就不会有它，切过去等于
切到一个空方案，整个输入法打不出字。

把 77 个都启用的副作用是方案菜单变长，但设置面板的「已安装的方案」本来
就按输入法折叠（同 base 只显示一行），所以对用户可见的只有 11 行。
"""
import argparse
import io
import os
import re

BASES = [
    "pinyin", "nine", "double", "ziranma", "znabc", "jiajia",
    "shoudao", "microsoft", "wubi", "cangjie", "quick",
]
SIZES = range(3, 10)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--user-dir",
                    default=os.path.expanduser("~/.local/share/cyime-linux/rime"))
    args = ap.parse_args()

    path = os.path.join(args.user_dir, "default.yaml")
    if not os.path.isfile(path):
        print("找不到 %s" % path)
        return 1

    ids = ["cyime_%s_%d" % (b, s) for b in BASES for s in SIZES]

    with io.open(path, encoding="utf-8") as f:
        lines = f.read().splitlines()

    out = []
    i = 0
    replaced = False
    while i < len(lines):
        if re.match(r"^schema_list:\s*$", lines[i]):
            out.append("schema_list:")
            for sid in ids:
                out.append("  - schema: " + sid)
            replaced = True
            i += 1
            while i < len(lines) and (lines[i].startswith(" ")
                                      or lines[i].startswith("\t")):
                i += 1
            continue
        out.append(lines[i])
        i += 1

    if not replaced:
        print("文件里没有 schema_list: 块")
        return 1

    with io.open(path, "w", encoding="utf-8") as f:
        f.write("\n".join(out) + "\n")
    print("已写入 %d 个档位到 %s" % (len(ids), path))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
