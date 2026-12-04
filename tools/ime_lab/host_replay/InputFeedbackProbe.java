import com.kingzcheung.xime.rime.RimeEngine;
import java.io.File;
import java.util.Arrays;

/** User feedback inputs, with raw input, preedit, ranks and backspace preserved in the log. No learning. */
public final class InputFeedbackProbe {
  static void show(RimeEngine e, String label, String target) {
    String[][] rows = e.nativeInspectCandidates(100);
    int rank = -1;
    for (int i = 0; i < rows.length; i++) if (rows[i][0].equals(target)) { rank = i + 1; break; }
    System.out.println(label + " snapshot=" + Arrays.toString(e.nativePinyinEditSnapshot()) +
        " target=" + target + " rank=" + rank + " candidates=" +
        Arrays.deepToString(Arrays.copyOf(rows, Math.min(rows.length, 20))));
  }
  public static void main(String[] args) throws Exception {
    boolean windows = new File(args[0], "librime_jni.dll").isFile();
    if (windows) System.load(new File(args[0], "onnxruntime.dll").getAbsolutePath());
    System.load(new File(args[0], windows ? "librime_jni.dll" : "librime_jni.so").getAbsolutePath());
    RimeEngine e = new RimeEngine();
    e.nativeInitialize(args[1], args[1]);
    try {
      if (!e.nativeCreateSession()) throw new AssertionError("No session");
      for (String schema : new String[]{"t9_pinyin", "rime_ice"}) {
        if (!e.nativeSwitchSchema(schema)) throw new AssertionError("Missing schema: " + schema);
        e.nativeSetOption("ascii_mode", false);
        e.nativeSetOption("emoji", false);
        e.nativeSetOption("traditionalization", false);
        e.nativeSetOption("_cyime_datetime_off", true);
        for (boolean mixed : new boolean[]{false, true}) {
          e.nativeSetOption("cyime_mixed_input", mixed);
          for (String[] c : new String[][]{{"guangh", "广告"}, {"guangga", "广告"},
              {"woxianzaidazi", "我现在打字"}, {"shouxuan", "首选"}, {"sj", "睡觉"}, {"shuijiao", "睡觉"}}) {
            e.nativeT9ClearComposition(1); e.nativeSetInput(""); e.nativeT9FlushRimeInput();
            String code = schema.equals("t9_pinyin") ? DateCandidateSwitchProbe.digits(c[0]) : c[0];
            String label = schema + " mixed=" + mixed + " pinyin=" + c[0];
            for (char k : code.toCharArray()) {
              DateCandidateSwitchProbe.type(e, String.valueOf(k));
              show(e, label + " key=" + k, c[1]);
            }
            Thread.sleep(200);
            e.nativeRefineT9Sentences(); show(e, label + " settled", c[1]);
            e.nativeProcessKey(0xff08, 0); e.nativeT9FlushRimeInput();
            show(e, label + " delete", c[1]);
          }
        }
      }
    } finally { e.nativeDestroy(); }
  }
}
