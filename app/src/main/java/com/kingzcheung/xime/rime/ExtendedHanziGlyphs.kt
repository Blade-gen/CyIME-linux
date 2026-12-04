package com.kingzcheung.xime.rime

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Only the optional lists use this index. Never suppress a standard reading or scan fonts on a key event. */
internal object ExtendedHanziGlyphs {
    fun prepare(dir: File, fingerprint: String, hasGlyph: (String) -> Boolean) {
        val lists = listOf("rare", "japanese", "korean", "cantonese").map { File(dir, "cyime_$it.txt") }
        val cache = File(dir, ".cyime-missing-glyphs")
        val key = "v1 $fingerprint " + lists.joinToString { "${it.length()}/${it.lastModified()}" }
        if (cache.isFile && cache.bufferedReader().use { it.readLine() } == key) return
        val seen = HashSet<String>()
        val missing = StringBuilder()
        for (file in lists) {
            if (!file.isFile) continue
            file.forEachLine { row ->
                if (row.getOrNull(2) == '\t' && Character.isSurrogatePair(row[0], row[1])) {
                    val char = row.substring(0, 2)
                    if (seen.add(char) && !hasGlyph(char)) missing.append(char)
                }
            }
        }
        val temp = File.createTempFile(cache.name, ".tmp", dir)
        try {
            temp.writeText("$key\n$missing\n")
            Files.move(temp.toPath(), cache.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }
}
