#!/usr/bin/env python3
"""检查 rime_chinese 目录里的字典/方案依赖是否齐全。

用法：python3 tools/check-rime-deps.py
在 app/src/main/assets/rime_chinese 下运行。
"""
import os
import re
import sys

# 从仓库根目录运行：定位 app/src/main/assets/rime_chinese
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..", "app", "src", "main", "assets", "rime_chinese")
ROOT = os.path.normpath(ROOT)
if not os.path.isdir(ROOT):
    # 也允许在 rime_chinese 目录里直接跑
    if os.path.isdir(os.path.join(os.getcwd(), "wanxiang")):
        ROOT = os.getcwd()
    else:
        print("找不到 rime_chinese 目录: %s" % ROOT, file=sys.stderr)
        sys.exit(1)

os.chdir(ROOT)

def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read().splitlines()

# 1. 收集所有 .dict.yaml 提供的表名（文件名去掉 .dict.yaml）
provided = set()
for name in os.listdir("."):
    if name.endswith(".dict.yaml"):
        provided.add(name[: -len(".dict.yaml")])
for name in os.listdir("wanxiang"):
    if name.endswith(".dict.yaml"):
        provided.add("wanxiang/" + name[: -len(".dict.yaml")])

# 2. 检查每个 dict 的 import_tables
missing_imports = []
for name in sorted(os.listdir(".")):
    if not name.endswith(".dict.yaml"):
        continue
    in_tables = False
    for line in read(name):
        if re.match(r"^import_tables:", line):
            in_tables = True
            continue
        if in_tables:
            m = re.match(r"^\s+-\s*(\S+)", line)
            if m:
                t = m.group(1)
                if t not in provided:
                    missing_imports.append((name, t))
            elif not re.match(r"^\s+-", line):
                in_tables = False

# 3. 检查方案的 dictionary 与 dependencies
missing_dicts = []
missing_deps = []
for name in sorted(os.listdir(".")):
    if not name.endswith(".schema.yaml"):
        continue
    in_deps = False
    for line in read(name):
        m = re.match(r"^\s*dictionary:\s*(\S+)", line)
        if m and m.group(1) not in provided:
            missing_dicts.append((name, m.group(1)))
        if re.match(r"^  dependencies:", line):
            in_deps = True
            continue
        if in_deps:
            m = re.match(r"^\s+-\s*(\S+)", line)
            if m:
                dep = m.group(1)
                if not os.path.exists(dep + ".schema.yaml"):
                    missing_deps.append((name, dep))
            elif not re.match(r"^\s+-", line):
                in_deps = False

def report(title, items):
    if not items:
        print("  %-24s OK" % title)
        return 0
    print("  %-24s 缺失 %d 项" % (title, len(items)))
    for a, b in items[:20]:
        print("      %s -> %s" % (a, b))
    return len(items)

# CyIME 的正式方案是 cyime_*_<digit>.schema.yaml（11 种输入法 × 7 档位）。
# 其余 *.schema.yaml 是更早的零散方案（t9_pinyin、stroke、pinyin_14jian 等），
# 它们依赖雾凇方案包（rime_ice）提供的字典与方案，不在本轮「方案对齐」范围内。
# 两类分开报，避免把旧方案的遗留依赖当成新方案的缺陷。
CORE = re.compile(r"^cyime_[a-z]+_[0-9]\.schema\.yaml$")
AUX = re.compile(r"^cyime_(abbrev|en_exact|english|mixed|t9_english)\.schema\.yaml$")

def is_core(name):
    return bool(CORE.match(name) or AUX.match(name))

def split(items):
    core = [x for x in items if is_core(x[0])]
    other = [x for x in items if not is_core(x[0])]
    return core, other

print("提供 %d 个表 / %d 个方案" % (
    len(provided),
    len([n for n in os.listdir(".") if n.endswith(".schema.yaml")])))

bad = 0
for title, items in (("dictionary", missing_dicts), ("dependencies", missing_deps)):
    core, other = split(items)
    bad += report(title + " (CyIME 方案)", core)
    if other:
        print("  %-24s 缺失 %d 项（旧零散方案，依赖雾凇包，不计入）"
              % (title + " (旧方案)", len(other)))
bad += report("import_tables", missing_imports)
sys.exit(1 if bad else 0)
