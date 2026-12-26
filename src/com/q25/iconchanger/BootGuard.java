package com.q25.iconchanger;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.SystemClock;
import android.os.UserManager;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Stops a bad font from making the phone unusable:
 * after 3 starts in a row that ended within 90 seconds, the stock font is used. That includes normal restarts on purpose:
 * with a font that can't be read but doesn't crash, restarting is all the user can do;
 * if SystemUI or the launcher crashes or hangs 3 times soon after a start, the stock font is put back at once.
 * Either way it stays until a font is chosen again.
 */
final class BootGuard {
  /** One digit, the starts that did not finish, then the time the font was chosen: another choice starts at 0. */
  private static final File FILE = new File("/data/system/iconchanger_font_boots");
  private static final String SYSTEM_UI = "com.android.systemui";
  private static final int LIMIT = 3;
  private static final long CHECK = 5000, SLOW_CHECK = 60000, STABLE = 90000, WATCH = 600000;

  interface Stop { void run() throws Exception; }

  /** Package -> when it crashed, in the time since boot. Also the lock. */
  private static final Map<String, Deque<Long>> crashes = new HashMap<>();
  /** SystemUI and every launcher seen: when one the user installed crashes, Android can forget that it was the default. */
  private static final Set<String> watched = new HashSet<>(Set.of(SYSTEM_UI));
  private static volatile Context context;
  private static ClassLoader loader;
  private static String choice;

  /**
   * False if the stock font should be used.
   * @param time when the font was chosen
   */
  static boolean enter(String time) {
    choice = time;
    String s = read();
    int count = s.length() > 1 && s.substring(1).equals(time) ? s.charAt(0) - '0' : 0;
    if (count >= LIMIT) return false;
    write(count + 1);
    return true;
  }

  private static String read() {
    try { return FILE.exists() ? Files.readString(FILE.toPath()) : ""; } catch (Exception e) { return ""; }
  }

  /** Only the digit if possible, which also works when the storage is full. */
  private static synchronized void write(int count) {
    boolean same = read().endsWith(choice);
    try (RandomAccessFile f = new RandomAccessFile(FILE, "rw")) {
      if (!same) f.setLength(0);
      f.write((same ? "" + count : count + choice).getBytes(StandardCharsets.UTF_8));
      f.getFD().sync();
    } catch (Exception e) { Hook.logOnce("boot guard is off: " + e); }
  }

  /** The start went well, or says nothing about the font. */
  static void good() { write(0); }

  static void remove() { FILE.delete(); }

  /** Also called before Android handles a crash, while the default launcher is still known. */
  static void noticeHome() {
    String home = context == null ? "" : home();
    if (!home.isEmpty()) synchronized (crashes) { watched.add(home); }
  }

  /** Can be called with Android's locks held, so it only takes a note. */
  static void crashed(String process) {
    int colon = process.indexOf(':');
    synchronized (crashes) {
      Deque<Long> times = crashes.computeIfAbsent(colon < 0 ? process : process.substring(0, colon), k -> new ArrayDeque<>());
      times.add(SystemClock.elapsedRealtime());
      if (times.size() > LIMIT) times.remove();
      crashes.notifyAll();
    }
  }

  /** @param stop puts the stock font back */
  static void watch(Context c, ClassLoader system, Stop stop) {
    context = c;
    loader = system;
    Thread t = new Thread(() -> {
      try { run(stop); } catch (InterruptedException e) { /* the count stays */ }
    }, "font-guard");
    t.setDaemon(true);
    t.start();
  }

  private static void run(Stop stop) throws InterruptedException {
    long start = SystemClock.elapsedRealtime(), unlocked = 0;
    boolean finished = false, bad = false;
    // The launcher only runs after the first unlock, which can be hours later
    while (bad || !finished || unlocked == 0 || SystemClock.elapsedRealtime() - unlocked < WATCH) {
      if (unlocked == 0 && unlocked()) unlocked = SystemClock.elapsedRealtime();
      noticeHome();  // for a launcher that only hangs
      long now, last;
      synchronized (crashes) {
        now = SystemClock.elapsedRealtime();
        if (!looping(now)) crashes.wait(finished ? SLOW_CHECK : CHECK);
        now = SystemClock.elapsedRealtime();
        bad |= looping(now);  // for good: this start must not count as one that went well
        last = start;
        for (String p : watched) if (crashes.containsKey(p)) last = Math.max(last, crashes.get(p).peekLast());
      }
      if (bad) {
        if (stopped(stop)) return;
        Thread.sleep(CHECK);
        continue;
      }
      if (!finished && now - last >= STABLE && booted()) {
        finished = true;
        good();
      }
    }
  }

  private static boolean stopped(Stop stop) {
    write(LIMIT);  // first, so the next start uses the stock font whatever happens here
    try {
      stop.run();
      Hook.log("SystemUI or the launcher keeps crashing: back to the stock font until one is chosen again");
      return true;
    } catch (Throwable t) {
      Hook.logOnce("stock font not restored, trying again: " + t);
      return false;
    }
  }

  private static boolean looping(long now) {
    for (String p : watched) {
      Deque<Long> times = crashes.get(p);
      if (times != null && times.size() >= LIMIT && now - times.peekFirst() < WATCH) return true;
    }
    return false;
  }

  /** Empty if not known yet. While the phone is locked it is a stand-in, part of Settings, which doesn't count. */
  private static String home() {
    long caller = Binder.clearCallingIdentity();  // else asked as the app that crashed, which may not see it
    try {
      ResolveInfo r = context.getPackageManager().resolveActivity(
          new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
      return r == null || r.activityInfo.name.endsWith(".FallbackHome") ? "" : r.activityInfo.packageName;
    } catch (Throwable t) { return ""; } finally { Binder.restoreCallingIdentity(caller); }
  }

  private static boolean unlocked() {
    try { return context.getSystemService(UserManager.class).isUserUnlocked(); } catch (Throwable t) { return false; }
  }

  /** Asks this system_server: the property stays 1 when only system_server restarts. */
  private static boolean booted() {
    try {
      Class<?> type = Class.forName("android.app.ActivityManagerInternal", false, loader);
      Object am = Class.forName("com.android.server.LocalServices", false, loader).getMethod("getService", Class.class).invoke(null, type);
      return am != null && (Boolean) type.getMethod("isBooted").invoke(am);
    } catch (Exception e) { Hook.logOnce("isBooted: " + e); }
    try {
      return "1".equals(Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "sys.boot_completed"));
    } catch (Exception e) { return true; }
  }
}
