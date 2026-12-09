import com.kingzcheung.xime.rime.RimeEngine;
import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * 辅助码（声调 / 笔画 / 形码）在整句任意位置筛选：引擎只认“输入位置\t允许的字”，允许的字由各端按字表算好。
 * Arguments: library_dir, a disposable user directory listing rime_ice, double_pinyin_flypy, pinyin_14jian, t9_pinyin.
 * For every layout: the sentence without a constraint, then a constraint on one middle syllable, a "^" (first
 * character) rule, and clearing the constraint again. Exit status 1 when any check fails.
 * Compile and run together with T9MixedLearnProbe.java and ../android_replay/RimeEngine.java.
 */
public final class AuxCodeProbe {
  static int failures = 0;

  public static void main(String[] args) throws Exception {
    RimeEngine.loadReplayLibrary(args[0]);
    RimeEngine e = new RimeEngine();
    e.nativeInitialize(args[1], args[1]);
    try {
      e.nativeEnsureT9SchemaPatches("t9_pinyin");
      String[] schemas = (args.length > 2 ? args[2] : "rime_ice,double_pinyin_flypy,pinyin_14jian,t9_pinyin").split(",");
      for (String id : schemas) {
        if (!new File(args[1], "build/" + id + ".schema.yaml").isFile()) {
          e.nativeStartMaintenance(true);
          break;
        }
      }
      long until = System.currentTimeMillis() + 900000;
      while (e.nativeIsMaintaining()) {
        if (System.currentTimeMillis() > until) throw new Exception("deployment timeout");
        Thread.sleep(100);
      }
      if (!e.nativeCreateSession()) throw new Exception("session unavailable");
      for (String s : schemas) {
        T9MixedLearnProbe.schema = s;
        if (!e.nativeSwitchSchema(s)) throw new Exception("schema unavailable " + s);
        e.nativeSetOption("ascii_mode", false);
        System.out.println("=== " + s);
        boolean dp = s.equals("double_pinyin_flypy");
        // 这个问题我们需要再讨论一下：第 9 个音节 zai 只许“再”（默认出“在”）。
        sentence(e, dp ? "vegewftiwomfxuyczdtclyyixx" : "zhegewentiwomenxuyaozaitaolunyixia",
            dp ? 18 : 23, "再", 8);
        // 他的意见我们应该尊重：第 3 个音节 yi 只许“异”（形码/笔画筛到异见）。
        sentence(e, dp ? "tadeyijmwomfykgdzpvs" : "tadeyijianwomenyinggaizunzhong", dp ? 6 : 6, "异", 2);
        // 首字规则：shixian 只许第一个字是 4 声 shi（声调辅助）。
        first(e, dp ? "uixm" : "shixian", "是事世市式室视试势士示适释饰逝誓侍仕氏");
        // 两个位置同时：wo men xu yao zai 的 xu 只许“须”、zai 只许“在”。
        two(e, dp ? "vegewftiwomfxuyczdtclyyixx" : "zhegewentiwomenxuyaozaitaolunyixia",
            dp ? 14 : 17, "须", 6, dp ? 18 : 23, "再", 8);
        if (dp) auto(e, new File(args[1], "cyime_aux_flypy.dict.yaml"));
      }
      System.out.println(failures == 0 ? "PROBE PASS" : "PROBE FAIL " + failures);
    } finally { e.nativeDestroy(); }
    System.exit(failures == 0 ? 0 : 1);
  }

  static byte[] spec(String s) { return s.getBytes(StandardCharsets.UTF_8); }

  static String top(RimeEngine e) {
    String[][] r = e.nativeInspectCandidates(10);
    return r.length > 0 ? r[0][0] : "";
  }

  static void sentence(RimeEngine e, String letters, int offset, String ch, int charIndex) throws Exception {
    e.nativeSetAuxCode(spec(""));
    T9MixedLearnProbe.type(e, T9MixedLearnProbe.digits(letters));
    String input = e.nativeGetInput();
    String before = top(e);
    long t0 = System.nanoTime();
    e.nativeSetAuxCode(spec(offset + "\t" + ch));
    String after = top(e);
    long ms = (System.nanoTime() - t0) / 1000000;
    String[][] rows = e.nativeInspectCandidates(5);
    System.out.println("input=" + input + " before=" + before + " aux@" + offset + "=" + ch + " -> " + after
        + " (" + ms + " ms) " + T9MixedLearnProbe.head(rows, 5));
    check(after.length() > charIndex && after.substring(charIndex, charIndex + 1).equals(ch)
        && after.length() >= before.length(), "whole sentence keeps " + ch + " at char " + (charIndex + 1));
    boolean all = true;
    for (String[] r : rows) {
      if (r.length == 0) continue;
      String t = r[0];
      if (t.length() > charIndex && !t.substring(charIndex, charIndex + 1).equals(ch)) all = false;
    }
    check(all, "no candidate covering that syllable breaks the constraint");
    e.nativeSetAuxCode(spec(""));
    check(top(e).equals(before), "clearing the constraint restores " + before);
    // 退格删到条件前面再打回来：条件已经没了（不会悄悄回来）。
    e.nativeSetAuxCode(spec(offset + "\t" + ch));
    String keys = T9MixedLearnProbe.digits(letters);
    int back = keys.length() - offset + 1;
    for (int i = 0; i < back; i++) {
      e.beginReplayKey();
      e.nativeProcessKey(0xff08, 0);
      if (T9MixedLearnProbe.t9()) e.nativeT9FlushRimeInput();
    }
    check(new String(e.nativeGetAuxCode(), StandardCharsets.UTF_8).isEmpty(), "backspace past the syllable drops the constraint");
    for (char c : keys.substring(offset - 1).toCharArray()) {
      e.beginReplayKey();
      e.nativeProcessKey(c, 0);
      if (T9MixedLearnProbe.t9()) e.nativeT9FlushRimeInput();
    }
    check(top(e).equals(before), "typing it again gives " + before + " (got " + top(e) + ")");
    // 输入清空：条件一起清掉。
    e.nativeSetAuxCode(spec(offset + "\t" + ch));
    check(!new String(e.nativeGetAuxCode(), StandardCharsets.UTF_8).isEmpty(), "constraint is set");
    T9MixedLearnProbe.type(e, "");
    check(new String(e.nativeGetAuxCode(), StandardCharsets.UTF_8).isEmpty(), "clearing the input clears the constraint");
  }

  static void first(RimeEngine e, String letters, String chars) throws Exception {
    e.nativeSetAuxCode(spec(""));
    T9MixedLearnProbe.type(e, T9MixedLearnProbe.digits(letters));
    String before = top(e);
    e.nativeSetAuxCode(spec("^\t" + chars));
    String[][] rows = e.nativeInspectCandidates(8);
    System.out.println("first-char " + chars.length() + " tones: before=" + before + " -> " + T9MixedLearnProbe.head(rows, 8));
    boolean ok = rows.length > 0;
    for (String[] r : rows) if (r.length > 0 && !r[0].isEmpty() && chars.indexOf(r[0].codePointAt(0)) < 0) ok = false;
    check(ok, "every candidate starts with a 4th-tone shi");
    e.nativeSetAuxCode(spec(""));
  }

  static void two(RimeEngine e, String letters, int o1, String c1, int i1, int o2, String c2, int i2) throws Exception {
    e.nativeSetAuxCode(spec(""));
    T9MixedLearnProbe.type(e, T9MixedLearnProbe.digits(letters));
    e.nativeSetAuxCode(spec(o1 + "\t" + c1 + "\n" + o2 + "\t" + c2));
    String after = top(e);
    System.out.println("two constraints -> " + after);
    check(after.length() > i2 && after.substring(i1, i1 + 1).equals(c1) && after.substring(i2, i2 + 1).equals(c2),
        "both constraints hold in one sentence");
    e.nativeSetAuxCode(spec(""));
  }

  /** 直接辅助：一个尾码优先形码，两个尾码仍保留能读完的整词。 */
  static void auto(RimeEngine e, File shapeDict) throws Exception {
    java.util.Map<String, StringBuilder> table = new java.util.TreeMap<>();
    for (String line : java.nio.file.Files.readAllLines(shapeDict.toPath(), StandardCharsets.UTF_8)) {
      String[] f = line.split("\t");
      if (f.length < 2 || f[0].codePointCount(0, f[0].length()) != 1 || !f[1].matches("[a-z]{1,2}")) continue;
      table.computeIfAbsent(f[1], k -> new StringBuilder()).append(f[0]);
      table.computeIfAbsent(f[1].substring(0, 1), k -> new StringBuilder()).append(f[0]);
    }
    StringBuilder spec = new StringBuilder();
    for (java.util.Map.Entry<String, StringBuilder> en : table.entrySet())
      spec.append(en.getKey()).append('\t').append(en.getValue()).append('\n');
    byte[] bytes = spec.toString().getBytes(StandardCharsets.UTF_8);
    System.out.println("auto table " + table.size() + " codes, " + bytes.length + " bytes");
    String[][] cases = {
      // 打的字母, 应出现的候选, 位置：first = 一个尾码或最后两码拼不成音节，辅助码读法优先；
      // second = 平常读法也读得完，第一候选不变，辅助码读法排 2–4。
      {"vegewftiwomfxuyczdar", "这个问题我们需要再", "first"},
      {"vegewftiwomfxuyczdatclyyixx", "这个问题我们需要再讨论一下", "first"},
      {"vegewftiwomfxuyczdartclyyixx", "这个问题我们需要再讨论一下", "first"},
      {"zdar", "再", "first"},
      {"zda", "再", "first"},
      {"dvy", "对", "first"},
      {"tadeyisc", "他的异", "second"},
    };
    for (String[] c : cases) {
      e.nativeSetAuxAuto(new byte[0]);
      T9MixedLearnProbe.type(e, c[0]);
      String[][] plain = e.nativeInspectCandidates(10);
      e.nativeSetAuxAuto(bytes);
      T9MixedLearnProbe.type(e, c[0]);
      String[][] rows = e.nativeInspectCandidates(10);
      System.out.println("auto " + c[0] + ": plain=" + T9MixedLearnProbe.head(plain, 5) + " auto=" + T9MixedLearnProbe.head(rows, 6));
      int at = T9MixedLearnProbe.rank(rows, c[1]);
      if (c[2].equals("first")) {
        check(at == 1, c[1] + " first direct match (got " + at + ")");
      } else {
        check(rows.length > 0 && plain.length > 0 && rows[0][0].equals(plain[0][0]), "first candidate unchanged (" + plain[0][0] + ")");
        check(at >= 2 && at <= 4, c[1] + " listed at 2-4 (got " + at + ")");
      }
    }
    // 中英混输 + 双拼句中直接辅助码：nifaxmlefuvumadebBughevsukhzyuhviuxmError -> 你发现了辅助码的Bug和中英混输会出现Error
    e.nativeSetOption("cyime_mixed_input", true);
    e.nativeSetAuxAuto(bytes);
    T9MixedLearnProbe.type(e, "nifaxmlefuvumadebBughevsukhzyuhviuxmError");
    String[][] mixedRows = e.nativeInspectCandidates(6);
    System.out.println("mixed+auto -> " + T9MixedLearnProbe.head(mixedRows, 6) + " preedit=" + e.nativeGetComposition().getPreedit());
    check("你发现了辅助码的Bug和中英混输会出现Error".equals(top(e)),
        "mixed input + mid-sentence direct aux gives 你发现了辅助码的Bug和中英混输会出现Error (got " + top(e) + ")");
    e.nativeSetOption("cyime_mixed_input", false);
    // 单码直接辅助可回删，继续输入完整双拼仍按原词读，不吞掉第二个音节。
    e.nativeSetAuxAuto(new byte[0]);
    T9MixedLearnProbe.type(e, "dvyi");
    String fullWord = top(e);
    e.nativeSetAuxAuto(bytes);
    T9MixedLearnProbe.type(e, "dvy");
    e.beginReplayKey();
    e.nativeProcessKey(0xff08, 0);
    check("dv".equals(e.nativeGetInput()), "backspace deletes just the auxiliary letter");
    e.beginReplayKey();
    e.nativeProcessKey('y', 0);
    check("对".equals(top(e)), "typing y again restores 对");
    e.beginReplayKey();
    e.nativeProcessKey('i', 0);
    check(!fullWord.isEmpty() && fullWord.equals(top(e)), "dvyi keeps its ordinary word " + fullWord);
    e.beginReplayKey();
    e.nativeProcessKey(0xff08, 0);
    e.nativeSetOption("_cyime_incognito", true);
    boolean picked = "对".equals(top(e)) && e.nativeSelectCandidateByGlobalIndex(0);
    String directCommit = e.nativeCommit();
    e.nativeSetOption("_cyime_incognito", false);
    check(picked && "对".equals(directCommit) && e.nativeGetInput().isEmpty(), "dvy commits 对 without a leftover y");
    // 选辅助码读法的候选：形码字母一起吃掉，不留尾巴（不记词）。
    T9MixedLearnProbe.type(e, "zdar");
    int pick = T9MixedLearnProbe.rank(e.nativeInspectCandidates(10), "再") - 1;
    e.nativeSetOption("_cyime_incognito", true);
    boolean selected = pick >= 0 && e.nativeSelectCandidateByGlobalIndex(pick);
    String committed = e.nativeCommit();
    e.nativeSetOption("_cyime_incognito", false);
    check(selected && "再".equals(committed) && e.nativeGetInput().isEmpty(),
        "picking it commits 再 and leaves no letters (committed=" + committed + ", left=" + e.nativeGetInput() + ")");
    // 不像形码（最后两码没有字）：和关着一样。
    e.nativeSetAuxAuto(new byte[0]);
    T9MixedLearnProbe.type(e, "vegewftiwomfxuyczdtclyyixx");
    String off = T9MixedLearnProbe.head(e.nativeInspectCandidates(10), 10);
    e.nativeSetAuxAuto(bytes);
    T9MixedLearnProbe.type(e, "vegewftiwomfxuyczdtclyyixx");
    String on = T9MixedLearnProbe.head(e.nativeInspectCandidates(10), 10);
    System.out.println("sentence off=" + off + "\n         on =" + on);
    check(on.startsWith(off.substring(0, off.indexOf(',') > 0 ? off.indexOf(',') : off.length())), "sentence keeps its first candidate with auto on");
    // 每键耗时：同一句逐键打，开/关各 5 轮取中位。
    String[] keys = {"vegewftiwomfxuyczdtclyyixx", "tadeyijmwomfykgdzpvs", "womfmkqmiqvigkdeyitmvsbuyc"};
    for (int round = 0; round < 2; round++) {
      boolean onRound = round == 1;
      e.nativeSetAuxAuto(onRound ? bytes : new byte[0]);
      java.util.List<Long> times = new java.util.ArrayList<>();
      for (int rep = 0; rep < 6; rep++) for (String k : keys) {
        e.nativeSetInput("");
        for (char ch : k.toCharArray()) {
          long t0 = e.beginReplayKey();
          e.nativeProcessKey(ch, 0);
          e.nativeInspectCandidates(10);
          if (rep > 0) times.add(System.nanoTime() - t0);
        }
      }
      java.util.Collections.sort(times);
      System.out.printf("per-key %s: median %.2f ms, p90 %.2f ms (n=%d)%n", onRound ? "auto ON " : "auto OFF",
          times.get(times.size() / 2) / 1e6, times.get(times.size() * 9 / 10) / 1e6, times.size());
    }
    e.nativeSetAuxAuto(new byte[0]);
  }

  static void check(boolean ok, String message) {
    System.out.println((ok ? "OK   " : "FAIL ") + message);
    if (!ok) failures++;
  }
}
