"""Mine word transitions from shipped labels and their occurrences in public product text.

Run with Python 3.10+ from any directory. No device data, user fixes, evaluation
targets, model downloads or third-party segmenter. Keep the table under review.
"""
import argparse
from collections import Counter, defaultdict
import gzip
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "app/data"
ASSETS = ROOT / "app/src/main/assets"
OUTPUT = ASSETS / "rime_chinese/cyime_word_pairs.tsv"
KEYS = str.maketrans("abcdefghijklmnopqrstuvwxyz", "22233344455566677778889999")
TERM = re.compile("[一-鿿]{4,8}")


def corpus():
    labels = {line.split("\t")[0].strip() for line in
              (ASSETS / "i18n/en.tsv").read_text(encoding="utf8").splitlines() if "\t" in line}
    labels.update("".join(item.itertext()).strip() for item in
                  ET.parse(ASSETS.parent / "res/values/strings.xml").findall("string"))
    lines = set()
    for path in [ROOT / "README.md", *(ROOT / "docs").glob("1.*.md")]:
        lines.update(line.strip() for line in path.read_text(encoding="utf8").splitlines())
    # UI text alone can repeat partial error messages. Require corroboration
    # outside localization strings before a label can change ranking.
    public = "\n".join(lines)
    return {word for word in labels if TERM.fullmatch(word) and word in public}, lines | labels


def readings(parts):
    result = defaultdict(set)
    for name in ("base", "ext"):
        with gzip.open(DATA / f"rime_ice_{name}_weights.tsv.gz", "rt", encoding="utf8") as f:
            for line in f:
                word, _, tail = line.partition("\t")
                if word in parts:
                    reading = tail.split("\t")[0].replace(" ", "")
                    if re.fullmatch("[a-z]+", reading):
                        result[word].add(reading)
    return {word: next(iter(codes)) for word, codes in result.items() if len(codes) == 1}


def extract(labels, lines):
    # Only a unique two-word split. A subtitle or sentence fragment is not a label.
    splits = {w: [(w[:i], w[i:]) for i in range(2, min(len(w) - 1, 5)) if len(w) - i <= 4] for w in labels}
    words = {v for pairs in splits.values() for pair in pairs for v in pair}
    spelling = readings(words)
    counts = Counter()
    for line in lines:
        # One observation per distinct source line, including for the denominator.
        counts.update({s[i:i+n] for s in re.findall("[一-鿿]+", line)
                       for n in range(2, min(8, len(s)) + 1) for i in range(len(s) - n + 1)
                       if s[i:i+n] in words or s[i:i+n] in labels})
    for term, pairs in sorted(splits.items()):
        valid = [(a, b) for a, b in pairs if a in spelling and b in spelling]
        if len(valid) == 1:
            a, b = valid[0]
            if counts[term] >= 2 and min(counts[a], counts[b]) > counts[term]:
                yield a, b, counts[term], counts[a], (spelling[a] + spelling[b]).translate(KEYS)


def generate():
    pairs = sorted(extract(*corpus()))
    return "# cyime-word-pairs-v1  left / right / joint lines / prefix lines / full T9 digits\n" + "".join(
        "\t".join(map(str, row)) + "\n" for row in pairs)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    data = generate()
    if args.check:
        if OUTPUT.read_text(encoding="utf8") != data:
            raise SystemExit("Regenerate the word-pair table and review changes")
    else:
        OUTPUT.write_text(data, encoding="utf8", newline="\n")
    print(len(data.splitlines()) - 1, "word pairs")
