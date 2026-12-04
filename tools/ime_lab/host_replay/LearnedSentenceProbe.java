import com.kingzcheung.xime.rime.RimeEngine;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * What a learned whole sentence does to the same keys typed again (2026-11-26), one layout per process.
 *
 *   LearnedSentenceProbe LIB USER SCHEMA CASES OUT [fresh]
 *
 * CASES: id TAB keys TAB target (keys as the layout sends them: letters, nine-key digits, 14-key merged capitals).
 * USER: a disposable, prepared user directory (deployed on first use); one user dictionary for the whole run, as on
 * a phone. Per case, through the app's own JNI path (nine keys: T9 processor, flush, nativeT9SelectCandidate,
 * nativeT9Memorize; other layouts: select by global index, commit; every reading after the pause step):
 *   A  type the keys, read the candidates                        -> place of the target (r0)
 *   B  commit a wrong sentence W once: the first of the five visible candidates that is neither the target nor
 *      its beginning, then the first candidate for what is left   (a slip of the finger, or a wrong first choice)
 *   C  type the keys again                                        -> place of W (rW) and of the target (rT)
 *   D  commit the target (whole when listed, else piece by piece), type again -> place of the target (rT2)
 * With `fresh` only A runs: nothing is committed, so every case sees an empty user dictionary.
 * OUT rows: id, r0, W, rW, rT, how the target was committed in D, rT2, rW2, ms per key in C (median over the keys),
 * first five candidates at A / C / after D.
 */
public final class LearnedSentenceProbe {
  static boolean t9;
  static String schema;

  static String qwertyNeighbors() {
    String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    double[] offset = {0, 0.5, 1.5};
    StringBuilder out = new StringBuilder();
    for (int r = 0; r < 3; r++)
      for (int i = 0; i < rows[r].length(); i++) {
        if (out.length() > 0) out.append(';');
        out.append(rows[r].charAt(i)).append(':');
        for (int r2 = 0; r2 < 3; r2++)
          for (int j = 0; j < rows[r2].length(); j++) {
            if (r2 == r && j == i) continue;
            if (Math.abs(r2 - r) <= 1 && Math.abs(j + offset[r2] - i - offset[r]) <= 1.0) out.append(rows[r2].charAt(j));
          }
      }
    return out.toString();
  }

  static void clear(RimeEngine e) {
    if (t9) { e.nativeT9ClearComposition(1); e.nativeT9FlushRimeInput(); }
    e.nativeSetInput("");
  }

  static List<Long> keyNanos = new ArrayList<>();

  static void type(RimeEngine e, String keys) throws Exception {
    clear(e);
    keyNanos.clear();
    for (char c : keys.toCharArray()) {
      long t = System.nanoTime();
      if (!e.nativeProcessKey(c, 0)) throw new Exception("unhandled key " + c + " in " + keys);
      if (t9) e.nativeT9FlushRimeInput();
      e.nativeInspectCandidates(5);
      long elapsed = System.nanoTime() - t;
      keyNanos.add(elapsed);
      RimeEngine.waitForKeyInterval(t, 50);
    }
    // The pause after the last key, as on the phone: nine keys finish their refinement, the others take the pause step.
    if (t9) {
      long start = System.nanoTime();
      int state = e.nativeT9RefinementState();
      while (state == 1 && System.nanoTime() - start < 2_000_000_000L) { Thread.sleep(5); state = e.nativeT9RefinementState(); }
      if (state == 2) e.nativeRefineT9Sentences();
    } else {
      e.nativeRefineOmission();
    }
  }

  static double medianMs() {
    List<Long> s = new ArrayList<>(keyNanos);
    java.util.Collections.sort(s);
    return s.isEmpty() ? 0 : s.get(s.size() / 2) / 1e6;
  }
  static double maxMs() {
    long m = 0;
    for (long v : keyNanos) m = Math.max(m, v);
    return m / 1e6;
  }

  static String[][] rows(RimeEngine e) { return e.nativeInspectCandidates(200); }

  static int rank(String[][] rows, String text) {
    for (int i = 0; i < rows.length; i++) if (rows[i].length > 0 && rows[i][0].equals(text)) return i + 1;
    return 0;
  }

  static String head(String[][] rows, int n) {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < Math.min(n, rows.length); i++) {
      if (i > 0) b.append(" | ");
      b.append(rows[i][0].replace('\t', ' ').replace('\n', ' '));
    }
    return b.toString();
  }

  /** Selects candidate `index` of the current list; returns the text taken, or null. `full[0]`: nothing is left. */
  static String select(RimeEngine e, String[][] r, int index, boolean[] full) throws Exception {
    String t = r[index][0];
    if (t9) {
      full[0] = e.nativeT9SelectCandidate(r[index][1], t, t.codePointCount(0, t.length()));
      e.nativeT9FlushRimeInput();
      if (!full[0]) {
        String remaining = e.nativeT9GetRemainingDigits();
        if (!remaining.isEmpty() && !remaining.equals(e.nativeGetInput())) e.nativeSetInput(remaining);
        e.nativeT9FlushRimeInput();
      }
    } else {
      if (!e.nativeSelectCandidateByGlobalIndex(index)) return null;
      String committed = e.nativeCommit();
      full[0] = committed != null && !committed.isEmpty();
    }
    return t;
  }

  static void finish(RimeEngine e, String text) {
    if (t9) {
      e.nativeT9Memorize(text, "");
      e.nativeT9ClearComposition(1);
      e.nativeT9FlushRimeInput();
    }
    e.nativeSetInput("");
  }

  /** Step B: one wrong commit. Returns the text committed, or null when the list offers nothing wrong to take. */
  static String commitWrong(RimeEngine e, String target) throws Exception {
    String[][] r = rows(e);
    int first = -1;
    for (int i = 0; i < Math.min(5, r.length); i++) {
      String t = r[i][0];
      if (t.isEmpty() || t.equals(target) || target.startsWith(t)) continue;
      if (t.codePoints().anyMatch(c -> c < 0x2e80)) continue;  // letters, digits: not a Chinese sentence
      first = i;
      break;
    }
    if (first < 0) return null;
    boolean[] full = {false};
    StringBuilder done = new StringBuilder();
    String t = select(e, r, first, full);
    if (t == null) return null;
    done.append(t);
    for (int step = 0; step < 16 && !full[0]; step++) {
      r = rows(e);
      if (r.length == 0) return null;
      t = select(e, r, 0, full);
      if (t == null) return null;
      done.append(t);
    }
    if (!full[0]) { clear(e); return null; }
    finish(e, done.toString());
    return done.toString();
  }

  /** Step D: commit the target. "whole" when it was listed, "pieces" when picked left to right, "" when impossible. */
  static String commitTarget(RimeEngine e, String target) throws Exception {
    String done = "";
    boolean[] full = {false};
    boolean whole = false;
    for (int step = 0; step < 16 && !full[0]; step++) {
      String[][] r = rows(e);
      String rest = target.substring(done.length());
      int best = -1;
      for (int i = 0; i < r.length; i++) {
        String t = r[i][0];
        if (t.isEmpty() || !rest.startsWith(t)) continue;
        if (best < 0 || t.length() > r[best][0].length()) best = i;
      }
      if (best < 0) { clear(e); return ""; }
      String t = select(e, r, best, full);
      if (t == null) { clear(e); return ""; }
      if (step == 0 && t.equals(target)) whole = true;
      done += t;
    }
    if (!full[0] || !done.equals(target)) { clear(e); return ""; }
    finish(e, target);
    return whole ? "whole" : "pieces";
  }

  public static void main(String[] args) throws Exception {
    System.load(new File(args[0], "librime_jni.so").getAbsolutePath());
    new File(args[1], "logs").mkdirs();
    schema = args[2];
    t9 = schema.equals("t9_pinyin");
    boolean fresh = args.length > 5 && args[5].equals("fresh");
    RimeEngine e = new RimeEngine();
    e.nativeInitialize(args[1], args[1]);
    try (PrintStream out = new PrintStream(new File(args[4]), "UTF-8")) {
      if (t9) e.nativeEnsureT9SchemaPatches(schema);
      if (!new File(args[1], "build/" + schema + ".schema.yaml").isFile()) {
        e.nativeStartMaintenance(true);
        long until = System.currentTimeMillis() + 900000;
        while (e.nativeIsMaintaining()) {
          if (System.currentTimeMillis() > until) throw new Exception("deployment timeout");
          Thread.sleep(100);
        }
      }
      if (!e.nativeCreateSession()) throw new Exception("session unavailable");
      if (!e.nativeSwitchSchema(schema)) throw new Exception("schema unavailable " + schema);
      e.nativeSetOption("ascii_mode", false);
      if (schema.equals("rime_ice")) e.nativeSetNeighborMap(qwertyNeighbors());
      if (schema.equals("double_pinyin_flypy")) e.nativeSetNeighborMap("~;" + qwertyNeighbors());
      out.println("#id\tr0\tW\trW\trT\thow\trT2\trW2\tms_key_median_C\tms_key_max_C\thead_A\thead_C\thead_D");
      for (String line : Files.readAllLines(new File(args[3]).toPath(), StandardCharsets.UTF_8)) {
        if (line.isEmpty() || line.startsWith("#")) continue;
        String[] c = line.split("\t");
        String id = c[0], keys = c[1], target = c[2];
        type(e, keys);
        String[][] a = rows(e);
        int r0 = rank(a, target);
        String headA = head(a, 5);
        if (fresh) { out.println(id + "\t" + r0 + "\t\t\t\t\t\t\t" + String.format("%.2f\t%.2f", medianMs(), maxMs()) + "\t" + headA + "\t\t"); clear(e); continue; }
        String w = commitWrong(e, target);
        if (w == null) { out.println(id + "\t" + r0 + "\t\t\t\t\t\t\t\t\t" + headA + "\t\t"); clear(e); continue; }
        type(e, keys);
        String[][] b = rows(e);
        int rW = rank(b, w), rT = rank(b, target);
        double ms = medianMs(), mx = maxMs();
        String headC = head(b, 5);
        String how = commitTarget(e, target);
        type(e, keys);
        String[][] d = rows(e);
        out.println(id + "\t" + r0 + "\t" + w + "\t" + rW + "\t" + rT + "\t" + how + "\t" + rank(d, target) + "\t" + rank(d, w)
            + "\t" + String.format("%.2f\t%.2f", ms, mx) + "\t" + headA + "\t" + headC + "\t" + head(d, 5));
        out.flush();
        clear(e);
      }
    } finally { e.nativeDestroy(); }
    System.exit(0);
  }
}
