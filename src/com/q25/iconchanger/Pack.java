package com.q25.iconchanger;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An installed icon pack in the ADW/Nova format, which nearly all packs use:
 *   drawable.xml:  item drawable="name", every icon the pack offers
 *   appfilter.xml: item component="ComponentInfo{package/activity}" drawable="name", the icon meant for an app
 * Either file is in res/xml or in assets.
 */
final class Pack {
  private static final String[] ACTIONS = {"org.adw.launcher.THEMES", "com.novalauncher.THEME"};

  final String pkg;
  final Resources res;

  Pack(Context c, String pkg) throws PackageManager.NameNotFoundException {
    this.pkg = pkg;
    res = c.getPackageManager().getResourcesForApplication(pkg);
  }

  /** Package name -> label */
  static Map<String, String> installed(PackageManager pm) {
    Map<String, String> m = new LinkedHashMap<>();
    for (String a : ACTIONS)
      for (ResolveInfo ri : pm.queryIntentActivities(new Intent(a), 0))
        m.putIfAbsent(ri.activityInfo.packageName, ri.activityInfo.applicationInfo.loadLabel(pm).toString());
    return m;
  }

  /** Every icon name; those meant for the given app come first. */
  List<String> names(String app, List<String> suggested) throws Exception {
    Set<String> all = new LinkedHashSet<>();
    String prefix = "ComponentInfo{" + app + "/";
    read("appfilter", (component, drawable) -> {
      if (component != null && component.startsWith(prefix) && all.add(drawable)) suggested.add(drawable);
    });
    read("drawable", (component, drawable) -> all.add(drawable));
    return new ArrayList<>(all);
  }

  /**
   * The icons meant for each of the given apps, best first: the one for its launcher activity, then those for its
   * other activities, as packs often list an activity the app has since renamed.
   * @param launchers package name -> launcher activity
   */
  Map<String, Set<String>> matches(Map<String, String> launchers) throws Exception {
    Map<String, Set<String>> exact = new HashMap<>(), other = new HashMap<>();
    read("appfilter", (component, drawable) -> {
      if (component == null || !component.startsWith("ComponentInfo{") || !component.endsWith("}")) return;
      ComponentName c = ComponentName.unflattenFromString(component.substring(14, component.length() - 1));
      if (c == null || !launchers.containsKey(c.getPackageName())) return;
      (c.getClassName().equals(launchers.get(c.getPackageName())) ? exact : other)
          .computeIfAbsent(c.getPackageName(), k -> new LinkedHashSet<>()).add(drawable);
    });
    other.forEach((app, names) -> exact.computeIfAbsent(app, k -> new LinkedHashSet<>()).addAll(names));
    return exact;
  }

  private interface Item { void item(String component, String drawable); }

  private void read(String file, Item out) throws Exception {
    int id = res.getIdentifier(file, "xml", pkg);
    if (id != 0) { parse(res.getXml(id), out); return; }
    try (InputStream in = res.getAssets().open(file + ".xml")) {
      XmlPullParser x = XmlPullParserFactory.newInstance().newPullParser();
      x.setInput(in, null);
      parse(x, out);
    } catch (java.io.FileNotFoundException e) { /* a pack may have only one of the two */ }
  }

  private static void parse(XmlPullParser x, Item out) throws Exception {
    for (int e; (e = x.next()) != XmlPullParser.END_DOCUMENT; ) {
      if (e != XmlPullParser.START_TAG || !"item".equals(x.getName())) continue;
      String d = x.getAttributeValue(null, "drawable");
      if (d != null) out.item(x.getAttributeValue(null, "component"), d);
    }
  }

  /** null if the pack lists an icon it doesn't contain. */
  Bitmap bitmap(String name) {
    int id = res.getIdentifier(name, "drawable", pkg);
    if (id == 0) id = res.getIdentifier(name, "mipmap", pkg);
    if (id == 0) return null;
    Drawable d;
    try { d = res.getDrawable(id, null); } catch (Resources.NotFoundException e) { return null; }
    if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
    Bitmap b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
    d.setBounds(0, 0, 192, 192);
    d.draw(new Canvas(b));
    return b;
  }
}
