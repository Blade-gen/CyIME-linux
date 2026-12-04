"""How often each English word of rime-ice's en_dicts is written inside Chinese text, on the Chinese dictionary's scale.

Writes app/data/cyime_english_chat_ml.tsv (2026-12-04, 他：「应该区分常用中英文 比如 bug 都在 不过 前面 这种就不合理
但是 ok 这种中文也常用的应该在前面」「中英混输就应该控制那些不常用的词 就不能打出来」).

Source: the full word model of the public 1.15.109 full APK (assets t9_ngram.lm, v10d). Its training text counted an
English token only where it stood next to Chinese (prepare_data.py english_matcher), so a word's unigram ML there is
how often Chinese writers use it, not how common it is in English: bug is common, appointment is not.

A word's spellings are counted together (ok, OK, Ok; email, Email, EMAIL): every spelling the dictionaries list plus
the lowercase, uppercase and capitalised forms, each model word once. Output: lowercase word, ln of the summed unigram
probability. Words the model never saw are left out.

zh_scale: median of ln(rime-ice base.dict weight) − ML over the base.dict words whose ML is above −14 (22.74 for v10d);
exp(ML + zh_scale) is then a weight on the Chinese dictionary's scale, comparable with base.dict and with
data/cyime_mixed_word_counts.tsv.

Usage: uv run python tools/ime_lab/english_chat_ml.py MODEL EN_DICT... > app/data/cyime_english_chat_ml.tsv
"""
import math
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "ngram"))
from ngram_query import Model  # noqa: E402

ZH_SCALE = 22.74
WORD = re.compile(r"[A-Za-z][A-Za-z']*")


def spellings(paths):
    found = {}
    for path in paths:
        body = False
        for line in open(path, encoding="utf-8"):
            if line.strip() == "...":
                body = True
                continue
            if not body or line.startswith("#"):
                continue
            word = line.split("\t")[0].strip()
            if WORD.fullmatch(word):
                found.setdefault(word.lower(), set()).add(word)
    return found


def main():
    model = Model(sys.argv[1])
    rows = []
    for key, forms in spellings(sys.argv[2:]).items():
        ids = set()
        for form in forms | {key, key.upper(), key.capitalize()}:
            ident = model.id(form)
            if ident is not None:
                ids.add(ident)
        if ids:
            rows.append((math.log(sum(math.exp(model.ml(i)) for i in ids)), key))
    rows.sort(key=lambda r: (-r[0], r[1]))
    print("# 雾凇 en_dicts 的英文词在中文里出现得多不多：公开 1.15.109 完整包词模型 v10d 的一元 ML（英文只在挨着中文时计数），")
    print("# 同一个词各种大小写合计。列：小写词、ln P。权重 = exp(ML + zh_scale)，和雾凇中文词同一把尺子。")
    print("# 生成：tools/ime_lab/english_chat_ml.py")
    print(f"#! zh_scale\t{ZH_SCALE}")
    for ml, key in rows:
        print(f"{key}\t{ml:.2f}")


if __name__ == "__main__":
    main()
