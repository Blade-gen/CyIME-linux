package com.kingzcheung.xime.speech

import java.io.File

/**
 * sherpa-onnx 热词要的 bpe.vocab（每行 `片段<TAB>分数`），从模型自带的 sentencepiece bpe.model 导出，
 * 和 `sentencepiece` 的 id_to_piece / get_score 逐行一致。bpe.model 是 protobuf：ModelProto 的字段 1
 * 是重复的 SentencePiece（字段 1 片段字符串、字段 2 分数 float、字段 3 类型）。
 */
internal object BpeVocab {
    fun parse(model: ByteArray): List<Pair<String, Float>> {
        val out = ArrayList<Pair<String, Float>>()
        val r = Reader(model, 0, model.size)
        while (r.more()) {
            val tag = r.varint().toInt()
            if (tag == (1 shl 3 or 2)) {
                val len = r.varint().toInt()
                out.add(piece(Reader(model, r.at, r.at + len)))
                r.at += len
            } else r.skip(tag and 7)
        }
        return out
    }

    private fun piece(r: Reader): Pair<String, Float> {
        var text = ""; var score = 0f
        while (r.more()) {
            val tag = r.varint().toInt()
            when (tag) {
                1 shl 3 or 2 -> { val len = r.varint().toInt(); text = String(r.bytes, r.at, len, Charsets.UTF_8); r.at += len }
                2 shl 3 or 5 -> score = Float.fromBits(r.fixed32())
                else -> r.skip(tag and 7)
            }
        }
        return text to score
    }

    private class Reader(val bytes: ByteArray, var at: Int, val end: Int) {
        fun more() = at < end
        fun varint(): Long {
            var shift = 0; var v = 0L
            while (true) {
                val b = bytes[at++].toInt() and 0xff
                v = v or ((b and 0x7f).toLong() shl shift)
                if (b < 0x80) return v
                shift += 7
                require(shift < 64) { "bpe.model 损坏" }
            }
        }
        fun fixed32(): Int {
            val v = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8) or
                ((bytes[at + 2].toInt() and 0xff) shl 16) or ((bytes[at + 3].toInt() and 0xff) shl 24)
            at += 4; return v
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> at += 8
                2 -> { val len = varint().toInt(); at += len }
                5 -> at += 4
                else -> error("bpe.model 损坏")
            }
            require(at <= end) { "bpe.model 损坏" }
        }
    }

    /** [cacheDir] 下与 [model] 对应的 bpe.vocab（按大小和修改时间命名，旧的删掉）；导出失败返回 null。 */
    fun fileFor(model: File, cacheDir: File): File? = runCatching {
        val dir = File(cacheDir, "asr-hotwords").apply { mkdirs() }
        val name = "bpe-${model.length()}-${model.lastModified()}.vocab"
        val file = File(dir, name)
        if (file.isFile && file.length() > 0) return@runCatching file
        val text = parse(model.readBytes()).joinToString("") { "${it.first}\t${it.second}\n" }
        require(text.isNotEmpty())
        val temp = File(dir, "$name.tmp")
        temp.writeText(text, Charsets.UTF_8)
        require(temp.renameTo(file))
        dir.listFiles()?.filter { it.name.startsWith("bpe-") && it.name != name }?.forEach { it.delete() }
        file
    }.getOrNull()
}
