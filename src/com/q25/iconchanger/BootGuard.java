package com.q25.iconchanger;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Stops a bad font from causing a boot loop: after 3 starts in a row where system_server died within
 * 90 seconds, one start uses the stock font.
 */
final class BootGuard {
  private static final File FILE = new File("/data/system/iconchanger_font_boots");
  private static final int LIMIT = 3;

  /** False if the module should stay off for this boot. The file's length is the count. */
  static boolean enter() {
    if (FILE.length() >= LIMIT) {
      FILE.delete();
      return false;
    }
    try (FileOutputStream os = new FileOutputStream(FILE, true)) {
      os.write('x');
      os.getFD().sync();
    } catch (Exception e) {
      Hook.log("boot guard is off: " + e);
    }
    Thread t = new Thread(() -> {
      try { Thread.sleep(90000); } catch (InterruptedException e) { return; }
      FILE.delete();
    }, "font-guard");
    t.setDaemon(true);
    t.start();
    return true;
  }
}
