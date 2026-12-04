"""从雾凇原有词频表提取全拼滑行的长词短语，不改变各输入方案共用的主词表。"""
import gzip
from itertools import groupby
import struct
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "app/data"
OUTPUT = ROOT / "app/src/main/assets/glide_phrases.bin"


def rows(name):
    with gzip.open(DATA / f"rime_ice_{name}_weights.tsv.gz", "rt", encoding="utf-8") as lines:
        for line in lines:
            text, *code, weight = line.rstrip().split("\t")
            yield text, "".join(code), int(weight)


def main():
    with gzip.open(DATA / "cyime_removed_words.txt.gz", "rt", encoding="utf-8") as lines:
        removed = set(lines.read().splitlines())
    for path in DATA.glob("cyime_removed_*.txt"):
        removed.update(path.read_text("utf-8").splitlines())

    phrases = set()
    readings = {}

    def add(text, code):
        if 3 <= len(text) <= 6 and text not in removed and re.fullmatch("[a-z]{8,36}", code):
            phrases.add(code)

    # 三份表的权重尺度不同。只取有一定频次的短语，保留常用单字和多字读音供无注音词分词。
    for name, floor in [("8105", 0), ("base", 1000), ("ext", 150)]:
        for text, pinyin, weight in rows(name):
            if weight < floor or text in removed:
                continue
            code = pinyin.replace(" ", "")
            if name != "ext" and weight > readings.get(text, (-1, ""))[0]:
                readings[text] = weight, code
            add(text, code)

    # 腾讯表无拼音。优先用雾凇组词读音处理多音字，无法完整标音的短语不收。
    for text, _, weight in rows("tencent"):
        if weight < 130 or not 3 <= len(text) <= 6 or text in removed:
            continue
        start, parts = 0, []
        while start < len(text):
            for end in range(len(text), start, -1):
                match = readings.get(text[start:end])
                if match:
                    parts.append(match[1])
                    start = end
                    break
            else:
                break
        if start == len(text):
            add(text, "".join(parts))
    # 与 GlidePhrases.key 一致，先按起始三键、末键、长度分组，同组按字母序打破平局。
    ordered = sorted(phrases, key=lambda code: (code[:3], code[-1], len(code), code))
    # GPH1 + 分块记录。每块为三键编号（大端 u16）、压缩字节数（大端 u32）、gzip 数据。
    # 避免首次识别长句时解压整张表，同时不依赖 Android 对 .gz 文件名的处理。
    with OUTPUT.open("wb") as out:
        out.write(b"GPH1")
        for prefix, codes in groupby(ordered, key=lambda code: code[:3]):
            index = 0
            for char in prefix:
                index = index * 26 + ord(char) - ord("a")
            data = gzip.compress(("\n".join(codes) + "\n").encode("ascii"), mtime=0, compresslevel=9)
            out.write(struct.pack(">HI", index, len(data)))
            out.write(data)
    print(f"{len(ordered)} codes, {OUTPUT.stat().st_size} bytes")


if __name__ == "__main__":
    main()
