package com.q25.iconchanger;

import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.SharedMemory;
import android.system.OsConstants;
import android.text.FontConfig;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/**
 * Runs in system_server. FontManagerService builds one font map at boot and every app gets it at launch, so
 * replacing that map changes the font everywhere without touching the apps. On any error the stock map stays.
 */
final class FontHook {
  /** Preferences file and its keys. No font chosen means the stock one. */
  static final String PREFS = "font", KEY_FONT = "font", KEY_TIME = "time", GSF = "google-sans-flex", CUSTOM = "custom";

  private final Method getConfig, serialize, setMap;
  private final Object fonts;
  // What this boot uses. A choice made later needs a restart, also if Android builds its map again before.
  private final CustomFont custom;  // null for Google Sans Flex
  private final List<File> files;
  private boolean active = true;

  /** Null while the stock font is used. */
  private static volatile FontHook current;

  /** @return whether this process is system_server */
  static boolean install(ClassLoader loader, String apk) {
    Class<?> service;
    try {
      service = Class.forName("com.android.server.graphics.fonts.FontManagerService", false, loader);
    } catch (Throwable t) { return false; }
    XposedBridge.hookAllConstructors(service, new XC_MethodHook() {
      // There are two constructors, one calling the other, so this runs twice
      private boolean kept, started;
      @Override protected void beforeHookedMethod(MethodHookParam p) {
        if (kept) return;
        kept = true;
        keep();
      }
      @Override protected void afterHookedMethod(MethodHookParam p) {
        if (started) return;
        started = true;
        try { start(service, p, apk); } catch (Throwable t) { failed(t); }
      }
    });
    // Android builds the stock map again after a font update. The last two also delete font files.
    again(service, "update", false);
    again(service, "restart", true);
    again(service, "clearUpdates", true);
    return true;
  }

  private static void again(Class<?> service, String method, boolean deletes) {
    try {
      XposedBridge.hookAllMethods(service, method, new XC_MethodHook() {
        @Override protected void beforeHookedMethod(MethodHookParam p) { if (deletes && current != null) keep(); }
        @Override protected void afterHookedMethod(MethodHookParam p) {
          FontHook h = current;
          if (h == null) return;
          try {
            if (deletes) FontFile.restore();
            h.apply();
          } catch (Throwable t) { failed(t); }
        }
      });
    } catch (Throwable t) { Hook.log(method + " not hooked: " + t); }
  }

  private static void watchCrashes(ClassLoader loader) {
    // Java crashes. Arguments: event type, process record, process name, crash info
    watchCrashes(loader, "com.android.server.am.ActivityManagerService", "handleApplicationCrashInner", p -> {
      BootGuard.noticeHome();
      if ("crash".equals(p.args[0])) BootGuard.crashed(crashed(p));
    });
    // Native crashes, which Android doesn't report above for SystemUI, and hangs. Arguments: exit info, wait status, reason
    watchCrashes(loader, "com.android.server.am.AppExitInfoTracker", "updateExistingExitInfoRecordLocked", p -> {
      ApplicationExitInfo info = (ApplicationExitInfo) p.args[0];
      if (info == null || p.args[1] == null) return;
      int signal = (Integer) p.args[1] & 0x7f;
      int reason = info.getReason();
      if (CRASH_SIGNALS.contains(signal)
          || signal != 0 && (reason == ApplicationExitInfo.REASON_CRASH_NATIVE || reason == ApplicationExitInfo.REASON_ANR))
        BootGuard.crashed((String) ApplicationExitInfo.class.getMethod("getPackageName").invoke(info));  // a hidden method
    });
  }

  private static final Set<Integer> CRASH_SIGNALS = Set.of(OsConstants.SIGSEGV, OsConstants.SIGABRT, OsConstants.SIGBUS,
      OsConstants.SIGILL, OsConstants.SIGFPE, OsConstants.SIGTRAP, OsConstants.SIGSYS);

  private interface Watcher { void called(XC_MethodHook.MethodHookParam p) throws Exception; }

  private static void watchCrashes(ClassLoader loader, String type, String method, Watcher w) {
    try {
      int n = XposedBridge.hookAllMethods(Class.forName(type, false, loader), method, new XC_MethodHook() {
        @Override protected void beforeHookedMethod(MethodHookParam p) {
          try { w.called(p); } catch (Throwable t) { Hook.logOnce("crash: " + t); }
        }
      }).size();
      if (n == 0) Hook.log("not found: " + method);
    } catch (Throwable t) { Hook.log(method + " not hooked: " + t); }
  }

  /** The package, as a process can have any name. The record is missing if the process is already gone. */
  private static String crashed(XC_MethodHook.MethodHookParam p) {
    try {
      Field info = p.args[1].getClass().getDeclaredField("info");
      info.setAccessible(true);
      return ((ApplicationInfo) info.get(p.args[1])).packageName;
    } catch (Exception e) { return String.valueOf(p.args[2]); }
  }

  private static void keep() {
    try { FontFile.keep(); } catch (Throwable t) { Hook.log("keep: " + t); }
  }

  private static void failed(Throwable t) { Hook.log("keeping the stock font: " + Log.getStackTraceString(t)); }

  private static void start(Class<?> service, XC_MethodHook.MethodHookParam p, String apk) throws Exception {
    Context context = null;
    for (Object a : p.args) {
      if (a instanceof Context) context = (Context) a;
      if (Boolean.TRUE.equals(a)) {
        FontFile.remove();
        Hook.log("safe mode: stock font");
        return;
      }
    }
    XSharedPreferences prefs = new XSharedPreferences(Icon.PKG, PREFS);
    String choice = prefs.getString(KEY_FONT, null);
    if (!GSF.equals(choice) && !CUSTOM.equals(choice)) {
      FontFile.remove();
      BootGuard.remove();
      Hook.log("font: stock");
      return;
    }
    if (!BootGuard.enter(String.valueOf(prefs.getAll().get(KEY_TIME)))) {
      Hook.log("the phone had trouble with this font: keeping the stock one until one is chosen again");
      return;
    }
    FontHook h;
    try {
      h = load(service, p.thisObject, CUSTOM.equals(choice) ? prefs : null, apk);
      h.apply();
    } catch (Throwable t) {
      BootGuard.good();  // the stock font is used, so this start says nothing about the chosen one
      throw t;
    }
    current = h;
    watchCrashes(service.getClassLoader());
    BootGuard.watch(context, service.getClassLoader(), h::stop);
    Hook.log("font: " + choice);
  }

  /** @param prefs null for Google Sans Flex */
  private static FontHook load(Class<?> service, Object fonts, XSharedPreferences prefs, String apk) throws Exception {
    if (prefs == null) return new FontHook(service, fonts, null, List.of(FontFile.flex(apk)));
    CustomFont custom = CustomFont.fromJson(prefs.getString(CustomFont.KEY, ""));
    return new FontHook(service, fonts, custom, FontFile.custom(custom.files, prefs.getFile().getParentFile()));
  }

  private FontHook(Class<?> service, Object fonts, CustomFont custom, List<File> files) throws Exception {
    getConfig = service.getDeclaredMethod("getSystemFontConfig");
    serialize = service.getDeclaredMethod("serializeFontMap", FontConfig.class);
    setMap = service.getDeclaredMethod("setSerializedFontMap", SharedMemory.class);
    getConfig.setAccessible(true);
    serialize.setAccessible(true);
    setMap.setAccessible(true);
    this.fonts = fonts;
    this.custom = custom;
    this.files = files;
  }

  private synchronized void apply() throws Exception {
    if (!active) return;
    // Android would leave out a missing file without an error
    for (File f : files) if (f.length() == 0) throw new IOException("missing: " + f);
    FontConfig config = (FontConfig) getConfig.invoke(fonts);
    set(custom != null ? Fonts.custom(config, custom, FontFile.DIR) : Fonts.googleSansFlex(config, files.get(0)));
  }

  /** Gives apps started from now on the stock font. The files stay for the ones that are running. */
  private synchronized void stop() throws Exception {
    active = false;
    current = null;
    set((FontConfig) getConfig.invoke(fonts));
  }

  private void set(FontConfig config) throws Exception {
    Object map = serialize.invoke(null, config);
    if (map == null) throw new IllegalStateException("the font map could not be built");
    setMap.invoke(fonts, map);
  }
}
