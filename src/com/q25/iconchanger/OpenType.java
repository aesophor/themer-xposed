package com.q25.iconchanger;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads what we need from a font file in plain Java, before the system's font library sees it. Rejects files that are
 * cut off, not fonts, in a format Android can't draw, or shaped like an attack on CVE-2025-27363 (FreeType up to 2.13.0).
 * It can't recognise an attack on a flaw nobody has published.
 */
final class OpenType {
  static final class Face {
    int index, weight = 400;
    /** Percent of the normal width. For a variable font see the wdth axis. */
    float width = 100;
    boolean italic, latin, han;
    String name = "", postScript = "";
    /** Axis tag -> min, default, max. Empty if the font isn't variable. */
    final Map<String, float[]> axes = new HashMap<>();
  }

  /** Real fonts build a glyph from a few others. CVE-2025-27363 needs tens of thousands. */
  private static final int MAX_COMPONENTS = 256;
  private static final int LATIN = 'g', HAN = 0x7684;
  /** OS/2 width classes 1 to 9 in percent. */
  private static final float[] WIDTHS = {50, 62.5f, 75, 87.5f, 100, 112.5f, 125, 150, 200};
  // Roboto's line height, as parts of the em
  private static final double ASCENT = 1900 / 2048.0, DESCENT = -500 / 2048.0;

  static List<Face> read(File file) throws IOException {
    try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
      ByteBuffer b = f.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, f.length());
      List<Face> faces = new ArrayList<>();
      for (int start : starts(b)) {
        Map<String, int[]> t = tables(b, start);
        checkGlyphs(b, t);
        Face face = face(b, t);
        face.index = faces.size();
        faces.add(face);
      }
      return faces;
    } catch (IndexOutOfBoundsException e) { throw new IOException("damaged font file"); }
  }

  /**
   * Gives every face in the file Roboto's line height, so text isn't clipped in tight layouts. Then checks the file again,
   * as tables can overlap and the bytes written here could have changed a glyph.
   */
  static void fitLineHeight(File file) throws IOException {
    try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
      ByteBuffer b = f.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, f.length());
      for (int start : starts(b)) {
        Map<String, int[]> t = tables(b, start);
        int upm = u16(b, t.get("head")[0] + 18), hhea = t.get("hhea")[0];
        short up = (short) Math.round(upm * ASCENT), down = (short) Math.round(upm * DESCENT);
        b.putShort(hhea + 4, up).putShort(hhea + 6, down).putShort(hhea + 8, (short) 0);
        int[] os2 = t.get("OS/2");
        if (os2 != null && os2[1] >= 78) b.putShort(os2[0] + 68, up).putShort(os2[0] + 70, down).putShort(os2[0] + 72, (short) 0);
      }
    } catch (IndexOutOfBoundsException e) { throw new IOException("damaged font file"); }
    read(file);
  }

  /**
   * Refuses glyphs made of too many others (CVE-2025-27363). Also refuses a glyph index FreeType would have to repair, as
   * it could then read other glyphs than the ones checked here.
   */
  private static void checkGlyphs(ByteBuffer b, Map<String, int[]> t) throws IOException {
    int[] glyf = t.get("glyf"), loca = t.get("loca");
    if (glyf == null && loca == null) return;
    if (glyf == null || loca == null) throw new IOException("damaged font file");
    boolean wide = u16(b, t.get("head")[0] + 50) != 0;
    int count = u16(b, t.get("maxp")[0] + 4);
    if (loca[1] < (count + 1L) * (wide ? 4 : 2)) throw new IOException("damaged font file");
    // Every entry, also those past the glyph count
    long last = 0;
    for (int i = 0; i < loca[1] / (wide ? 4 : 2); i++) {
      long at = wide ? b.getInt(loca[0] + 4 * i) & 0xffffffffL : 2L * u16(b, loca[0] + 2 * i);
      if (i <= count && (at < last || at > glyf[1])) throw new IOException("damaged font file");
      last = at;
      if (at + 10 <= glyf[1]) checkGlyph(b, glyf[0] + (int) at);
    }
  }

  private static void checkGlyph(ByteBuffer b, int at) throws IOException {
    if (b.getShort(at) >= 0) return;  // an outline, not made of other glyphs
    at += 10;
    int flags, n = 0;
    do {
      if (++n > MAX_COMPONENTS) throw new IOException("blocked, looks like an attack (CVE-2025-27363)");
      flags = u16(b, at);
      at += 4 + ((flags & 1) != 0 ? 4 : 2) + ((flags & 8) != 0 ? 2 : (flags & 0x40) != 0 ? 4 : (flags & 0x80) != 0 ? 8 : 0);
    } while ((flags & 0x20) != 0);
  }

  private static int u16(ByteBuffer b, int at) { return b.getShort(at) & 0xffff; }
  private static float fixed(ByteBuffer b, int at) { return b.getInt(at) / 65536f; }
  private static String tag(ByteBuffer b, int at) {
    return "" + (char) (b.get(at) & 0xff) + (char) (b.get(at + 1) & 0xff) + (char) (b.get(at + 2) & 0xff) + (char) (b.get(at + 3) & 0xff);
  }

  /** Where each font of the file begins: a collection (.ttc) has several. */
  private static int[] starts(ByteBuffer b) throws IOException {
    if (!tag(b, 0).equals("ttcf")) return new int[] {0};
    int n = b.getInt(8);
    if (n < 1 || n > 64) throw new IOException("damaged font file");
    int[] s = new int[n];
    for (int i = 0; i < n; i++) s[i] = b.getInt(12 + 4 * i);
    return s;
  }

  /** Table tag -> offset, length. */
  private static Map<String, int[]> tables(ByteBuffer b, int start) throws IOException {
    int type = b.getInt(start);
    if (type != 0x00010000 && type != 0x4f54544f && type != 0x74727565) throw new IOException("not a TTF, OTF or TTC font");
    Map<String, int[]> t = new HashMap<>();
    int n = u16(b, start + 4);
    for (int i = 0; i < n; i++) {
      int at = start + 12 + 16 * i, offset = b.getInt(at + 8), length = b.getInt(at + 12);
      if (offset < 0 || length < 0 || (long) offset + length > b.capacity()) throw new IOException("damaged font file");
      // Two tables with one name: FreeType might use the one that wasn't checked
      if (t.put(tag(b, at), new int[] {offset, length}) != null) throw new IOException("damaged font file");
    }
    for (String need : new String[] {"head", "hhea", "hmtx", "maxp", "cmap", "name"})
      if (!t.containsKey(need)) throw new IOException("damaged font file: no " + need);
    if (!t.containsKey("CFF ") && !t.containsKey("CFF2") && !(t.containsKey("glyf") && t.containsKey("loca")))
      throw new IOException("Android can't draw this font format");
    int upm = u16(b, t.get("head")[0] + 18);
    if (upm < 16 || upm > 16384) throw new IOException("damaged font file");
    return t;
  }

  private static Face face(ByteBuffer b, Map<String, int[]> t) {
    Face f = new Face();
    f.italic = (u16(b, t.get("head")[0] + 44) & 2) != 0;
    int[] os2 = t.get("OS/2");
    if (os2 != null) {
      int w = u16(b, os2[0] + 4);
      f.weight = Math.max(100, Math.min(900, w < 10 ? w * 100 : w));
      f.italic |= (u16(b, os2[0] + 62) & 0x201) != 0;
      int width = u16(b, os2[0] + 6);
      if (width >= 1 && width <= 9) f.width = WIDTHS[width - 1];
    }
    int[] fvar = t.get("fvar");
    if (fvar != null) {
      int first = fvar[0] + u16(b, fvar[0] + 4), n = u16(b, fvar[0] + 8), size = u16(b, fvar[0] + 10);
      for (int i = 0; i < n; i++) {
        int at = first + i * size;
        f.axes.put(tag(b, at), new float[] {fixed(b, at + 4), fixed(b, at + 8), fixed(b, at + 12)});
      }
    }
    names(b, t.get("name")[0], f);
    // Some condensed fonts don't set the width class
    if (f.width == 100 && f.postScript.matches(".*(Condensed|Compressed|Narrow).*"))
      f.width = f.postScript.matches(".*Semi-?(Condensed|Narrow).*") ? 87.5f : 75;
    int cmap = t.get("cmap")[0], n = u16(b, cmap + 2);
    for (int i = 0; i < n; i++) {
      int platform = u16(b, cmap + 4 + 8 * i), sub = cmap + b.getInt(cmap + 8 + 8 * i);
      if (platform != 0 && platform != 3) continue;
      f.latin |= has(b, sub, LATIN);
      f.han |= has(b, sub, HAN);
    }
    return f;
  }

  private static void names(ByteBuffer b, int name, Face f) {
    int n = u16(b, name + 2), strings = name + u16(b, name + 4), best = 0;
    for (int i = 0; i < n; i++) {
      int at = name + 6 + 12 * i, platform = u16(b, at), id = u16(b, at + 6);
      if (id != 1 && id != 16 && id != 6 || platform == 3 && u16(b, at + 4) != 0x409) continue;
      byte[] s = new byte[u16(b, at + 8)];
      for (int k = 0; k < s.length; k++) s[k] = b.get(strings + u16(b, at + 10) + k);
      String text = new String(s, platform == 1 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16BE);
      if (id == 6) f.postScript = text;
      else if (id > best) { best = id; f.name = text; }
    }
  }

  private static boolean has(ByteBuffer b, int sub, int c) {
    int format = u16(b, sub);
    if (format == 12) {
      int n = b.getInt(sub + 12);
      for (int i = 0; i < n; i++) {
        int at = sub + 16 + 12 * i;
        if (c >= b.getInt(at) && c <= b.getInt(at + 4)) return true;
      }
    } else if (format == 4) {
      int segments = u16(b, sub + 6) / 2;
      for (int i = 0; i < segments; i++) {
        int end = u16(b, sub + 14 + 2 * i);
        if (c > end) continue;
        return c >= u16(b, sub + 16 + 2 * segments + 2 * i);
      }
    }
    return false;
  }
}
