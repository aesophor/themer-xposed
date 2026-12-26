package com.q25.iconchanger;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** An imported font: one or more files that together give the Latin letters and, if there is a file for it, Chinese. */
final class CustomFont {
  /** What a file is used for. Chinese is split by script, as the same character can look different. */
  static final String LATIN = "latin", CONDENSED = "condensed", TC = "tc", SC = "sc";
  /** Preference key: this class as JSON. */
  static final String KEY = "custom";

  static final class Entry {
    String use, file, axes;
    int index, weight, slant;
  }

  String name = "";
  long time;
  final List<String> files = new ArrayList<>();
  final List<Entry> entries = new ArrayList<>();

  /** A face and the name of its file. */
  private static final class Source {
    final String file;
    final OpenType.Face face;
    Source(String file, OpenType.Face face) { this.file = file; this.face = face; }
  }

  /** @param sources the files to read; names what they will be called where they are kept */
  static CustomFont make(List<File> sources, List<String> names) throws IOException {
    CustomFont c = new CustomFont();
    List<Source> latin = new ArrayList<>(), condensed = new ArrayList<>(), simplified = new ArrayList<>(), other = new ArrayList<>();
    for (int i = 0; i < sources.size(); i++) {
      c.files.add(names.get(i));
      for (OpenType.Face f : OpenType.read(sources.get(i))) {
        Source s = new Source(names.get(i), f);
        if (f.han) (region(f) == SIMPLIFIED ? simplified : other).add(s);
        else if (f.latin) {
          latin.add(s);
          if (width(f, 75) < 85) condensed.add(s);  // not semi-condensed
        }
      }
    }
    latin = family(latin, 100);
    condensed = family(condensed, 75);
    // Without a normal one, all condensed text would be e.g. bold: better the stock font
    if (condensed.stream().noneMatch(CustomFont::normal)) condensed.clear();
    // The most fitting first, the others for weights it lacks. Foreign ones only if there is nothing else.
    other.sort(Comparator.comparingInt(s -> region(s.face)));
    if (!simplified.isEmpty() || !other.isEmpty() && region(other.get(0).face) != FOREIGN) other.removeIf(s -> region(s.face) == FOREIGN);
    // Next to a Traditional font, one that doesn't say what it is for is the Simplified one, e.g. MiSans and MiSansTC
    if (simplified.isEmpty() && !other.isEmpty() && region(other.get(0).face) != UNKNOWN)
      for (Source s : other) if (region(s.face) == UNKNOWN) simplified.add(s);

    Set<String> titles = new LinkedHashSet<>();
    c.addLatin(LATIN, latin, 100, titles);
    c.addLatin(CONDENSED, condensed, 75, titles);
    for (Source s : other) c.add(TC, s, s.face.italic, 100, titles);
    for (Source s : simplified) c.add(SC, s, s.face.italic, 100, titles);
    if (c.entries.isEmpty()) throw new IOException("no Latin or Chinese letters in it");
    c.name = String.join(" + ", titles);
    return c;
  }

  /** One width class. A bold file this close still goes with a regular one: some fonts have the class set wrong. */
  private static final float WIDTH_STEP = 12.5f;

  /**
   * The sources that go together, as e.g. a condensed bold would look odd next to a regular one. The regular one closest
   * to the wanted width decides; those most like it come first, as the first of each style is used.
   */
  private static List<Source> family(List<Source> all, float wanted) {
    Source base = null;
    for (Source s : all) {
      if (base == null || normal(s) && !normal(base) || normal(s) == normal(base)
          && Math.abs(width(s.face, wanted) - wanted) < Math.abs(width(base.face, wanted) - wanted)) base = s;
    }
    List<Source> family = new ArrayList<>();
    if (base == null) return family;
    float width = width(base.face, wanted);
    for (Source s : all) if (Math.abs(width(s.face, wanted) - width) <= WIDTH_STEP) family.add(s);
    family.sort(Comparator.comparingDouble(s -> Math.abs(width(s.face, wanted) - width)));
    return family;
  }

  /** Whether it can be used for ordinary text: upright, and not too light or bold. */
  private static boolean normal(Source s) {
    float[] range = s.face.axes.get("wght");
    float weight = range == null ? s.face.weight : Math.max(range[0], Math.min(range[2], 400));
    return !s.face.italic && Math.abs(weight - 400) <= 100;
  }

  /** The width in percent the font has when asked for the wanted one. */
  private static float width(OpenType.Face f, float wanted) {
    float[] range = f.axes.get("wdth");
    return range == null ? f.width : Math.max(range[0], Math.min(range[2], wanted));
  }

  /** Where a font with Chinese characters is made for. Apart from SIMPLIFIED, lower is better for Traditional Chinese. */
  private static final int SIMPLIFIED = -1, TAIWAN = 0, HONG_KONG = 1, UNKNOWN = 2, FOREIGN = 3;

  /** Names end like NotoSansTC-Bold, NotoSansCJKtc-Bold or, for Source Han Sans in Korean, SourceHanSansK-Bold. */
  private static int region(OpenType.Face f) {
    String n = f.postScript;
    // Founder's names end in the character set, and HK in them is not Hong Kong: FZLTXHK--GBK1-0, FZLTXHB--B51-0
    if (n.contains("--GB")) return SIMPLIFIED;
    if (n.contains("--B5")) return TAIWAN;
    if (n.matches(".*(SC|CN|GB|Hans|CJKsc)(VF)?([-_].*)?")) return SIMPLIFIED;
    if (n.matches(".*(TC|TW|CNS|Hant|CJKtc)(VF)?([-_].*)?")) return TAIWAN;
    if (n.matches(".*(HK|HC|MO|CJKhk)(VF)?([-_].*)?")) return HONG_KONG;
    // Without a region in the name, Source Han and Hiragino are the Japanese ones
    if (n.matches(".*(JP|KR|CJKjp|CJKkr|SourceHan(Sans|Serif|Mono)(HW)?K?)(VF)?([-_].*)?|Hira.*")) return FOREIGN;
    return UNKNOWN;
  }

  private void addLatin(String use, List<Source> sources, int width, Set<String> titles) {
    boolean italicFile = false;
    for (Source s : sources) italicFile |= s.face.italic;
    for (Source s : sources) {
      add(use, s, s.face.italic, width, titles);
      if (!italicFile && (s.face.axes.containsKey("slnt") || s.face.axes.containsKey("ital"))) add(use, s, true, width, titles);
    }
  }

  private void add(String use, Source s, boolean italic, int width, Set<String> titles) {
    OpenType.Face f = s.face;
    float[] wght = f.axes.get("wght");
    for (int w = wght == null ? f.weight : 100; w <= (wght == null ? f.weight : 900); w += 100) {
      StringBuilder axes = new StringBuilder();
      axis(axes, f, "wght", w);
      axis(axes, f, "wdth", width);
      axis(axes, f, "opsz", 17);  // drawn for normal text, which is most of what a phone shows
      if (italic) {
        axis(axes, f, "slnt", -10);
        axis(axes, f, "ital", 1);
      }
      Entry e = new Entry();
      e.use = use;
      e.file = s.file;
      e.index = f.index;
      e.weight = w;
      e.slant = italic ? 1 : 0;
      e.axes = axes.toString();
      boolean known = false;
      for (Entry o : entries) known |= o.use.equals(use) && o.weight == w && o.slant == e.slant;
      if (known) continue;
      entries.add(e);
      if (!f.italic) titles.add(f.name);
    }
  }

  private static void axis(StringBuilder s, OpenType.Face f, String tag, float value) {
    float[] range = f.axes.get(tag);
    if (range == null) return;
    if (s.length() > 0) s.append(',');
    s.append('\'').append(tag).append("' ").append(Math.max(range[0], Math.min(range[2], value)));
  }

  boolean isLatin(String file) {
    for (Entry e : entries) if (e.file.equals(file) && (e.use.equals(LATIN) || e.use.equals(CONDENSED))) return true;
    return false;
  }

  boolean has(String use) {
    for (Entry e : entries) if (e.use.equals(use)) return true;
    return false;
  }

  /** For the preview, and to try the font before it is saved. */
  Typeface typeface(File dir, boolean condensed) throws IOException {
    Typeface.CustomFallbackBuilder b = null;
    // As in the system: without a file for Latin letters they stay Roboto, even if the Chinese font has them
    String latin = condensed ? CONDENSED : LATIN;
    if (!has(latin)) b = new Typeface.CustomFallbackBuilder(
        new FontFamily.Builder(new Font.Builder(new File("/system/fonts/Roboto-Regular.ttf")).build()).build());
    for (String use : new String[] {latin, TC, SC}) {
      FontFamily.Builder family = null;
      for (Entry e : entries) {
        if (!e.use.equals(use)) continue;
        Font f = new Font.Builder(new File(dir, e.file)).setTtcIndex(e.index).setWeight(e.weight).setSlant(e.slant)
            .setFontVariationSettings(e.axes).build();
        if (family == null) family = new FontFamily.Builder(f); else family.addFont(f);
      }
      if (family == null) continue;
      if (b == null) b = new Typeface.CustomFallbackBuilder(family.build()); else b.addCustomFallback(family.build());
    }
    return b.setSystemFallback("sans-serif").build();
  }

  String toJson() throws JSONException {
    JSONArray list = new JSONArray();
    for (Entry e : entries)
      list.put(new JSONObject().put("use", e.use).put("file", e.file).put("index", e.index)
          .put("weight", e.weight).put("slant", e.slant).put("axes", e.axes));
    return new JSONObject().put("name", name).put("time", time).put("files", new JSONArray(files)).put("fonts", list).toString();
  }

  static CustomFont fromJson(String s) throws JSONException {
    JSONObject o = new JSONObject(s);
    CustomFont c = new CustomFont();
    c.name = o.getString("name");
    c.time = o.getLong("time");
    JSONArray files = o.getJSONArray("files"), list = o.getJSONArray("fonts");
    for (int i = 0; i < files.length(); i++) c.files.add(new File(files.getString(i)).getName());
    for (int i = 0; i < list.length(); i++) {
      JSONObject f = list.getJSONObject(i);
      Entry e = new Entry();
      e.use = f.getString("use");
      e.file = new File(f.getString("file")).getName();
      e.index = f.getInt("index");
      e.weight = f.getInt("weight");
      e.slant = f.getInt("slant");
      e.axes = f.getString("axes");
      c.entries.add(e);
    }
    return c;
  }

  /** Null if none was imported. */
  static CustomFont saved(SharedPreferences p) {
    String s = p == null ? null : p.getString(KEY, null);
    try { return s == null ? null : fromJson(s); } catch (JSONException e) { return null; }
  }
}
