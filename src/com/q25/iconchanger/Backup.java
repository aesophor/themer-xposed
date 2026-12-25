package com.q25.iconchanger;

import android.graphics.BitmapFactory;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** The exported file: a zip with settings.json (package name -> shape) and icons/PACKAGE.png. */
final class Backup {
  static final class Entry {
    final String shape;
    final byte[] png;
    Entry(String shape, byte[] png) { this.shape = shape; this.png = png; }
  }

  private static final String SETTINGS = "settings.json", DIR = "icons/", EXT = ".png";
  private static final int VERSION = 1;
  // Limits for reading: the file can come from anywhere, and the hooked system processes decode these images.
  private static final int MAX_FILE = 1 << 20, MAX_TOTAL = 64 << 20, MAX_FILES = 2000;

  static void write(OutputStream out, Map<String, Entry> icons) throws IOException, JSONException {
    JSONObject shapes = new JSONObject();
    for (Map.Entry<String, Entry> e : icons.entrySet()) shapes.put(e.getKey(), e.getValue().shape);
    ZipOutputStream zip = new ZipOutputStream(out);
    zip.putNextEntry(new ZipEntry(SETTINGS));
    zip.write(new JSONObject().put("version", VERSION).put("icons", shapes).toString(2).getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
    for (Map.Entry<String, Entry> e : icons.entrySet()) {
      zip.putNextEntry(new ZipEntry(DIR + e.getKey() + EXT));
      zip.write(e.getValue().png);
      zip.closeEntry();
    }
    zip.finish();
    out.flush();
  }

  static boolean valid(byte[] png, int maxPx) {
    if (png.length > MAX_FILE) return false;
    BitmapFactory.Options o = new BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    BitmapFactory.decodeByteArray(png, 0, png.length, o);
    if (o.outWidth < 1 || o.outWidth > maxPx || o.outHeight != o.outWidth) return false;
    o.inJustDecodeBounds = false;
    return BitmapFactory.decodeByteArray(png, 0, png.length, o) != null;
  }

  /** Everything is checked before anything is returned, so a damaged file changes nothing. */
  static Map<String, Entry> read(InputStream in, int maxPx) throws IOException, JSONException {
    Map<String, byte[]> files = new HashMap<>();
    int total = 0;
    ZipInputStream zip = new ZipInputStream(in);
    for (ZipEntry z; (z = zip.getNextEntry()) != null; ) {
      String n = z.getName();
      if (!n.equals(SETTINGS) && !(n.startsWith(DIR) && n.endsWith(EXT))) continue;
      ByteArrayOutputStream b = new ByteArrayOutputStream();
      byte[] buf = new byte[16384];
      for (int r; (r = zip.read(buf)) > 0; ) {
        b.write(buf, 0, r);
        if (b.size() > MAX_FILE || (total += r) > MAX_TOTAL) throw new IOException("too large: " + n);
      }
      files.put(n, b.toByteArray());
      if (files.size() > MAX_FILES) throw new IOException("too many files");
    }
    byte[] settings = files.get(SETTINGS);
    if (settings == null) throw new IOException("no " + SETTINGS);
    JSONObject json = new JSONObject(new String(settings, StandardCharsets.UTF_8));
    if (json.getInt("version") > VERSION) throw new IOException("made by a newer version");
    JSONObject shapes = json.getJSONObject("icons");
    Map<String, Entry> icons = new TreeMap<>();
    for (Iterator<String> i = shapes.keys(); i.hasNext(); ) {
      String pkg = i.next(), shape = shapes.getString(pkg);
      if (!pkg.matches("[A-Za-z0-9_.]{1,223}")) throw new IOException("bad package name");  // it becomes a file name
      if (!shape.equals(Icon.MASK) && !shape.equals(Icon.PLAIN)) throw new IOException("bad shape: " + pkg);
      byte[] png = files.get(DIR + pkg + EXT);
      if (png == null) throw new IOException("no image: " + pkg);
      if (!valid(png, maxPx)) throw new IOException("bad image: " + pkg);
      icons.put(pkg, new Entry(shape, png));
    }
    return icons;
  }
}
