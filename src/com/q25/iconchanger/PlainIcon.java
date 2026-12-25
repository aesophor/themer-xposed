package com.q25.iconchanger;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;

/**
 * An image drawn exactly as it is, but typed as an adaptive icon. Settings and other system apps (AOSP iconloader,
 * BaseIconFactory) shrink any other icon and put it on a white plate; an adaptive one they just draw.
 */
final class PlainIcon extends AdaptiveIconDrawable {
  private final Icon icon;
  private final Resources res;
  private final int density;
  private final Drawable image;

  PlainIcon(Icon icon, Resources res, int density) {
    super(new ColorDrawable(Color.TRANSPARENT), new InsetDrawable(icon.image(res, density), 1 / 6f));
    this.icon = icon;
    this.res = res;
    this.density = density;
    image = icon.image(res, density);
  }

  @Override public void draw(Canvas c) {
    image.setBounds(getBounds());
    image.draw(c);
  }

  /** The iconloader draws a shadow of this shape under the icon, so it is the image's own outline. */
  @Override public Path getIconMask() {
    // Its IconNormalizer instead derives one scale for all adaptive icons from it: that needs the system's shape.
    for (StackTraceElement e : new Throwable().getStackTrace())
      if (e.getClassName().endsWith("IconNormalizer")) return super.getIconMask();
    Path p = new Path();
    Matrix m = new Matrix();
    m.setScale(getBounds().width() / (float) Icon.OUTLINE_PX, getBounds().height() / (float) Icon.OUTLINE_PX);
    m.postTranslate(getBounds().left, getBounds().top);
    icon.outline().transform(m, p);
    return p;
  }

  @Override public void setAlpha(int a) { image.setAlpha(a); invalidateSelf(); }
  @Override public int getAlpha() { return image.getAlpha(); }
  @Override public void setColorFilter(ColorFilter f) { image.setColorFilter(f); invalidateSelf(); }
  @Override public ColorFilter getColorFilter() { return image.getColorFilter(); }
  @Override public void setTintList(ColorStateList t) { image.setTintList(t); invalidateSelf(); }
  @Override public void setTintBlendMode(BlendMode m) { image.setTintBlendMode(m); invalidateSelf(); }
  @Override public Drawable mutate() { return this; }  // shares only the bitmap, which never changes

  @Override public ConstantState getConstantState() {
    return new ConstantState() {
      @Override public Drawable newDrawable() { return new PlainIcon(icon, res, density); }
      @Override public int getChangingConfigurations() { return 0; }
    };
  }
}
