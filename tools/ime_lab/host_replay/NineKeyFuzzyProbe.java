import com.kingzcheung.xime.rime.RimeEngine;

/** Test the production settings from NineKeyFuzzySettingsTest in a disposable deployed user directory. */
public final class NineKeyFuzzyProbe {
    public static void main(String[] args) throws Exception {
        RimeEngine.loadReplayLibrary(args[0]);
        RimeEngine engine = new RimeEngine();
        engine.nativeInitialize(args[1], args[1]);
        try {
            engine.nativeEnsureT9SchemaPatches("t9_pinyin");
            LayoutSyncProbe.maintain(engine, true);
            if (!engine.nativeCreateSession()) throw new AssertionError("session unavailable");
            for (String schema : new String[]{"t9_pinyin", "double_pinyin_flypy_t9"}) {
                LayoutSyncProbe.select(engine, schema);
                boolean fullPinyin = schema.equals("t9_pinyin");
                select(engine, "7454", "", 0, "司机", "");
                select(engine, "7454", "si", 2, "司机", "");
                select(engine, "7454", "si", 2, "实际", "");
                select(engine, fullPinyin ? "74454" : "8454", fullPinyin ? "shi" : "ui", fullPinyin ? 3 : 2, "司机", "");
                select(engine, fullPinyin ? "94674" : "9274", fullPinyin ? "xin" : "xb",
                    fullPinyin ? 3 : 2, "星期", "");
                if (fullPinyin) {
                    for (String word : new String[]{"宿舍", "属蛇"}) {
                        select(engine, "748743", "shu", 3, word, "");
                        select(engine, "78743", "su", 2, word, "");
                        choose(engine, "748743", new String[]{"shu", "she"}, 3, word, "");
                    }
                    select(engine, "748743", "shu", 3, "苏", "743");
                    select(engine, "7454", "si", 2, "是", "54");
                    select(engine, "9464", "xing", 4, "星", "");
                    select(engine, "946", "xin", 3, "星", "");
                    select(engine, "946", "xin", 3, "新", "");
                    select(engine, "946426", "xin", 3, "型号", "");
                    select(engine, "946426", "xin", 3, "信号", "");
                }
                // 左栏连选两个字再选词：小鹤双拼 gua=gx(49)、hao=hc(42)，以前「挂号」后剩一个 2。
                choose(engine, fullPinyin ? "482426" : "4942",
                    fullPinyin ? new String[]{"gua", "hao"} : new String[]{"gx", "hc"},
                    fullPinyin ? 3 : 2, "挂号", "");
                choose(engine, fullPinyin ? "482426" : "4942",
                    new String[]{fullPinyin ? "gua" : "gx"}, fullPinyin ? 3 : 2, "挂号", "");
            }
        } finally { engine.nativeDestroy(); }
    }

    private static void select(RimeEngine engine, String digits, String reading, int used,
                               String word, String remaining) throws Exception {
        choose(engine, digits, reading.isEmpty() ? new String[0] : new String[]{reading}, used, word, remaining);
    }

    /** Rail choices one after another (each `used` keys), then the word, as on the nine-key rail. */
    private static void choose(RimeEngine engine, String digits, String[] readings, int used,
                               String word, String remaining) throws Exception {
        LayoutSyncProbe.clear(engine, true);
        for (char key : digits.toCharArray()) {
            engine.beginReplayKey();
            if (!engine.nativeProcessKey(key, 0)) throw new AssertionError("ignored key " + key);
            engine.nativeT9FlushRimeInput();
            engine.nativeInspectCandidates(8);
        }
        for (String reading : readings) {
            if (!engine.nativeT9SelectPinyinDirect(reading, used)) throw new AssertionError(reading);
            engine.nativeT9FlushRimeInput();
        }
        String reading = String.join("+", readings);
        Thread.sleep(300);
        String[][] rows = engine.nativeInspectCandidates(160);
        // The choice accepts both readings of its group without including neighbouring keypad readings.
        for (String[] row : rows) {
            if ((reading.equals("shu") || reading.equals("su")) &&
                    java.util.Set.of("秋色", "秋社", "取舍", "铺设").contains(row[0]))
                throw new AssertionError("unrelated reading " + reading + " -> " + row[0]);
        }
        for (int index = 0; index < rows.length; index++) {
            if (!word.equals(rows[index][0])) continue;
            boolean done = engine.nativeT9SelectCandidate(rows[index][1], word, word.codePointCount(0, word.length()));
            String left = engine.nativeT9GetRemainingDigits();
            if (done != remaining.isEmpty() || !remaining.equals(left))
                throw new AssertionError(digits + " / " + reading + " " + word + ": full=" + done + " remaining=" + left);
            System.out.println(digits + " " + reading + " #" + (index + 1) + " " + word + " remaining=" + remaining);
            return;
        }
        throw new AssertionError(digits + " / " + reading + ": missing " + word);
    }
}
