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
    System.load(new File(args[0], "librime_jni.so").getAbsolutePath());
    RimeEngine e = new RimeEngine();
    e.nativeInitialize(args[1], args[1]);
    try {
      e.nativeEnsureT9SchemaPatches("t9_pinyin");
      if (!new File(args[1], "build/t9_pinyin.schema.yaml").isFile()) e.nativeStartMaintenance(true);
      long until = System.currentTimeMillis() + 900000;
      while (e.nativeIsMaintaining()) {
        if (System.currentTimeMillis() > until) throw new Exception("deployment timeout");
        Thread.sleep(100);
      }
      if (!e.nativeCreateSession()) throw new Exception("session unavailable");
      String[] schemas = (args.length > 2 ? args[2] : "rime_ice,double_pinyin_flypy,pinyin_14jian,t9_pinyin").split(",");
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
      e.nativeProcessKey(0xff08, 0);
      if (T9MixedLearnProbe.t9()) e.nativeT9FlushRimeInput();
    }
    check(new String(e.nativeGetAuxCode(), StandardCharsets.UTF_8).isEmpty(), "backspace past the syllable drops the constraint");
    for (char c : keys.substring(offset - 1).toCharArray()) {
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

  static void check(boolean ok, String message) {
    System.out.println((ok ? "OK   " : "FAIL ") + message);
    if (!ok) failures++;
  }
}
