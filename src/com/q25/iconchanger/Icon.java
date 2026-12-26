package com.q25.iconchanger;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Region;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.util.Base64;

/** A custom icon, and the preference format shared by the app (writer) and the hooks (reader). */
final class Icon {
  static final String PKG = "com.q25.iconchanger";
  static final String PERMISSION = PKG + ".CHANGE";
  static final String ACTION = PKG + ".CHANGED";
  static final String EXTRA_PACKAGES = "packages";
  /** Preference file: package name -> MASK or PLAIN. */
  static final String INDEX = "icons";
  static final String MASK = "mask", PLAIN = "plain";
  /** Preference file per package, so a process only reads the icons it shows. PNG in Base64 under KEY_PNG. */
  static String file(String pkg) { return "icon_" + pkg; }
  static final String KEY_PNG = "png";

  final Bitmap bitmap;
  final boolean mask;

  Icon(Bitmap b, boolean mask) {
    bitmap = b;
    this.mask = mask;
    b.setDensity(b.getWidth() * 160 / 48);  // 48dp, the size of a normal launcher icon
  }

  /** Null if the image is damaged. */
  static Icon decode(String base64, String shape) {
    byte[] png;
    try { png = Base64.decode(base64, Base64.DEFAULT); } catch (IllegalArgumentException e) { return null; }
    Bitmap b = BitmapFactory.decodeByteArray(png, 0, png.length);
    return b == null ? null : new Icon(b, MASK.equals(shape));
  }

  /**
   * Always a new drawable: callers change bounds, tint and alpha. density 0 means the screen's.
   * @param adaptive the caller treats non-adaptive icons badly (see PlainIcon)
   */
  Drawable drawable(Resources r, int density, boolean adaptive) {
    if (!mask) return adaptive ? new PlainIcon(this, r, density) : setUp(new FullImage(r, bitmap), r, density);
    // An adaptive layer is 1.5x the visible area, so a 1/6 inset makes the image fill exactly that area.
    int edge = bitmap.getPixel(bitmap.getWidth() / 2, 0);
    return new AdaptiveIconDrawable(new ColorDrawable(edge >>> 24 == 255 ? edge : Color.WHITE),
        new InsetDrawable(image(r, density), 1 / 6f));
  }

  BitmapDrawable image(Resources r, int density) {
    return setUp(new BitmapDrawable(r, bitmap), r, density);
  }

  private static BitmapDrawable setUp(BitmapDrawable d, Resources r, int density) {
    d.setTargetDensity(density > 0 ? density : r.getDisplayMetrics().densityDpi);
    d.setFilterBitmap(true);
    return d;
  }

  static final int OUTLINE_PX = 96;
  private Path outline;
  /** Outline of the opaque part, in a square of OUTLINE_PX. */
  synchronized Path outline() {
    if (outline != null) return outline;
    int n = OUTLINE_PX;
    int[] px = new int[n * n];
    Bitmap.createScaledBitmap(bitmap, n, n, true).getPixels(px, 0, n, 0, 0, n, n);
    Region region = new Region();
    for (int y = 0; y < n; y++)
      for (int x = 0; x < n; x++) {
        int from = x;
        while (x < n && px[y * n + x] >>> 24 > 127) x++;
        if (x > from) region.op(from, y, x, y + 1, Region.Op.UNION);
      }
    return outline = region.getBoundaryPath();
  }
}
