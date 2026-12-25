package com.q25.iconchanger;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;

/**
 * For Smart Launcher, which evens out the size of apps' own icons but not of icon pack icons. It draws the icon over a
 * whole square bitmap, measures the visible part, and if that is large, draws it again, smaller and centred, on another
 * bitmap of the same size. That second draw is recognised here and done at full size, so the image looks like the same
 * icon chosen in Smart Launcher itself. Other small draws (e.g. on a coloured plate) have no full draw of that size first.
 */
final class FullImage extends BitmapDrawable {
  private int measured;  // size of the last bitmap the image was drawn over completely

  FullImage(Resources r, Bitmap b) {
    super(r, b);
    measured = b.getWidth();  // at this size it measures the image itself, without drawing it
  }

  @Override public void draw(Canvas c) {
    Rect b = getBounds();
    int n = c.getWidth();
    if (c.isHardwareAccelerated() || n != c.getHeight() || b.width() != b.height()) { super.draw(c); return; }
    if (b.left == 0 && b.top == 0 && b.width() == n) measured = n;
    else if (n == measured && b.left > 0 && b.left == b.top && Math.abs(b.left + b.right - n) <= 1) {
      Rect old = new Rect(b);
      setBounds(0, 0, n, n);
      super.draw(c);
      setBounds(old);
      return;
    }
    super.draw(c);
  }
}
