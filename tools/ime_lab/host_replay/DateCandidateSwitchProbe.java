import com.kingzcheung.xime.rime.RimeEngine;
import java.io.File;
import java.util.Arrays;

/** Real translators: the Android datetime option must disable shortcuts as well as word hints. */
public final class DateCandidateSwitchProbe {
  static final String DIGITS = "22233344455566677778889999";
  static String digits(String text) {
    StringBuilder out = new StringBuilder();
    for (char c : text.toCharArray()) out.append(DIGITS.charAt(c - 'a'));
    return out.toString();
  }
  static void type(RimeEngine e, String code) throws Exception {
    for (char c : code.toCharArray()) {
      long start = System.nanoTime();
      if (!e.nativeProcessKey(c, 0)) throw new AssertionError("Rejected key: " + c);
      e.nativeT9FlushRimeInput();
      long left = 50_000_000L - (System.nanoTime() - start);
      if (left > 0) Thread.sleep(left / 1_000_000L, (int)(left % 1_000_000L));
    }
  }
  static void check(RimeEngine e, String schema, String code, boolean enabled) throws Exception {
    boolean nine = schema.equals("t9_pinyin");
    if (nine) e.nativeT9ClearComposition(1);
    e.nativeSetInput("");
    e.nativeT9FlushRimeInput();
    e.nativeSetOption("_cyime_datetime_off", !enabled);
    type(e, code);
    String[][] rows = e.nativeInspectCandidates(500);
    boolean generated = Arrays.stream(rows).anyMatch(row ->
        row[2].matches("(date|time|week|datetime|timestamp|lunar|date_hint|cyime_datetime).*|^$") &&
        !row[0].isEmpty());
    System.out.println(schema + " code=" + code + " enabled=" + enabled + " generated=" + generated +
        " candidates=" + Arrays.deepToString(Arrays.copyOf(rows, Math.min(rows.length, 6))));
    if (generated != enabled) throw new AssertionError(schema + "/" + code + " generated=" + generated +
        " count=" + rows.length + " snapshot=" + Arrays.toString(e.nativePinyinEditSnapshot()));
    if (code.equals(nine ? "75" : "sj") &&
        Arrays.stream(rows).noneMatch(row -> row[0].equals("睡觉")))
      throw new AssertionError("sj must retain 睡觉 as an ordinary selectable candidate");
  }
  public static void main(String[] args) throws Exception {
    boolean windows = new File(args[0], "librime_jni.dll").isFile();
    if (windows) System.load(new File(args[0], "onnxruntime.dll").getAbsolutePath());
    System.load(new File(args[0], windows ? "librime_jni.dll" : "librime_jni.so").getAbsolutePath());
    RimeEngine e = new RimeEngine();
    e.nativeInitialize(args[1], args[1]);
    try {
      if (!new File(args[1], "build/rime_ice.schema.yaml").isFile()) {
        e.nativeStartMaintenance(true);
        long until = System.currentTimeMillis() + 1_200_000;
        while (e.nativeIsMaintaining()) {
          if (System.currentTimeMillis() > until) throw new AssertionError("Deployment timeout");
          Thread.sleep(100);
        }
      }
      if (!e.nativeCreateSession()) throw new AssertionError("No session");
      for (String schema : new String[]{"rime_ice", "t9_pinyin"}) {
        if (!e.nativeSwitchSchema(schema)) throw new AssertionError("Missing schema: " + schema);
        e.nativeSetOption("ascii_mode", false);
        e.nativeSetOption("emoji", false);
        e.nativeSetOption("traditionalization", false);
        String[] codes = schema.equals("t9_pinyin")
            ? new String[]{"75", "7474", "97", "38", "87", "666454"}
            : new String[]{"sj", "rq", "xq", "dt", "ts", "nl", "rqzh", "rqen"};
        for (boolean enabled : new boolean[]{false, true, false})
          for (String code : codes) check(e, schema, code, enabled);
      }
    } finally { e.nativeDestroy(); }
  }
}
