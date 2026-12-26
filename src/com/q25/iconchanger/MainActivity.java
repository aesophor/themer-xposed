package com.q25.iconchanger;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;

/** Home screen: what can be themed. */
public final class MainActivity extends Activity {
  private TextView fontSummary;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    if (prefs(this, FontHook.PREFS) == null) {
      TextView t = new TextView(this);
      t.setText(R.string.inactive);
      t.setPadding(dp(16), dp(12), dp(16), dp(12));
      root.addView(t);
    }
    row(root, R.string.icons, IconsActivity.class).setText(R.string.icons_summary);
    fontSummary = row(root, R.string.font, FontActivity.class);
    setContentView(root);
  }

  @Override protected void onResume() {
    super.onResume();
    SharedPreferences p = prefs(this, FontHook.PREFS);
    String font = p == null ? "" : p.getString(FontHook.KEY_FONT, "");
    CustomFont custom = font.equals(FontHook.CUSTOM) ? CustomFont.saved(p) : null;
    fontSummary.setText(custom != null ? custom.name
        : getString(font.equals(FontHook.GSF) ? R.string.font_gsf : R.string.font_stock));
  }

  /** Null if the module isn't active: Vector allows world-readable preferences only for enabled modules. */
  @SuppressWarnings("deprecation")  // Vector moves these files to a folder the hooked processes can read
  static SharedPreferences prefs(Context c, String name) {
    try { return c.getSharedPreferences(name, Context.MODE_WORLD_READABLE); } catch (SecurityException e) { return null; }
  }

  /** Where Vector keeps our preferences. The system can read it at boot, before the phone is unlocked. */
  static File file(Context c, String name) throws ReflectiveOperationException {
    return (File) Context.class.getMethod("getSharedPreferencesPath", String.class).invoke(c, name);
  }

  /**
   * After a failed save: writes the old values, given in the editor. If that fails too, only Android's backup copy is
   * left on disk. The hooks don't know about it, so it gets its normal name back.
   */
  static void rollBack(Context c, String name, SharedPreferences.Editor old) {
    if (old.commit()) return;
    try {
      File f = file(c, name), backup = new File(f.getPath() + ".bak");
      if (!f.exists() && backup.exists() && !backup.renameTo(f)) throw new IOException("rename");
    } catch (Exception e) { Log.e("Q25IconChanger", "roll back " + name, e); }
  }

  /** @return the summary line */
  private TextView row(LinearLayout root, int title, Class<?> screen) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.VERTICAL);
    row.setPadding(dp(16), dp(14), dp(16), dp(14));
    TypedValue background = new TypedValue();
    getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
    row.setBackgroundResource(background.resourceId);
    TextView t = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_Medium);
    t.setText(title);
    row.addView(t);
    TextView summary = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_Small);
    row.addView(summary);
    row.setFocusable(true);  // the phone has a trackpad and keyboard
    row.setOnClickListener(v -> startActivity(new Intent(this, screen)));
    root.addView(row, new LinearLayout.LayoutParams(-1, -2));
    return summary;
  }

  private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
