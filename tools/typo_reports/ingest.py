#!/usr/bin/env python3
"""整理用户上传的「打错的句子」，排除评测集，分出评测用和可以考虑训练的。

输入（都只读）：
  --cloud   sync_contrib.py 拉下来的 D:/CyIME-Data/dict_contrib/cloud/typo/（v1/<编号>/*.jsonl.gz）
  --inbox   分享来的 cyime_typo_report_*.jsonl 所在目录（可多个，如 下载、QQ 接收）
  --exclude 评测排除表：所有评测集文件（tsv/jsonl/txt 都行，可多个）。里面出现过的句子，
            用户报上来的对句、错句和它一样或互相包含（6 个汉字以上）就不进训练候选。
  --guess   电脑上猜过的「想打的」（guess.tsv：id<TAB>猜的句子<TAB>谁猜的），没有就不读
输出（--out，默认 D:/CyIME-Data/typo_reports/）：
  reports.tsv       全部，去重后一行一条，带几个人报过、在不在评测集、分在哪一半
  eval-<方式>.tsv    评测用：按报告人分出的一半（编号哈希单数），想打的是用户确认过的；格式同 strict-eval
                    （编号<TAB>按键<TAB>想打的<TAB>当时首选）
  train-candidates.tsv 另一半里用户确认过对句、又不在评测排除表里的。只是候选：进训练前还要过人名和隐私，
                    由训练线程决定用不用。猜的句子永远不进这里。
  guess-needed.tsv  只有错句的（打不出来、没写想打的），交给语言模型猜（见 README）
  summary.md        几种、哪种输入方式、对的句子本来在不在候选里（排序问题还是按错键）、最常报的
用法：python tools/typo_reports/ingest.py [--exclude <评测集...>] [--cloud ...] [--inbox ...] [--out ...]
     评测集清单默认读 D:/CyIME-Data/typo_reports/exclude-list.txt（一行一个路径）；sync_contrib.py 每次同步后自动跑。
"""
import argparse
import collections
import gzip
import hashlib
import json
import pathlib
import re
import sys

DATA = pathlib.Path("D:/CyIME-Data")
HAN = re.compile(r"[\u3400-\u9fff\U00020000-\U0003ffff]")
HAN_RUN = re.compile(r"[\u3400-\u9fff\U00020000-\U0003ffff]{4,}")
KINDS = {"stuck": "打不出来", "retyped": "删了重打", "picked": "首选不对"}
CONFIRMED = {"retyped", "picked", "chosen", "typed"}
COLUMNS = ["id", "kind", "method", "method_name", "keys", "wrong", "right", "right_from", "right_keys",
           "first", "writers", "reports", "in_eval", "half", "app", "day"]


def norm(text: str) -> str:
    """只留汉字和字母数字，比较用。"""
    return "".join(ch for ch in text if ch.isalnum())


def read_lines(path: pathlib.Path):
    opener = gzip.open if path.suffix == ".gz" else open
    with opener(path, "rt", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                yield line


def load_reports(cloud, inboxes):
    files = []
    if cloud and cloud.is_dir():
        files += sorted(p for p in cloud.rglob("*.jsonl.gz") if p.parent.parent.name == "v1")
    for d in inboxes:
        if d.is_dir():
            files += sorted(d.rglob("cyime_typo_report_*.jsonl"))
    rows, bad = {}, 0
    for f in files:
        try:
            for line in read_lines(f):
                o = json.loads(line)
                if o.get("format") != "cyime-typo-report" or str(o.get("v")) != "1" or o.get("kind") not in KINDS:
                    bad += 1
                    continue
                if not o.get("wrong") or not o.get("writer") or not o.get("id"):
                    bad += 1
                    continue
                rows[(o["writer"], o["id"])] = o
        except (OSError, ValueError, EOFError):
            bad += 1
    return list(rows.values()), bad, len(files)


def load_eval(paths):
    """评测排除表：每个文件里每一段 4 个汉字以上的连续汉字都算评测句子（宁多不少）。"""
    sentences = set()
    for p in paths:
        for path in ([p] if p.is_file() else sorted(x for x in p.rglob("*") if x.is_file())):
            try:
                for line in read_lines(path):
                    sentences.update(HAN_RUN.findall(line))
            except (OSError, UnicodeDecodeError, EOFError):
                print(f"读不了评测文件：{path}", file=sys.stderr)
    return sentences


def in_eval(text: str, sentences: set, long_ones: list) -> bool:
    t = "".join(HAN.findall(text))
    if len(t) < 4:
        return False
    if t in sentences:
        return True
    if len(t) >= 6:
        return any(t in s or (len(s) >= 6 and s in t) for s in long_ones)
    return False


def half_of(writer: str) -> str:
    """按报告人分两半：同一个人报的都在同一半，评测那一半的人训练时一句都没见过。"""
    return "eval" if int(hashlib.sha1(writer.encode()).hexdigest()[-1], 16) % 2 else "train"


def method_file(method: str) -> str:
    return re.sub(r"[^\w-]+", "-", method).strip("-") or "unknown"


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--cloud", type=pathlib.Path, default=DATA / "dict_contrib/cloud/typo")
    ap.add_argument("--inbox", type=pathlib.Path, nargs="*", default=[DATA / "typo_reports/inbox", pathlib.Path.home() / "Downloads"])
    ap.add_argument("--exclude", type=pathlib.Path, nargs="*", default=[], help="评测排除表：所有评测集文件或目录")
    ap.add_argument("--exclude-list", type=pathlib.Path, default=DATA / "typo_reports/exclude-list.txt",
                    help="排除表清单：一行一个评测集文件或目录（# 开头是注释），和 --exclude 合在一起")
    ap.add_argument("--guess", type=pathlib.Path, help="猜的想打的句子 guess.tsv（默认读 <out>/guess.tsv）")
    ap.add_argument("--out", type=pathlib.Path, default=DATA / "typo_reports")
    args = ap.parse_args(argv)

    raw, bad, nfiles = load_reports(args.cloud, args.inbox)
    excludes = list(args.exclude)
    if args.exclude_list.is_file():
        excludes += [pathlib.Path(l.strip()) for l in args.exclude_list.read_text(encoding="utf-8").splitlines()
                     if l.strip() and not l.lstrip().startswith("#")]
    missing = [p for p in excludes if not p.exists()]
    if missing:
        raise SystemExit("评测排除表里这些文件找不到：" + "，".join(map(str, missing)))
    sentences = load_eval(excludes)
    if not sentences:
        raise SystemExit("评测排除表是空的：没有排除表不出训练候选")
    long_ones = [s for s in sentences if len(s) >= 6]

    # 同一句（同方式、同按键、同错句、同对句）合成一行，数几个人报过。
    groups = collections.OrderedDict()
    for o in sorted(raw, key=lambda o: (o.get("day", ""), o["id"])):
        key = (o.get("method", ""), o.get("keys", ""), norm(o["wrong"]), norm(o.get("right", "")))
        groups.setdefault(key, []).append(o)

    guess_path = args.guess or args.out / "guess.tsv"
    guesses = {}
    if guess_path.is_file():
        for line in guess_path.read_text(encoding="utf-8").splitlines():
            cols = line.split("\t")
            if len(cols) >= 2 and cols[0] and not cols[0].startswith("#") and cols[1].strip():
                guesses[cols[0]] = (cols[1].strip(), cols[2].strip() if len(cols) > 2 else "")

    rows = []
    for key, items in groups.items():
        first = items[0]
        writers = sorted({o["writer"] for o in items})
        right = first.get("right", "")
        right_from = first.get("right_from", "none")
        gid = first["id"]
        if not right and gid in guesses:
            right, right_from = guesses[gid][0], "guess:" + (guesses[gid][1] or "?")
        rows.append({
            "id": gid, "kind": first["kind"], "method": first.get("method", ""),
            "method_name": first.get("method_name", ""), "keys": first.get("keys", ""),
            "wrong": first["wrong"], "right": right, "right_from": right_from,
            "right_keys": first.get("right_keys", ""), "first": (first.get("shown") or [""])[0],
            "writers": len(writers), "reports": len(items),
            "in_eval": "yes" if in_eval(first["wrong"], sentences, long_ones) or in_eval(right, sentences, long_ones) else "",
            # 好几个人报的同一句：只要有一个人在评测那一半，整句就归评测，免得同一句两边都有。
            "half": "eval" if any(half_of(w) == "eval" for w in writers) else "train",
            "app": first.get("app", ""), "day": first.get("day", ""),
        })

    out = args.out
    out.mkdir(parents=True, exist_ok=True)

    def write_tsv(name, header, lines):
        with (out / name).open("w", encoding="utf-8", newline="\n") as f:
            f.write("# " + "\t".join(header) + "\n")
            for cols in lines:
                f.write("\t".join(str(c).replace("\t", " ").replace("\n", " ") for c in cols) + "\n")

    write_tsv("reports.tsv", COLUMNS, ([r[c] for c in COLUMNS] for r in rows))

    confirmed = [r for r in rows if r["right"] and r["right_from"] in CONFIRMED]
    by_method = collections.defaultdict(list)
    for r in confirmed:
        if r["half"] == "eval" and r["keys"]:
            by_method[r["method"]].append(r)
    for old in out.glob("eval-*.tsv"):
        old.unlink()
    for method, rs in by_method.items():
        write_tsv(f"eval-{method_file(method)}.tsv", ["id", "keys", "want", "first_then"],
                  ([f"u{r['id']}", r["keys"], r["right"], r["first"]] for r in rs))
    train = [r for r in confirmed if r["half"] == "train" and not r["in_eval"]]
    write_tsv("train-candidates.tsv", ["id", "method", "keys", "right", "wrong", "writers"],
              ([r["id"], r["method"], r["keys"], r["right"], r["wrong"], r["writers"]] for r in train))
    need = [r for r in rows if not r["right"]]
    write_tsv("guess-needed.tsv", ["id", "method_name", "keys", "wrong", "shown"],
              ([r["id"], r["method_name"], r["keys"], r["wrong"],
                " / ".join(next(o for o in raw if o["id"] == r["id"]).get("shown") or [])] for r in need))

    # 对的句子本来在不在候选里：重打时按键一样（或在候选栏选出来的）= 排序问题；按键不一样 = 拼错、按错键。
    def cause(r):
        if r["kind"] == "picked" or r["right_from"] in ("picked", "chosen"):
            return "对的在候选里，没排第一"
        if r["right_keys"] and r["right_keys"] == r["keys"]:
            return "对的在候选里，没排第一"
        if r["right_keys"]:
            return "重打时按键不一样（拼错、按错键）"
        return "说不清（分几次打的或没写对句）"

    kinds = collections.Counter(KINDS[r["kind"]] for r in rows)
    methods = collections.Counter(r["method_name"] or r["method"] for r in rows)
    causes = collections.Counter(cause(r) for r in rows if r["right"])
    top = sorted((r for r in rows if r["writers"] > 1), key=lambda r: -r["writers"])[:20]
    lines = [
        "# 打错的句子：整理结果", "",
        f"- 读了 {nfiles} 份文件，{len(raw)} 条，去重后 {len(rows)} 句；格式不对跳过 {bad} 份/行",
        f"- 报告人 {len({o['writer'] for o in raw})} 个；评测排除表 {len(sentences)} 句",
        f"- 有对句的 {len(confirmed)} 句（猜的另算 {sum(1 for r in rows if r['right_from'].startswith('guess'))} 句）；"
        f"评测一半 {sum(1 for r in confirmed if r['half'] == 'eval')} 句，训练候选 {len(train)} 句，"
        f"因为在评测集里去掉 {sum(1 for r in confirmed if r['half'] == 'train' and r['in_eval'])} 句",
        f"- 只有错句、等猜的 {len(need)} 句", "",
        "## 哪几种", *[f"- {k}：{v}" for k, v in kinds.most_common()], "",
        "## 哪种输入方式", *[f"- {k}：{v}" for k, v in methods.most_common()], "",
        "## 错在哪（有对句的）", *[f"- {k}：{v}" for k, v in causes.most_common()], "",
        "## 好几个人都报的", *[f"- {r['writers']} 人：{r['wrong']} → {r['right'] or '（没写）'}" for r in top],
    ]
    (out / "summary.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    print("\n".join(lines[:7]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
