#!/usr/bin/env python3
"""把用户 default.yaml 的 schema_list 换成 CyIME 的 10 种正式输入法。

用法：python3 tools/set-cyime-schemes.py [--user-dir DIR]

为什么需要它：CyIME 的 10 种输入法（全拼/小鹤双拼/…/仓颉速成）随包内置，
但用户目录的 default.yaml 是由旧版安装或方案包安装时写下的，里面可能还列着
雾凇 rime_ice、double_pinyin_* 等上游方案。设置面板只提供逐个开关，重置成
CyIME 的基线需要这个脚本。
"""
import argparse
import io
import os
import re

CYIME_SCHEMES = [
    "cyime_pinyin_3",
    "cyime_double_3",
    "cyime_ziranma_3",
    "cyime_znabc_3",
    "cyime_jiajia_3",
    "cyime_shoudao_3",
    "cyime_microsoft_3",
    "cyime_wubi_3",
    "cyime_cangjie_3",
    "cyime_quick_3",
]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--user-dir",
                    default=os.path.expanduser("~/.local/share/cyime-linux/rime"))
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    path = os.path.join(args.user_dir, "default.yaml")
    if not os.path.isfile(path):
        print("找不到 %s" % path)
        return 1

    with io.open(path, encoding="utf-8") as f:
        lines = f.read().splitlines()

    out = []
    i = 0
    replaced = False
    while i < len(lines):
        if re.match(r"^schema_list:\s*$", lines[i]):
            out.append("schema_list:")
            for sid in CYIME_SCHEMES:
                out.append("  - schema: " + sid)
            replaced = True
            i += 1
            # 跳过原来的条目（缩进行）
            while i < len(lines) and (lines[i].startswith(" ") or lines[i].startswith("\t")):
                i += 1
            continue
        out.append(lines[i])
        i += 1

    if not replaced:
        print("文件里没有 schema_list: 块")
        return 1

    text = "\n".join(out) + "\n"
    if args.dry_run:
        print(text[:400])
        return 0

    with io.open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print("已写入 %d 个方案到 %s" % (len(CYIME_SCHEMES), path))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
