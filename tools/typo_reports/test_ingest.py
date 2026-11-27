"""python -m unittest tools/typo_reports/test_ingest.py（用假数据，不联网）"""
import gzip
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import ingest  # noqa: E402


def report(writer, rid, **kw):
    o = {"format": "cyime-typo-report", "v": 1, "writer": writer, "app": "1.16.0", "id": rid,
         "kind": "retyped", "day": "2026-11-23", "method": "kb/zh_hans/pinyin/qwerty",
         "method_name": "中文 · 全拼 · 26键", "keys": "zhoumoqudapikeqiu",
         "shown": ["周末去大批渴求", "周末去"], "wrong": "周末去大批渴求", "right": "周末去打匹克球",
         "right_from": "retyped", "right_keys": "zhoumoqudapikeqiu"}
    o.update(kw)
    return o


class IngestTest(unittest.TestCase):
    def run_ingest(self, cloud_rows, inbox_rows, eval_lines, guess=None):
        tmp = pathlib.Path(tempfile.mkdtemp())
        for writer, rows in cloud_rows.items():
            d = tmp / "cloud/v1" / writer
            d.mkdir(parents=True)
            with gzip.open(d / "20261123T000000Z-abc.jsonl.gz", "wt", encoding="utf-8") as f:
                f.write("\n".join(json.dumps(r, ensure_ascii=False) for r in rows) + "\n")
        (tmp / "inbox").mkdir()
        (tmp / "inbox/cyime_typo_report_x_20261123.jsonl").write_text(
            "\n".join(json.dumps(r, ensure_ascii=False) for r in inbox_rows) + "\n", encoding="utf-8")
        (tmp / "eval.tsv").write_text("\n".join(eval_lines) + "\n", encoding="utf-8")
        out = tmp / "out"
        if guess:
            out.mkdir()
            (out / "guess.tsv").write_text(guess, encoding="utf-8")
        ingest.main(["--cloud", str(tmp / "cloud"), "--inbox", str(tmp / "inbox"),
                     "--exclude", str(tmp / "eval.tsv"), "--exclude-list", str(tmp / "none.txt"), "--out", str(out)])
        rows = [l.split("\t") for l in (out / "reports.tsv").read_text(encoding="utf-8").splitlines()[1:]]
        return out, [dict(zip(ingest.COLUMNS, r)) for r in rows]

    def test_dedupe_count_writers_and_halves(self):
        # 找两个分在不同半边的编号。
        a = next(w for w in ("%016x" % i for i in range(100)) if ingest.half_of(w) == "train")
        b = next(w for w in ("%016x" % i for i in range(100)) if ingest.half_of(w) == "eval")
        out, rows = self.run_ingest(
            {a: [report(a, "aaaaaaaa")], b: [report(b, "bbbbbbbb")]},
            [report(a, "aaaaaaaa")],  # 云端和分享来的同一条，只算一次
            ["h1\tx\t今天天气不错"])
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["writers"], "2")
        self.assertEqual(rows[0]["half"], "eval")  # 有一个人在评测那一半，整句归评测
        self.assertIn("周末去打匹克球", (out / "eval-kb-zh_hans-pinyin-qwerty.tsv").read_text(encoding="utf-8"))
        self.assertEqual(len((out / "train-candidates.tsv").read_text(encoding="utf-8").splitlines()), 1)

    def test_eval_sentences_never_become_training(self):
        a = next(w for w in ("%016x" % i for i in range(100)) if ingest.half_of(w) == "train")
        out, rows = self.run_ingest(
            {a: [report(a, "aaaaaaaa"),
                 report(a, "cccccccc", keys="lileigedapu", wrong="离了各大普", right="离了个大谱", shown=["离了各大普"])]},
            [], ["h1031\tlilegedapu\t离了个大谱", "h2\tx\t周末去打匹克球真开心"])
        flagged = {r["right"]: r["in_eval"] for r in rows}
        self.assertEqual(flagged["离了个大谱"], "yes")  # 和评测句子完全一样
        train = (out / "train-candidates.tsv").read_text(encoding="utf-8")
        self.assertNotIn("周末去打匹克球", train)  # 被评测句子包含（6 字以上）
        self.assertEqual(rows[[r["right"] for r in rows].index("周末去打匹克球")]["in_eval"], "yes")

    def test_exact_short_eval_sentence_is_excluded(self):
        a = next(w for w in ("%016x" % i for i in range(100)) if ingest.half_of(w) == "train")
        out, rows = self.run_ingest(
            {a: [report(a, "cccccccc", keys="haibietile", wrong="还别提了", right="害别提了", shown=["还别提了"])]},
            [], ["h5124\thaibietile\t害别提了"])
        self.assertEqual(rows[0]["in_eval"], "yes")
        self.assertEqual(len((out / "train-candidates.tsv").read_text(encoding="utf-8").splitlines()), 1)

    def test_guess_only_for_eval_never_training(self):
        a = next(w for w in ("%016x" % i for i in range(100)) if ingest.half_of(w) == "train")
        stuck = report(a, "dddddddd", kind="stuck", keys="zheguabaoshuma", wrong="这瓜包数码",
                       right="", right_from="none", right_keys="", shown=["这瓜包数码", "遮盖好数码"])
        out, rows = self.run_ingest({a: [stuck]}, [], ["x\ty\t别的句子都不一样"])
        self.assertIn("这瓜包数码", (out / "guess-needed.tsv").read_text(encoding="utf-8"))
        out, rows = self.run_ingest({a: [stuck]}, [], ["x\ty\t别的句子都不一样"], guess="dddddddd\t这瓜保熟吗\tclaude\n")
        self.assertEqual(rows[0]["right"], "这瓜保熟吗")
        self.assertTrue(rows[0]["right_from"].startswith("guess"))
        self.assertEqual(len((out / "train-candidates.tsv").read_text(encoding="utf-8").splitlines()), 1)

    def test_empty_exclusion_table_refuses(self):
        with self.assertRaises(SystemExit):
            self.run_ingest({}, [], [""])


if __name__ == "__main__":
    unittest.main()
