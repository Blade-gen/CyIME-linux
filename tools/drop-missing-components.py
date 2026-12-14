#!/usr/bin/env python3
"""删掉方案里对三个 Windows 专有组件的引用。

`cyime_nine_filter`、`cyime_greek`、`cyime_nine_date` 的源码不在本仓库，只在
Windows 版的 rime.dll 里。方案引用它们时没有任何参数，是纯增量组件，缺失后
Rime 每次部署都会报 `error creating`，但不影响主要功能（实测见
docs/architecture.md）。

这些报错会掩盖真正的问题，所以从 schema 里摘掉。只删「组件引用」那一行，
`cyime_greek_letters` 这类同名开关、以及 `cyime_datetime` 都保持原样。

用法：python3 tools/drop-missing-components.py [--check]
"""
import argparse
import glob
import io
import os
import re
import sys

MISSING = {"cyime_nine_filter", "cyime_greek", "cyime_nine_date"}

# 匹配形如：
#     - cyime_greek
#     - cyime_nine_filter@something
# 以及 filters: [ a, cyime_greek, b ] 这种行内写法里的单个元素。
LIST_LINE = re.compile(r"^(\s*)-\s*([A-Za-z_][A-Za-z0-9_]*)(@[A-Za-z0-9_]+)?\s*$")


def strip_from_inline(text):
    """处理 filters: [ a, cyime_greek, b ] 这种一行写完的列表。"""
    def repl(m):
        head, body, tail = m.group(1), m.group(2), m.group(3)
        items = [x.strip() for x in body.split(",")]
        kept = [x for x in items if x.split("@")[0] not in MISSING]
        if len(kept) == len(items):
            return m.group(0)
        if not kept:
            return ""
        return head + ", ".join(kept) + tail

    return re.sub(r"(filters:\s*\[)([^\]]*)(\])", repl, text)


def process(path, check_only):
    with io.open(path, encoding="utf-8") as f:
        lines = f.read().splitlines(keepends=True)

    out = []
    removed = []
    for line in lines:
        m = LIST_LINE.match(line.rstrip("\n"))
        if m and m.group(2) in MISSING:
            removed.append(m.group(2))
            continue
        out.append(line)

    text = "".join(out)
    before_inline = text
    text = strip_from_inline(text)
    if text != before_inline:
        removed.append("(inline)")

    if not removed:
        return 0

    if not check_only:
        with io.open(path, "w", encoding="utf-8") as f:
            f.write(text)
    print("  %-42s 删除 %s" % (os.path.basename(path), ", ".join(removed)))
    return len(removed)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default="app/src/main/assets/rime_chinese")
    ap.add_argument("--check", action="store_true", help="只报告，不修改")
    args = ap.parse_args()

    files = sorted(glob.glob(os.path.join(args.dir, "*.schema.yaml")))
    if not files:
        print("没找到 schema 文件：%s" % args.dir)
        return 1

    total = 0
    touched = 0
    for path in files:
        n = process(path, args.check)
        if n:
            total += n
            touched += 1

    verb = "将删除" if args.check else "已删除"
    print("\n%s %d 处引用，涉及 %d 个方案文件" % (verb, total, touched))
    return 0


if __name__ == "__main__":
    sys.exit(main())
