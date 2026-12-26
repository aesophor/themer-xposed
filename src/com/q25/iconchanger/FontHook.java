package com.q25.iconchanger;

import android.os.SharedMemory;
import android.text.FontConfig;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Method;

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

  /** @return whether this process is system_server */
  static boolean install(ClassLoader loader, String apk) {
    Class<?> service;
    try {
      service = Class.forName("com.android.server.graphics.fonts.FontManagerService", false, loader);
    } catch (Throwable t) { return false; }
    XposedBridge.hookAllConstructors(service, new XC_MethodHook() {
      @Override protected void beforeHookedMethod(MethodHookParam p) {
        try { FontFile.keep(); } catch (Throwable t) { Hook.log("keep: " + t); }
      }
      @Override protected void afterHookedMethod(MethodHookParam p) {
        try { apply(service, p.thisObject, apk); } catch (Throwable t) {
          Hook.log("keeping the stock font: " + Log.getStackTraceString(t));
        }
      }
    });
    return true;
  }

  private static void apply(Class<?> service, Object fonts, String apk) throws Exception {
    XSharedPreferences prefs = new XSharedPreferences(Icon.PKG, PREFS);
    String choice = prefs.getString(KEY_FONT, null);
    if (!GSF.equals(choice) && !CUSTOM.equals(choice)) {
      FontFile.remove();
      Hook.log("font: stock");
      return;
    }
    if (!BootGuard.enter()) {
      Hook.log("the last boots did not finish: keeping the stock font");
      return;
    }
    Method getConfig = service.getDeclaredMethod("getSystemFontConfig");
    Method serialize = service.getDeclaredMethod("serializeFontMap", FontConfig.class);
    Method setMap = service.getDeclaredMethod("setSerializedFontMap", SharedMemory.class);
    getConfig.setAccessible(true);
    serialize.setAccessible(true);
    setMap.setAccessible(true);
    FontConfig config = (FontConfig) getConfig.invoke(fonts);
    if (CUSTOM.equals(choice)) {
      CustomFont font = CustomFont.fromJson(prefs.getString(CustomFont.KEY, ""));
      FontFile.custom(font.files, prefs.getFile().getParentFile());
      config = Fonts.custom(config, font, FontFile.DIR);
    } else config = Fonts.googleSansFlex(config, FontFile.flex(apk));
    Object map = serialize.invoke(null, config);
    if (map == null) throw new IllegalStateException("the font map could not be built");
    setMap.invoke(fonts, map);
    Hook.log("font: " + choice);
  }
}
