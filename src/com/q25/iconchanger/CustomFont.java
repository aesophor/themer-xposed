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

  /** @param sources the files to read; names what they will be called where they are kept */
  static CustomFont make(List<File> sources, List<String> names) throws IOException {
    CustomFont c = new CustomFont();
    boolean italicFile = false;
    List<List<OpenType.Face>> all = new ArrayList<>();
    for (File f : sources) {
      List<OpenType.Face> faces = OpenType.read(f);
      for (OpenType.Face a : faces) italicFile |= !a.han && a.italic;
      all.add(faces);
    }
    Set<String> titles = new LinkedHashSet<>();
    for (int i = 0; i < all.size(); i++) {
      c.files.add(names.get(i));
      for (OpenType.Face f : all.get(i)) {
        if (f.han) {
          String use = script(f);
          if (use == null) continue;
          c.add(use, names.get(i), f, f.italic, 100);
        } else if (f.latin) {
          c.add(LATIN, names.get(i), f, f.italic, 100);
          if (f.axes.containsKey("wdth")) c.add(CONDENSED, names.get(i), f, f.italic, 75);
          if (!italicFile && (f.axes.containsKey("slnt") || f.axes.containsKey("ital"))) c.add(LATIN, names.get(i), f, true, 100);
        } else continue;
        if (!f.italic) titles.add(f.name);
      }
    }
    if (c.entries.isEmpty()) throw new IOException("no Latin or Chinese letters in it");
    c.name = String.join(" + ", titles);
    return c;
  }

  /** Null for Hong Kong and Macau versions: they come in one file with the Taiwan one, which is used. */
  private static String script(OpenType.Face f) {
    if (f.postScript.matches(".*(HK|MO)(-.*)?")) return null;
    return f.postScript.matches(".*(SC|CN|GB|Hans)(-.*)?") ? SC : TC;
  }

  private void add(String use, String file, OpenType.Face f, boolean italic, int width) {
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
      e.file = file;
      e.index = f.index;
      e.weight = w;
      e.slant = italic ? 1 : 0;
      e.axes = axes.toString();
      boolean known = false;
      for (Entry o : entries) known |= o.use.equals(use) && o.weight == w && o.slant == e.slant;
      if (!known) entries.add(e);
    }
  }

  private static void axis(StringBuilder s, OpenType.Face f, String tag, float value) {
    float[] range = f.axes.get(tag);
    if (range == null) return;
    if (s.length() > 0) s.append(',');
    s.append('\'').append(tag).append("' ").append(Math.max(range[0], Math.min(range[2], value)));
  }

  boolean isLatin(String file) {
    for (Entry e : entries) if (e.file.equals(file) && e.use.equals(LATIN)) return true;
    return false;
  }

  boolean has(String use) {
    for (Entry e : entries) if (e.use.equals(use)) return true;
    return false;
  }

  /** For the preview, and to try the font before it is saved. */
  Typeface typeface(File dir) throws IOException {
    Typeface.CustomFallbackBuilder b = null;
    for (String use : new String[] {LATIN, TC, SC}) {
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
