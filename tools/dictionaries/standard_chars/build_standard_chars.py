"""生成《通用规范汉字表》（2013）8105 字和每个字的规范读音：app/data/cyime_standard_chars.tsv。

    uv run python tools/dictionaries/standard_chars/build_standard_chars.py

缺字门禁（构建时 tasks-chinese.gradle.kts、tasks-char-coverage.gradle.kts）以这张表为准：表里每个字、每个读音
都要在主路径（不开生僻字开关）能打出，笔画、仓颉、速成、手写也都要有这个字。

数据：mozillazg/pinyin-data（MIT，固定在下面的版本）
- kMandarin_8105.txt：通用规范汉字表 8105 字（字表本身以它为准，另和 shengdoushi/common-standard-chinese-characters-table
  一级 3500、二级 3000、三级 1605 核对过，完全一致）
- kTGHZ2013.txt：Unihan kTGHZ2013，《通用规范汉字字典》（2013）的读音，8105 字每个字都有
读音去掉声调，ü 写 v（女 nv、略 lve，与雾凇拼音一致）。每行「字<TAB>读音 读音…」，按 Unicode 码位排序。
"""
import pathlib
import re
import unicodedata
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[3]
OUT = ROOT / "app/data/cyime_standard_chars.tsv"
REVISION = "9d05c9e29cb6a7e5c79f2f5279f5c1014246a19a"
SOURCE = f"https://raw.githubusercontent.com/mozillazg/pinyin-data/{REVISION}/"
LINE = re.compile(r"^U\+([0-9A-F]+): ([^#]+)#")


def fetch(name: str) -> str:
    with urllib.request.urlopen(SOURCE + name, timeout=60) as response:
        return response.read().decode("utf-8")


def toneless(reading: str) -> str:
    decomposed = unicodedata.normalize("NFD", reading.strip())
    kept = "".join(c for c in decomposed if not unicodedata.combining(c) or c == "̈")
    plain = unicodedata.normalize("NFC", kept).replace("ü", "v")
    if not re.fullmatch(r"[a-z]+", plain):
        raise ValueError(f"unexpected reading {reading!r}")
    return plain


def parse(text: str) -> dict[str, list[str]]:
    table = {}
    for line in text.splitlines():
        m = LINE.match(line)
        if m:
            readings = []
            for r in m.group(2).split(","):
                plain = toneless(r)
                if plain not in readings:
                    readings.append(plain)
            table[chr(int(m.group(1), 16))] = readings
    return table


def main() -> None:
    standard = parse(fetch("kMandarin_8105.txt"))
    readings = parse(fetch("kTGHZ2013.txt"))
    assert len(standard) == 8105, len(standard)
    missing = set(standard) - set(readings)
    assert not missing, "".join(sorted(missing))
    rows = [f"{c}\t{' '.join(readings[c])}" for c in sorted(standard)]
    header = (
        "# 通用规范汉字表（2013）8105 字和《通用规范汉字字典》读音（无调，ü 写 v）。\n"
        "# 由 tools/dictionaries/standard_chars/build_standard_chars.py 生成，不要手改。\n"
        f"# 来源：mozillazg/pinyin-data {REVISION}（MIT）kMandarin_8105.txt、kTGHZ2013.txt（Unihan，Unicode License）。\n"
    )
    OUT.write_text(header + "\n".join(rows) + "\n", encoding="utf-8")
    print(f"{OUT.relative_to(ROOT)}: {len(rows)} 字，{sum(len(readings[c]) for c in standard)} 个读音")


if __name__ == "__main__":
    main()
