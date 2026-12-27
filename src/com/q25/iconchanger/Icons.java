package com.q25.iconchanger;

import android.app.AndroidAppHelper;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XSharedPreferences;

/** Inside a hooked process: decides whether a drawable being loaded is an icon that has been changed. */
final class Icons {
  /** The changed app as installed now. Resource ids change with every app update, so they belong to one APK path. */
  private static final class Target {
    final String pkg, apk;
    final Set<Integer> ids = new HashSet<>();
    Target(String pkg, String apk) { this.pkg = pkg; this.apk = apk; }
  }
  private static final Target NONE = new Target("", "");

  /** Off for Smart Launcher: it has its own setting for non-adaptive icons, and takes adaptive ones apart. */
  static boolean adaptive = true;

  /**
   * Where the preferences are. Vector finds this through the module's APK, whose path changes with every update of this
   * app, so a process that keeps running after one could no longer find it. The folder itself stays the same.
   */
  private static File folder;

  private static Map<String, String> index;  // null until first read
  private static final Map<String, Icon> icons = new HashMap<>();
  private static final Map<String, Target> targets = new HashMap<>();
  /** ResourcesImpl -> the changed app it belongs to, or NONE. */
  private static final Map<Object, Target> owners = Collections.synchronizedMap(new WeakHashMap<>());
  private static Method getApkAssets, getAssetPath;
  private static Set<String> systemPaths;

  /** Called when the process starts, while the APK it was given is still there. */
  static synchronized void findFolder() {
    File f = new XSharedPreferences(Icon.PKG, Icon.INDEX).getFile().getParentFile();
    // If the APK can't be read, Vector gives this app's private folder, which no other process can read: ask again later.
    if (f != null && !f.getPath().startsWith("/data/data/")) folder = f;
  }

  private static XSharedPreferences prefs(String name) {
    return folder == null ? new XSharedPreferences(Icon.PKG, name) : new XSharedPreferences(new File(folder, name + ".xml"));
  }

  static synchronized void reload() {
    index = null;
    icons.clear();
    targets.clear();
    owners.clear();
  }

  /** ApplicationPackageManager.getDrawable */
  static synchronized Drawable forPackage(String pkg, int id, ApplicationInfo ai) {
    if (pkg == null || !index().containsKey(pkg)) return null;
    Target t = target(pkg, ai == null ? null : ai.sourceDir);
    if (t == null || !t.ids.contains(id)) return null;
    Icon i = icon(pkg);
    return i == null ? null : i.drawable(Resources.getSystem(), 0, adaptive);
  }

  /** ResourcesImpl.loadDrawable. Runs for every drawable in the process, so the common case is one map lookup. */
  static Drawable forResource(Object impl, AssetManager assets, Resources r, int id, int density) throws Exception {
    if (id >>> 24 != 0x7f) return null;  // framework or library resource
    Target t = owners.get(impl);
    if (t == NONE || t != null && !t.ids.contains(id)) return null;
    if (t == null) Hook.listen(AndroidAppHelper.currentApplication());
    synchronized (Icons.class) {
      if (t == null) {
        if (!index().isEmpty()) {
          if (AndroidAppHelper.currentApplication() == null) return null;  // too early to ask; try again next time
          t = owner(assets);
        }
        owners.put(impl, t == null ? NONE : t);
        if (t == null || !t.ids.contains(id)) return null;
      }
      Icon i = icon(t.pkg);
      return i == null ? null : i.drawable(r, density, adaptive);
    }
  }

  private static Target owner(AssetManager assets) throws Exception {
    if (getApkAssets == null) {
      getAssetPath = Class.forName("android.content.res.ApkAssets").getMethod("getAssetPath");
      getApkAssets = AssetManager.class.getMethod("getApkAssets");
      systemPaths = new HashSet<>();
      Object system = AssetManager.class.getMethod("getSystem").invoke(null);
      for (Object a : (Object[]) getApkAssets.invoke(system)) systemPaths.add((String) getAssetPath.invoke(a));
    }
    // The first APK after the framework's is the app; splits, libraries and overlays follow it.
    String apk = null;
    for (Object a : (Object[]) getApkAssets.invoke(assets)) {
      String p = (String) getAssetPath.invoke(a);
      if (!systemPaths.contains(p)) { apk = p; break; }
    }
    if (apk == null) return null;
    for (String pkg : index().keySet()) {
      // An updated app has a new path, always /data/app/~~x/<package>-y/base.apk.
      Target t = target(pkg, apk.contains("/" + pkg + "-") ? apk : null);
      if (t != null && t.apk.equals(apk)) return t;
    }
    return null;
  }

  /** @param apk where the app is known to be, or null to accept what was found earlier */
  private static Target target(String pkg, String apk) {
    Target t = targets.get(pkg);
    // The path is gone after an update, or after "uninstall updates" on a preinstalled app.
    if (t != null && (apk == null ? t.apk.isEmpty() || new File(t.apk).exists() : t.apk.equals(apk))) return t;
    Context c = AndroidAppHelper.currentApplication();
    if (c == null) return null;
    try {
      PackageManager pm = c.getPackageManager();
      ApplicationInfo ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS
          | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE);
      t = new Target(pkg, ai.sourceDir);
      t.ids.add(ai.icon);
      try {
        t.ids.add(ApplicationInfo.class.getField("roundIconRes").getInt(ai));
      } catch (ReflectiveOperationException e) { Hook.logOnce("roundIconRes: " + e); }
      // Launcher entries can have their own icon. Disabled ones too: apps with switchable icons use them.
      // Before the first unlock, activities are only listed if asked for with both direct boot flags.
      for (ResolveInfo ri : pm.queryIntentActivities(
          new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg),
          PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DIRECT_BOOT_AWARE
              | PackageManager.MATCH_DIRECT_BOOT_UNAWARE)) t.ids.add(ri.activityInfo.getIconResource());
      t.ids.remove(0);
      targets.put(pkg, t);
      return t;
    } catch (PackageManager.NameNotFoundException e) {  // uninstalled, or not visible to this process
      // Remembered, or every new Resources object would ask again. A reinstall is noticed by its new path.
      t = new Target(pkg, "");
      targets.put(pkg, t);
      return t;
    }
  }

  private static Map<String, String> index() {
    if (index == null) {
      Map<String, String> m = new HashMap<>();
      for (Map.Entry<String, ?> e : prefs(Icon.INDEX).getAll().entrySet())
        m.put(e.getKey(), String.valueOf(e.getValue()));
      index = m;
      Hook.log("custom icons: " + m.size());
    }
    return index;
  }

  private static Icon icon(String pkg) {
    Icon known = icons.get(pkg);
    if (!icons.containsKey(pkg) || known != null && known.bitmap.isRecycled()) {  // the app showing it may recycle it
      String png = prefs(Icon.file(pkg)).getString(Icon.KEY_PNG, null);
      Icon i = png == null ? null : Icon.decode(png, index().get(pkg));
      if (i == null) Hook.log("no image for " + pkg);
      icons.put(pkg, i);
    }
    return icons.get(pkg);
  }
}
