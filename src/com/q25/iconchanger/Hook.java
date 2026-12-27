package com.q25.iconchanger;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/**
 * Android has no central icon service: each process that shows an app's icon loads it from that app's APK. So the
 * hooks run in the processes that show icons (the module's scope), not in the apps whose icon is changed.
 *   ApplicationPackageManager.getDrawable: Settings, dialogs. It has its own cache, so it is hooked separately.
 *   ResourcesImpl.loadDrawable: launchers and recents, which open the app's Resources themselves.
 * The system font is separate: see FontHook.
 * Hook bodies never throw: a crash here would crash-loop SystemUI.
 */
public final class Hook implements IXposedHookZygoteInit, IXposedHookLoadPackage {
  private static final Set<String> logged = ConcurrentHashMap.newKeySet();
  /** LauncherApps objects with callbacks: one per Context, so they are collected as they are used. */
  private static final Set<Object> launcherApps = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
  private static final ThreadLocal<Boolean> busy = new ThreadLocal<>();
  private static boolean installed;
  private static String modulePath;

  @Override public void initZygote(StartupParam p) { modulePath = p.modulePath; }

  @Override public void handleLoadPackage(LoadPackageParam lp) {
    if (lp.packageName.equals(Icon.PKG)) return;
    synchronized (Hook.class) {
      if (installed) return;
      installed = true;
      if (FontHook.install(lp.classLoader, modulePath)) return;  // system_server: only the font is changed there
      Icons.adaptive = !lp.packageName.equals("ginlemon.flowerfree");
    }
    try { Icons.findFolder(); } catch (Throwable t) { log("folder: " + t); }  // the hooks work without it
    try {
      Class<?> impl = Class.forName("android.content.res.ResourcesImpl");
      Method getAssets = impl.getMethod("getAssets");
      int res = XposedBridge.hookAllMethods(impl, "loadDrawable", new Guarded() {
        @Override Drawable find(MethodHookParam p) throws Exception {
          return Icons.forResource(p.thisObject, (AssetManager) getAssets.invoke(p.thisObject),
              (Resources) p.args[0], (Integer) p.args[2], (Integer) p.args[3]);
        }
      }).size();
      int pm = XposedBridge.hookAllMethods(Class.forName("android.app.ApplicationPackageManager"), "getDrawable", new Guarded() {
        @Override Drawable find(MethodHookParam p) {
          return Icons.forPackage((String) p.args[0], (Integer) p.args[1], (ApplicationInfo) p.args[2]);
        }
      }).size();
      int cb = XposedBridge.hookAllMethods(LauncherApps.class, "registerCallback", new XC_MethodHook() {
        @Override protected void beforeHookedMethod(MethodHookParam p) { launcherApps.add(p.thisObject); }
      }).size();
      int app = XposedBridge.hookAllMethods(Instrumentation.class, "callApplicationOnCreate", new XC_MethodHook() {
        @Override protected void beforeHookedMethod(MethodHookParam p) {
          listen((Application) p.args[0]);
        }
      }).size();
      log("loaded in " + lp.processName + ": resources=" + res + " pm=" + pm + " callbacks=" + cb + " app=" + app);
    } catch (Throwable t) { log("install failed: " + t); }
  }

  private abstract static class Guarded extends XC_MethodHook {
    abstract Drawable find(MethodHookParam p) throws Exception;
    @Override protected void beforeHookedMethod(MethodHookParam p) {
      if (busy.get() != null) return;  // a drawable loaded by our own code
      busy.set(true);
      try {
        Drawable d = find(p);
        if (d != null) p.setResult(d);
      } catch (Throwable t) { logOnce("icon: " + t); } finally { busy.remove(); }
    }
  }

  private static volatile boolean listening;
  /** Called when the application starts, and again from the drawable hook in case that was missed. */
  static void listen(Application a) {
    if (listening || a == null) return;
    synchronized (launcherApps) {
      if (listening) return;
      try {
        register(a);
        listening = true;
        log("listening in " + Application.getProcessName());
      } catch (Throwable t) { logOnce("listen: " + t); }
    }
  }

  private static void register(Application a) {
    a.registerReceiver(new BroadcastReceiver() {
      @Override public void onReceive(Context c, Intent i) {
        try { changed(c, i.getStringArrayExtra(Icon.EXTRA_PACKAGES)); } catch (Throwable t) { logOnce("changed: " + t); }
      }
    }, new IntentFilter(Icon.ACTION), Icon.PERMISSION, null, Context.RECEIVER_EXPORTED);
  }

  private static void changed(Context c, String[] pkgs) throws Exception {
    Icons.reload();
    if (pkgs == null) return;
    // Launchers keep their own icon cache. Telling them the app changed makes them load its icon again.
    Field f = LauncherApps.class.getDeclaredField("mAppsChangedListener");
    f.setAccessible(true);
    Field callbacks = LauncherApps.class.getDeclaredField("mCallbacks");
    callbacks.setAccessible(true);
    int n = 0;
    for (Object la : new ArrayList<>(launcherApps)) {
      if (((List<?>) callbacks.get(la)).isEmpty()) continue;  // all unregistered since
      Object listener = f.get(la);
      Method m = Class.forName("android.content.pm.IOnAppsChangedListener")
          .getMethod("onPackageChanged", UserHandle.class, String.class);
      for (String pkg : pkgs) m.invoke(listener, Process.myUserHandle(), pkg);
      n++;
    }
    log("changed " + (pkgs.length == 1 ? pkgs[0] : pkgs.length + " apps") + ", launcher callbacks told: " + n);
    if (n > 0) return;
    // Settings and others keep loaded icons in memory. If this process is only cached (nothing on screen, no service),
    // Android may end it at any time; ending it now makes it start fresh. Delayed: receiving this counts as activity.
    new Handler(Looper.getMainLooper()).postDelayed(() -> {
      ActivityManager.RunningAppProcessInfo s = new ActivityManager.RunningAppProcessInfo();
      ActivityManager.getMyMemoryState(s);
      if (s.importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED) Process.killProcess(Process.myPid());
    }, 1500);
  }

  static void log(String s) { XposedBridge.log("Q25IconChanger: " + s); }
  static void logOnce(String s) { if (logged.add(s)) log(s); }
}
