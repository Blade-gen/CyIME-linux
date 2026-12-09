package com.kingzcheung.xime.plugin.core.lua

import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.TwoArgFunction
import java.util.zip.GZIPInputStream

/**
 * 宿主内置只读拆字词典模块（`require("chaizi_data")`）：
 * - 字表：kfcd/chaizi（CC BY 3.0）+ BabelStone IDS 补全，共 27,818 字（8105 通用规范汉字除 12 个独体部件字外全覆盖，含 暃=日 非）。
 * - 读音与排序：`cyime_standard_chars.tsv`（8105 规范汉字优先排前）+ 常用偏旁读音与同形映射（水↔氵、人↔亻、手↔扌 等）。
 * 纯内存只读索引，供面板候选（`tool.panel_candidates: true`）或被动面板插件在 15 ms 热路径预算内查询。
 */
internal object BuiltinChaiziModule {
    private const val DIR = "/com/kingzcheung/xime/plugin/core/builtin/"

    data class Hit(val char: String, val partsDisplay: String)
    data class CharInfo(val parts: List<String>, val pinyin: String, val standard: Boolean)

    private class Index(
        val charCount: Int,
        val byKey: Map<String, List<String>>,
        val infoByChar: Map<String, CharInfo>,
        val charsBySyllable: Map<String, List<String>>,
        val validSyllables: Set<String>,
        val syllablesByT9: Map<String, List<String>>,
    )

    private fun toT9Digits(py: String): String {
        val sb = StringBuilder(py.length)
        for (c in py) {
            val d = when (c) {
                in "abc" -> '2'
                in "def" -> '3'
                in "ghi" -> '4'
                in "jkl" -> '5'
                in "mno" -> '6'
                in "pqrs" -> '7'
                in "tuv" -> '8'
                in "wxyz" -> '9'
                else -> return ""
            }
            sb.append(d)
        }
        return sb.toString()
    }

    /** 偏旁与正字双向归一：输入「水每」或「氵每」都能命中「海」。 */
    private val RADICAL_CANON: Map<String, String> = buildMap {
        val groups = listOf(
            listOf("氵", "水", "氺"),
            listOf("亻", "人", "入"),
            listOf("扌", "手", "龵"),
            listOf("忄", "心", "㣺"),
            listOf("讠", "言", "訁"),
            listOf("钅", "金", "釒"),
            listOf("饣", "食", "飠"),
            listOf("衤", "衣"),
            listOf("礻", "示"),
            listOf("灬", "火"),
            listOf("艹", "草", "艸"),
            listOf("⺮", "竹"),
            listOf("⻊", "足"),
            listOf("纟", "丝", "糸", "糹"),
            listOf("刂", "刀", "⺈"),
            listOf("阝", "耳", "阜", "邑"),
            listOf("犭", "犬"),
            listOf("牜", "牛", "⺧"),
            listOf("疒", "病"),
            listOf("辶", "辵", "走"),
            listOf("彳", "行"),
            listOf("彡", "三"),
            listOf("宀", "宝"),
            listOf("冖", "秃"),
            listOf("冫", "冰", "两点水"),
            listOf("罒", "网", "四"),
            listOf("王", "玉", "玊"),
            listOf("月", "肉"),
            listOf("攵", "文", "攴"),
            listOf("阝", "卩"),
        )
        for (g in groups) {
            val canon = g.first()
            for (item in g) if (!containsKey(item)) put(item, canon)
        }
    }

    private val EXTRA_RADICAL_READINGS: Map<String, List<String>> = mapOf(
        "氵" to listOf("shui", "san", "dian"),
        "亻" to listOf("ren", "dan"),
        "扌" to listOf("shou", "ti"),
        "忄" to listOf("xin", "shu"),
        "讠" to listOf("yan"),
        "钅" to listOf("jin"),
        "饣" to listOf("shi"),
        "衤" to listOf("yi"),
        "礻" to listOf("shi"),
        "灬" to listOf("huo", "dian", "si"),
        "艹" to listOf("cao"),
        "⺮" to listOf("zhu"),
        "⻊" to listOf("zu"),
        "纟" to listOf("si", "mi"),
        "刂" to listOf("dao", "li"),
        "阝" to listOf("er", "fu", "yi"),
        "犭" to listOf("quan", "fan"),
        "牜" to listOf("niu"),
        "疒" to listOf("bing"),
        "辶" to listOf("zou", "chuo", "zhi"),
        "彳" to listOf("chi", "shuang"),
        "彡" to listOf("shan", "san"),
        "宀" to listOf("bao", "mian"),
        "冖" to listOf("mi", "tu"),
        "冫" to listOf("bing", "liang"),
        "凵" to listOf("kan", "qian", "kuang"),
        "匚" to listOf("fang", "kuang"),
        "厂" to listOf("chang", "han"),
        "广" to listOf("guang"),
        "罒" to listOf("si", "wang"),
        "攵" to listOf("wen", "pu", "fan"),
        "卩" to listOf("jie", "dan"),
        "厶" to listOf("si"),
        "勹" to listOf("bao"),
        "匕" to listOf("bi"),
        "十" to listOf("shi"),
        "卜" to listOf("bu"),
        "又" to listOf("you"),
        "口" to listOf("kou"),
        "囗" to listOf("wei", "kou"),
        "土" to listOf("tu"),
        "士" to listOf("shi"),
        "夂" to listOf("zhi"),
        "夕" to listOf("xi"),
        "大" to listOf("da"),
        "女" to listOf("nv", "nu"),
        "子" to listOf("zi"),
        "寸" to listOf("cun"),
        "小" to listOf("xiao"),
        "尸" to listOf("shi"),
        "山" to listOf("shan"),
        "工" to listOf("gong"),
        "己" to listOf("ji"),
        "巾" to listOf("jin"),
        "干" to listOf("gan"),
        "幺" to listOf("yao"),
        "廾" to listOf("gong", "nong"),
        "弋" to listOf("yi"),
        "弓" to listOf("gong"),
        "彐" to listOf("ji", "shan"),
        "戈" to listOf("ge"),
        "户" to listOf("hu"),
        "支" to listOf("zhi"),
        "斤" to listOf("jin"),
        "方" to listOf("fang"),
        "无" to listOf("wu"),
        "日" to listOf("ri"),
        "曰" to listOf("yue", "ri"),
        "月" to listOf("yue"),
        "木" to listOf("mu"),
        "欠" to listOf("qian"),
        "止" to listOf("zhi"),
        "歹" to listOf("dai"),
        "殳" to listOf("shu"),
        "毋" to listOf("wu", "mu"),
        "比" to listOf("bi"),
        "毛" to listOf("mao"),
        "氏" to listOf("shi"),
        "气" to listOf("qi"),
        "水" to listOf("shui"),
        "火" to listOf("huo"),
        "爪" to listOf("zhao", "zhua"),
        "父" to listOf("fu"),
        "片" to listOf("pian"),
        "牙" to listOf("ya"),
        "牛" to listOf("niu"),
        "犬" to listOf("quan"),
        "王" to listOf("wang", "yu"),
        "玉" to listOf("yu"),
        "瓜" to listOf("gua"),
        "瓦" to listOf("wa"),
        "甘" to listOf("gan"),
        "生" to listOf("sheng"),
        "用" to listOf("yong"),
        "田" to listOf("tian"),
        "疋" to listOf("pi"),
        "白" to listOf("bai"),
        "皮" to listOf("pi"),
        "皿" to listOf("min"),
        "目" to listOf("mu"),
        "矛" to listOf("mao"),
        "矢" to listOf("shi"),
        "石" to listOf("shi"),
        "示" to listOf("shi"),
        "禾" to listOf("he"),
        "穴" to listOf("xue"),
        "立" to listOf("li"),
        "竹" to listOf("zhu"),
        "米" to listOf("mi"),
        "糸" to listOf("mi", "si"),
        "缶" to listOf("fou"),
        "羊" to listOf("yang"),
        "羽" to listOf("yu"),
        "老" to listOf("lao"),
        "而" to listOf("er"),
        "耒" to listOf("lei"),
        "耳" to listOf("er"),
        "聿" to listOf("yu"),
        "肉" to listOf("rou"),
        "臣" to listOf("chen"),
        "自" to listOf("zi"),
        "至" to listOf("zhi"),
        "臼" to listOf("jiu"),
        "舌" to listOf("she"),
        "舟" to listOf("zhou"),
        "艮" to listOf("gen"),
        "色" to listOf("se"),
        "虍" to listOf("hu"),
        "虫" to listOf("chong"),
        "血" to listOf("xue"),
        "行" to listOf("xing", "hang"),
        "衣" to listOf("yi"),
        "西" to listOf("xi"),
        "见" to listOf("jian"),
        "角" to listOf("jiao"),
        "言" to listOf("yan"),
        "谷" to listOf("gu"),
        "豆" to listOf("dou"),
        "豕" to listOf("shi"),
        "贝" to listOf("bei"),
        "赤" to listOf("chi"),
        "走" to listOf("zou"),
        "足" to listOf("zu"),
        "身" to listOf("shen"),
        "车" to listOf("che"),
        "辛" to listOf("xin"),
        "辰" to listOf("chen"),
        "酉" to listOf("you"),
        "里" to listOf("li"),
        "金" to listOf("jin"),
        "长" to listOf("chang", "zhang"),
        "门" to listOf("men"),
        "隹" to listOf("zhui"),
        "雨" to listOf("yu"),
        "青" to listOf("qing"),
        "非" to listOf("fei"),
        "面" to listOf("mian"),
        "革" to listOf("ge"),
        "韦" to listOf("wei"),
        "音" to listOf("yin"),
        "页" to listOf("ye"),
        "风" to listOf("feng"),
        "飞" to listOf("fei"),
        "食" to listOf("shi"),
        "首" to listOf("shou"),
        "香" to listOf("xiang"),
        "马" to listOf("ma"),
        "骨" to listOf("gu"),
        "高" to listOf("gao"),
        "鬼" to listOf("gui"),
        "鱼" to listOf("yu"),
        "鸟" to listOf("niao"),
        "鹿" to listOf("lu"),
        "麦" to listOf("mai"),
        "麻" to listOf("ma"),
        "黄" to listOf("huang"),
        "黑" to listOf("hei"),
        "鼎" to listOf("ding"),
        "鼠" to listOf("shu"),
        "鼻" to listOf("bi"),
        "齐" to listOf("qi"),
        "齿" to listOf("chi"),
        "龙" to listOf("long"),
        "龟" to listOf("gui"),
        "一" to listOf("yi", "heng"),
        "丨" to listOf("gun", "shu"),
        "丿" to listOf("pie"),
        "丶" to listOf("zhu", "dian"),
        "乙" to listOf("yi", "zhe"),
        "乚" to listOf("yin", "gou", "zhe"),
        "亅" to listOf("jue", "gou"),
    )

    private fun codePoints(s: String): List<String> {
        val out = ArrayList<String>(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val len = Character.charCount(cp)
            val sub = s.substring(i, i + len)
            if (!sub[0].isWhitespace()) out.add(sub)
            i += len
        }
        return out
    }

    private fun canonKey(parts: List<String>): String =
        parts.joinToString("") { RADICAL_CANON[it] ?: it }

    private fun readGzipResource(name: String): String {
        val stream = BuiltinChaiziModule::class.java.getResourceAsStream(DIR + name)
            ?: return ""
        return GZIPInputStream(stream).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private val index: Index by lazy {
        val standardText = readGzipResource("common8105.tsv.gz")
        val pinyinByChar = HashMap<String, MutableList<String>>(8500)
        val standardSet = HashSet<String>(8500)
        for (line in standardText.lineSequence()) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val ch = line.substring(0, tab).trim()
            val pyRaw = line.substring(tab + 1).trim()
            if (ch.isEmpty() || pyRaw.isEmpty()) continue
            standardSet.add(ch)
            val list = pinyinByChar.getOrPut(ch) { ArrayList(2) }
            for (py in pyRaw.split(',', ' ', '/')) {
                val p = py.trim().lowercase().replace("ü", "v")
                if (p.isNotEmpty()) {
                    if (p !in list) list.add(p)
                    val u = p.replace("v", "u")
                    if (u !in list) list.add(u)
                }
            }
        }
        for ((rad, pys) in EXTRA_RADICAL_READINGS) {
            val list = pinyinByChar.getOrPut(rad) { ArrayList(3) }
            for (p in pys) if (p !in list) list.add(p)
        }

        val chaiziText = readGzipResource("chaizi_data.tsv.gz")
        val rawMap = HashMap<String, MutableList<String>>(48000)
        val infoMap = HashMap<String, CharInfo>(30000)
        val usedComponents = HashSet<String>(4096)

        for (line in chaiziText.lineSequence()) {
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("--")) continue
            val cols = line.split('\t')
            if (cols.size < 2) continue
            val ch = cols[0].trim()
            if (ch.isEmpty() || ch.codePointAt(0) < 0x3400) continue
            val decompStrings = ArrayList<String>(cols.size - 1)
            for (idx in 1 until cols.size) {
                val rawParts = cols[idx].trim()
                if (rawParts.isEmpty()) continue
                decompStrings.add(rawParts)
                val parts = codePoints(rawParts)
                if (parts.size < 2) continue
                usedComponents.addAll(parts)
                val exactKey = parts.joinToString("")
                rawMap.getOrPut(exactKey) { ArrayList(2) }.let { if (ch !in it) it.add(ch) }
                val cKey = "C:" + canonKey(parts)
                rawMap.getOrPut(cKey) { ArrayList(2) }.let { if (ch !in it) it.add(ch) }
            }
            if (decompStrings.isNotEmpty() && !infoMap.containsKey(ch)) {
                val py = pinyinByChar[ch]?.joinToString(", ") ?: ""
                infoMap[ch] = CharInfo(decompStrings, py, ch in standardSet)
            }
        }

        fun tier(c: String): Int {
            if (c in standardSet) return 0
            val cp = c.codePointAt(0)
            return if (cp in 0x4E00..0x9FFF) 1 else 2
        }
        val comparator = Comparator<String> { a, b ->
            val ta = tier(a)
            val tb = tier(b)
            if (ta != tb) return@Comparator ta - tb
            a.compareTo(b)
        }
        val sortedByKey = HashMap<String, List<String>>(rawMap.size)
        for ((k, v) in rawMap) {
            sortedByKey[k] = v.sortedWith(comparator)
        }

        val bySyl = HashMap<String, MutableList<String>>(512)
        val validSyls = HashSet<String>(512)
        for (comp in usedComponents) {
            val pys = HashSet<String>(4)
            pinyinByChar[comp]?.let { pys.addAll(it) }
            RADICAL_CANON[comp]?.let { canon -> pinyinByChar[canon]?.let { pys.addAll(it) } }
            for (py in pys) {
                validSyls.add(py)
                val list = bySyl.getOrPut(py) { ArrayList(8) }
                if (comp !in list) list.add(comp)
            }
        }
        for (list in bySyl.values) {
            list.sortWith(comparator)
        }
        val byT9 = HashMap<String, MutableList<String>>(256)
        for (syl in validSyls) {
            val digits = toT9Digits(syl)
            if (digits.isNotEmpty()) byT9.getOrPut(digits) { ArrayList(4) }.add(syl)
        }

        Index(infoMap.size, sortedByKey, infoMap, bySyl, validSyls, byT9)
    }

    /** 按部件汉字串查合成字（如 `"日非"` → `["暃"]`，`"氵每"` 或 `"水每"` → `["海", ...]`）。 */
    fun queryParts(partsText: String, limit: Int = 20): List<Hit> {
        val parts = codePoints(partsText)
        if (parts.size < 2) return emptyList()
        val idx = index
        val exactKey = parts.joinToString("")
        val cKey = "C:" + canonKey(parts)
        val seen = LinkedHashSet<String>()
        idx.byKey[exactKey]?.let { seen.addAll(it) }
        idx.byKey[cKey]?.let { seen.addAll(it) }
        if (seen.isEmpty()) return emptyList()
        val label = parts.joinToString("+")
        return seen.take(limit).map { ch ->
            val actualParts = idx.infoByChar[ch]?.parts?.firstOrNull()?.split(' ')?.filter { it.isNotEmpty() }?.joinToString("+") ?: label
            Hit(ch, actualParts)
        }
    }

    /** 把无空格或带空格/隔音符的拼音串切成最多 5 个合法部件音节组合（优先长音节）。 */
    internal fun segmentSyllables(raw: String): List<List<String>> {
        val cleaned = raw.trim().lowercase().replace("'", " ").replace("ü", "v")
        if (cleaned.isEmpty()) return emptyList()
        val valid = index.validSyllables
        if (' ' in cleaned) {
            val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
            return if (tokens.size >= 2 && tokens.all { it in valid }) listOf(tokens) else emptyList()
        }
        if (!cleaned.all { it in 'a'..'z' } || cleaned.length > 24) return emptyList()
        val results = ArrayList<List<String>>(4)
        fun dfs(pos: Int, acc: MutableList<String>) {
            if (results.size >= 4) return
            if (pos == cleaned.length) {
                if (acc.size >= 2) results.add(acc.toList())
                return
            }
            if (acc.size >= 5) return
            val maxLen = minOf(6, cleaned.length - pos)
            for (len in maxLen downTo 1) {
                val sub = cleaned.substring(pos, pos + len)
                if (sub in valid) {
                    acc.add(sub)
                    dfs(pos + len, acc)
                    acc.removeAt(acc.lastIndex)
                }
            }
        }
        dfs(0, ArrayList(4))
        return results
    }

    /** 按拼音（如 `"ri fei"`、`"rifei"`、`"shui mei"` 或九键数字串 `"74334"`）查合成字，8105 规范字与基本区排前。 */
    fun queryPinyin(pinyinText: String, limit: Int = 20): List<Hit> {
        val idx = index
        val trimmed = pinyinText.trim()
        if (trimmed.length in 2..16 && trimmed.all { it in '2'..'9' }) {
            return queryT9Digits(trimmed, limit)
        }
        val segs = segmentSyllables(pinyinText)
        if (segs.isEmpty()) return emptyList()
        return searchCanonBuckets(segs.map { syls ->
            syls.map { idx.charsBySyllable[it] ?: emptyList() }
        }, limit)
    }

    private fun queryT9Digits(digits: String, limit: Int): List<Hit> {
        val idx = index
        val t9Segs = ArrayList<List<String>>(4)
        fun dfs(pos: Int, acc: MutableList<String>) {
            if (t9Segs.size >= 4) return
            if (pos == digits.length) {
                if (acc.size in 2..4) t9Segs.add(acc.toList())
                return
            }
            if (acc.size >= 4) return
            val maxLen = minOf(6, digits.length - pos)
            for (len in maxLen downTo 1) {
                val sub = digits.substring(pos, pos + len)
                if (idx.syllablesByT9.containsKey(sub)) {
                    acc.add(sub)
                    dfs(pos + len, acc)
                    acc.removeAt(acc.lastIndex)
                }
            }
        }
        dfs(0, ArrayList(4))
        if (t9Segs.isEmpty()) return emptyList()
        val bucketGroups = t9Segs.map { seg ->
            seg.map { d ->
                val combined = ArrayList<String>(16)
                for (syl in idx.syllablesByT9[d].orEmpty()) {
                    idx.charsBySyllable[syl]?.let { combined.addAll(it) }
                }
                combined
            }
        }
        return searchCanonBuckets(bucketGroups, limit)
    }

    private fun searchCanonBuckets(groups: List<List<List<String>>>, limit: Int): List<Hit> {
        val idx = index
        val out = LinkedHashMap<String, Hit>()
        for (compLists in groups) {
            if (compLists.isEmpty() || compLists.any { it.isEmpty() }) continue
            // 收集各位置部件的规范代表（避免同偏旁重复笛卡尔积爆炸）
            val canonLists = compLists.map { list ->
                val seenCanon = LinkedHashSet<String>()
                for (c in list) {
                    seenCanon.add(RADICAL_CANON[c] ?: c)
                    if (seenCanon.size >= 48) break
                }
                seenCanon.toList()
            }
            fun search(depth: Int, keyAcc: StringBuilder) {
                if (out.size >= limit * 2) return
                if (depth == canonLists.size) {
                    val hits = idx.byKey["C:$keyAcc"] ?: return
                    for (ch in hits) {
                        if (!out.containsKey(ch)) {
                            val comment = idx.infoByChar[ch]?.parts?.firstOrNull()?.split(' ')?.filter { it.isNotEmpty() }?.joinToString("+") ?: ""
                            out[ch] = Hit(ch, comment)
                        }
                    }
                    return
                }
                val prevLen = keyAcc.length
                for (canon in canonLists[depth]) {
                    keyAcc.append(canon)
                    search(depth + 1, keyAcc)
                    keyAcc.setLength(prevLen)
                    if (out.size >= limit * 2) return
                }
            }
            search(0, StringBuilder())
        }
        val std = idx.infoByChar
        fun hitTier(h: Hit): Int {
            if (std[h.char]?.standard == true) return 0
            val cp = h.char.codePointAt(0)
            return if (cp in 0x4E00..0x9FFF) 1 else 2
        }
        return out.values.sortedWith(Comparator { a, b ->
            hitTier(a) - hitTier(b)
        }).take(limit)
    }

    fun charInfo(ch: String): CharInfo? = index.infoByChar[ch.trim()]

    fun createLuaTable(): LuaTable {
        val t = LuaTable()
        t.set("count", LuaValue.valueOf(index.charCount))
        t.set("byParts", object : TwoArgFunction() {
            override fun call(arg1: LuaValue, arg2: LuaValue): LuaValue {
                val q = if (arg1.isstring()) arg1.tojstring() else ""
                val lim = (if (arg2.isint()) arg2.toint() else 20).coerceIn(1, 50)
                val arr = LuaTable()
                queryParts(q, lim).forEachIndexed { i, hit ->
                    val item = LuaTable()
                    item.set("text", LuaValue.valueOf(hit.char))
                    item.set("comment", LuaValue.valueOf(hit.partsDisplay))
                    arr.set(i + 1, item)
                }
                return arr
            }
        })
        t.set("byPinyin", object : TwoArgFunction() {
            override fun call(arg1: LuaValue, arg2: LuaValue): LuaValue {
                val q = if (arg1.isstring()) arg1.tojstring() else ""
                val lim = (if (arg2.isint()) arg2.toint() else 20).coerceIn(1, 50)
                val arr = LuaTable()
                queryPinyin(q, lim).forEachIndexed { i, hit ->
                    val item = LuaTable()
                    item.set("text", LuaValue.valueOf(hit.char))
                    item.set("comment", LuaValue.valueOf(hit.partsDisplay))
                    arr.set(i + 1, item)
                }
                return arr
            }
        })
        t.set("info", object : OneArgFunction() {
            override fun call(arg: LuaValue): LuaValue {
                val q = if (arg.isstring()) arg.tojstring() else ""
                val info = charInfo(q) ?: return LuaValue.NIL
                val res = LuaTable()
                val partsArr = LuaTable()
                info.parts.forEachIndexed { i, p -> partsArr.set(i + 1, LuaValue.valueOf(p)) }
                res.set("parts", partsArr)
                res.set("pinyin", LuaValue.valueOf(info.pinyin))
                res.set("standard", LuaValue.valueOf(info.standard))
                return res
            }
        })
        return t
    }
}
