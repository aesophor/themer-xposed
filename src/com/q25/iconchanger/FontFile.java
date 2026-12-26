package com.q25.iconchanger;

import android.system.Os;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** In system_server: puts the font files in Android's own folder for updated fonts, which all apps can read. */
final class FontFile {
  static final File DIR = new File("/data/fonts/files/~~iconchanger");
  /** At boot Android deletes what it doesn't know in that folder, so the files wait here meanwhile. */
  private static final File KEPT = new File("/data/fonts/config/iconchanger");
  static final String FLEX = "GoogleSansFlex-", ASSET = "assets/fonts/GoogleSansFlex.ttf";

  static void keep() {
    delete(KEPT);
    if (DIR.exists() && !DIR.renameTo(KEPT)) Hook.log("font files could not be kept: they are copied again");
  }

  static void restore() throws Exception {
    if (KEPT.exists() && !DIR.exists()) KEPT.renameTo(DIR);
    delete(KEPT);
    DIR.mkdirs();
    Os.chmod(DIR.getPath(), 0711);
  }

  static void remove() {
    delete(KEPT);
    delete(DIR);
  }

  private static void delete(File dir) {
    File[] files = dir.listFiles();
    if (files != null) for (File f : files) f.delete();
    dir.delete();
  }

  static File flex(String apk) throws Exception {
    restore();
    try (ZipFile zip = new ZipFile(apk)) {
      ZipEntry entry = zip.getEntry(ASSET);
      if (entry == null) throw new IOException(ASSET + " is missing in " + apk);
      // The checksum in the name makes a new font in an updated APK get a new file.
      File out = new File(DIR, FLEX + Long.toHexString(entry.getCrc()) + ".ttf");
      if (out.length() != entry.getSize()) try (InputStream in = zip.getInputStream(entry)) { write(in, out); }
      prune(Set.of(out.getName()));
      return out;
    }
  }

  /** File names have the time of the import in them, so another import gets new files. */
  static List<File> custom(List<String> names, File from) throws Exception {
    restore();
    List<File> files = new ArrayList<>();
    for (String n : names) {
      File in = new File(from, n), out = new File(DIR, n);
      if (in.length() == 0) throw new IOException("missing: " + in);
      if (out.length() != in.length()) try (InputStream s = new FileInputStream(in)) { write(s, out); }
      files.add(out);
    }
    prune(new HashSet<>(names));
    return files;
  }

  private static void prune(Set<String> keep) {
    File[] files = DIR.listFiles();
    if (files != null) for (File f : files) if (!keep.contains(f.getName())) f.delete();
  }

  static void write(InputStream in, File out) throws Exception {
    File tmp = new File(out.getPath() + ".tmp");
    try (FileOutputStream os = new FileOutputStream(tmp)) {
      in.transferTo(os);
      os.getFD().sync();
    }
    Os.chmod(tmp.getPath(), 0644);
    Os.rename(tmp.getPath(), out.getPath());
  }
}
