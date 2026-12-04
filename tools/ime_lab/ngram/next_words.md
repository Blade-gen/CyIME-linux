# 初始词库与中文上屏联想

## 两种输入分开验

九键还在组合时，完整按键决定候选范围。手选读音后，已选段只允许该读音，未选段照常解码。上屏之后，另测已经提交的整词能否预测下一整词。两个任务分开报分。测试初始表现时禁用个性化，不能用选中几次后的结果代替。

## 重建公开词对表

输入为 LCCC-base 的分词训练与验证文件，每行一个片段、空格分词。使用已有分词，不混入私人语料。工作目录用新的实验目录，保留原始文件。以下命令从仓库根目录运行，`DATA` 指向语料目录，`RUN` 为已创建的空实验目录。需要 C++17、zlib 和 Python 3。

```sh
set -eu
: "${DATA:?}" "${RUN:?}"
export TMPDIR="$RUN"
g++ -std=c++17 -O2 tools/ime_lab/ngram/next_words.cc -l:libz.so.1 -o "$RUN/next_words"
"$RUN/next_words" "$DATA/train.seg.txt.gz" "$DATA/valid.seg.txt.gz" "$RUN/out"
python3 - "$RUN/out" <<'PY'
import gzip, hashlib, json, pathlib, shutil, sys
out = pathlib.Path(sys.argv[1])
assets = pathlib.Path("app/src/main/assets/association")
meta = json.loads((assets / "lccc-words-v1.manifest.json").read_text("utf8"))
assert json.loads((out / "counts.json").read_text("utf8")) == meta["counts"]
dest = out / "words.gz"
with (out / "words.tsv").open("rb") as src, dest.open("xb") as raw:
    with gzip.GzipFile(filename="", mode="wb", compresslevel=9, fileobj=raw, mtime=0) as z:
        shutil.copyfileobj(src, z)
assert gzip.decompress((assets / "lccc-words-v1.gz").read_bytes()) == (out / "words.tsv").read_bytes()
print(hashlib.sha256(dest.read_bytes()).hexdigest(), meta["sha256"])
PY
python3 tools/dictionaries/domain_pairs.py --check
```

压缩库版本可能影响 gzip 字节。先比解压后的完整内容，再核对压缩文件哈希。本轮两者都相同。产品术语由最后一条命令单独检查，不计入公共词表的开发集收益。

## 防止测试数据进入统计

按去掉分词空白的原文去重验证集，保存首次出现的行号。训练中完全相同的所有片段都剔除。89,870 行验证文本去重后为 75,497 行，在训练中排除 6,430,602 行。剩余 47,552,693 次有效接续，导出 117,012 个上文、307,108 条接续。每个上文取至多四项，分母加 16，保留整数分子分母。未知词和片段边界阻断相邻关系。

对同一批 144,916 个多字上文位置，用完全相同的下一个分词判分。保留旧公共表和补全过滤规则，仅切换新表。旧表与分词词典可能接触过这些文本，因此这是开发集的增量对照。前三命中率从 10.93% 到 13.30%，新进 4,519 个，跌出 1,087 个。前后词均为多字时仅从 1.64% 到 2.79%。仍需独立来源的整词、口语和专业词盲测，分开统计缺词、候选未召回和已召回但排序错误。

## 反例

- 九键用同一串数字对照「智能联想」与「只能联想」，再测带不同前后文的句子。两项完全同码，无法同时排第一。不能为救其中一项删除另一项。
- 打开 in/ing 后分别手选 xin 和 xing，检查首屏、翻页及选词后的剩余按键。另测「九键按数字也模糊」开关，不把自动展开近音和明确选音混为一项。
- 使用固定九键回放、50 毫秒键距，空库、预置用户词库、长句分别比速度和准确率。产品术语样本不能代替长句门禁。
