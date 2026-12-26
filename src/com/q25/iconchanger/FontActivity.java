package com.q25.iconchanger;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.SystemFonts;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Chooses the system font. The font map is made at boot, so a change needs a restart. */
public final class FontActivity extends Activity {
  private static final int IMPORT = 1;
  private static final int MAX_FILES = 20;
  private static final String FILE_PREFIX = "font_";

  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private SharedPreferences prefs;  // null if the module isn't active
  private TextView status;
  private Button add, delete;  // delete is null if no font was imported

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    getActionBar().setDisplayHomeAsUpEnabled(true);
    prefs = MainActivity.prefs(this, FontHook.PREFS);
    show();
  }

  @Override protected void onDestroy() { super.onDestroy(); worker.shutdown(); }

  private void show() {
    RadioGroup group = new RadioGroup(this);
    group.setPadding(dp(16), dp(8), dp(16), dp(8));
    String chosen = prefs == null ? "" : prefs.getString(FontHook.KEY_FONT, "");
    option(group, "", chosen, getString(R.string.font_stock), new Typeface.Builder("/system/fonts/Roboto-Regular.ttf").build());
    option(group, FontHook.GSF, chosen, getString(R.string.font_gsf), new Typeface.Builder(getAssets(), "fonts/GoogleSansFlex.ttf").build());
    CustomFont custom = CustomFont.saved(prefs);
    if (custom != null) {
      Typeface face = null;
      try { face = custom.typeface(folder()); } catch (Exception e) { Log.e("Q25IconChanger", "preview", e); }
      option(group, FontHook.CUSTOM, chosen, custom.name, face);
    }
    group.setOnCheckedChangeListener((g, id) -> choose((String) g.findViewById(id).getTag()));

    add = new Button(this);
    add.setText(R.string.font_import);
    add.setEnabled(prefs != null);
    add.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), IMPORT));
    group.addView(add, new LinearLayout.LayoutParams(-2, -2));
    delete = null;
    if (custom != null) {
      delete = new Button(this);
      delete.setText(R.string.font_delete);
      delete.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage(getString(R.string.font_delete_ask, custom.name))
          .setPositiveButton(R.string.font_delete_confirm, (d, w) -> deleteFont())
          .setNegativeButton(android.R.string.cancel, null).show());
      group.addView(delete, new LinearLayout.LayoutParams(-2, -2));
    }
    status = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_Medium);
    status.setPadding(0, dp(8), 0, 0);
    group.addView(status);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(group);
    setContentView(scroll);
    showStatus();
  }

  private void option(RadioGroup group, String id, String chosen, String name, Typeface face) {
    RadioButton b = new RadioButton(this);
    b.setId(View.generateViewId());
    b.setTag(id);
    b.setText(name);
    b.setTextSize(18);
    b.setTypeface(face);
    b.setEnabled(prefs != null);
    b.setChecked(id.equals(chosen));
    group.addView(b, new LinearLayout.LayoutParams(-1, -2));
    TextView sample = new TextView(this);
    sample.setText(R.string.font_sample);
    sample.setTextSize(16);
    sample.setTypeface(face);
    sample.setPadding(dp(32), 0, 0, dp(12));
    group.addView(sample);
  }

  private void choose(String id) {
    SharedPreferences.Editor e = prefs.edit().putLong(FontHook.KEY_TIME, System.currentTimeMillis());
    if (id.isEmpty()) e.remove(FontHook.KEY_FONT); else e.putString(FontHook.KEY_FONT, id);
    if (!e.commit()) toast(getString(R.string.save_failed));
    showStatus();
  }

  /** The system has its own copy, so a font in use keeps working until the restart. */
  private void deleteFont() {
    SharedPreferences.Editor e = prefs.edit().remove(CustomFont.KEY);
    if (FontHook.CUSTOM.equals(prefs.getString(FontHook.KEY_FONT, "")))
      e.remove(FontHook.KEY_FONT).putLong(FontHook.KEY_TIME, System.currentTimeMillis());
    if (!e.commit()) { toast(getString(R.string.save_failed)); return; }
    try { clear(folder(), FILE_PREFIX); } catch (Exception x) { Log.e("Q25IconChanger", "font delete", x); }
    show();
  }

  private void showStatus() {
    status.setVisibility(View.VISIBLE);
    if (prefs == null) { status.setText(R.string.inactive); return; }
    if (applied()) { status.setVisibility(View.GONE); return; }
    long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
    boolean restarted = prefs.getLong(FontHook.KEY_TIME, 0) < boot;
    status.setText(restarted ? R.string.font_failed : R.string.font_restart);
  }

  /** Whether the font map this app was given at launch has the chosen font. */
  private boolean applied() {
    String chosen = prefs.getString(FontHook.KEY_FONT, ""), found = null;
    for (Font f : SystemFonts.getAvailableFonts())
      if (f.getFile() != null && FontFile.DIR.equals(f.getFile().getParentFile())) found = f.getFile().getName();
    if (found == null) return chosen.isEmpty();
    if (found.startsWith(FontFile.FLEX)) return chosen.equals(FontHook.GSF);
    CustomFont custom = CustomFont.saved(prefs);
    return chosen.equals(FontHook.CUSTOM) && custom != null && custom.files.contains(found);
  }

  /** Where Vector keeps our preferences. The system can read it at boot, before the phone is unlocked. */
  private File folder() throws Exception {
    return ((File) Context.class.getMethod("getSharedPreferencesPath", String.class).invoke(this, FontHook.PREFS)).getParentFile();
  }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    if (request != IMPORT || result != RESULT_OK || data == null || prefs == null) return;
    List<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null) {
      for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
    } else if (data.getData() != null) uris.add(data.getData());
    if (uris.isEmpty()) return;
    add.setEnabled(false);
    if (delete != null) delete.setEnabled(false);
    status.setVisibility(View.VISIBLE);
    status.setText(R.string.font_importing);
    worker.execute(() -> {
      String error = null;
      try { importFonts(uris); } catch (Throwable e) {  // also out of memory
        Log.e("Q25IconChanger", "font import", e);
        error = getString(R.string.import_failed, e.getMessage());
      }
      String message = error;
      runOnUiThread(() -> {
        if (message != null) toast(message);
        if (!isFinishing() && !isDestroyed()) show();
      });
    });
  }

  /** The font in use is only replaced once the new one was read, drawn and copied. */
  private void importFonts(List<Uri> uris) throws Exception {
    if (uris.size() > MAX_FILES) throw new IOException("more than " + MAX_FILES + " files");
    File temp = new File(getCacheDir(), "fonts"), folder = folder();
    clear(temp, "");
    temp.mkdirs();
    long time = System.currentTimeMillis();
    List<File> files = new ArrayList<>();
    List<String> names = new ArrayList<>();
    boolean saved = false;
    try {
      for (Uri uri : uris) {
        File f = new File(temp, FILE_PREFIX + time + "_" + files.size());
        try (InputStream in = getContentResolver().openInputStream(uri)) { FontFile.write(in, f); }
        files.add(f);
        names.add(f.getName());
      }
      CustomFont font = CustomFont.make(files, names);
      font.time = time;
      for (int i = 0; i < files.size(); i++) if (font.isLatin(names.get(i))) OpenType.fitLineHeight(files.get(i));
      tryOut(font.typeface(temp));
      for (File f : files) try (InputStream in = new java.io.FileInputStream(f)) { FontFile.write(in, new File(folder, f.getName())); }
      saved = prefs.edit().putString(CustomFont.KEY, font.toJson()).putString(FontHook.KEY_FONT, FontHook.CUSTOM)
          .putLong(FontHook.KEY_TIME, time).commit();
      if (!saved) throw new IOException("not saved");
    } finally {
      clear(temp, "");
      // The files of the font that isn't used any more, or of the one that failed
      File[] all = folder.listFiles();
      if (all != null) for (File f : all)
        if (f.getName().startsWith(FILE_PREFIX) && f.getName().startsWith(FILE_PREFIX + time) != saved) f.delete();
    }
  }

  /** Draws with the font in this app first: one that crashes the font library does it here, and is never used. */
  private void tryOut(Typeface face) throws IOException {
    Bitmap b = Bitmap.createBitmap(1000, 100, Bitmap.Config.ALPHA_8);
    Canvas c = new Canvas(b);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setTextSize(24);
    for (int weight = 100; weight <= 900; weight += 100) {
      for (boolean italic : new boolean[] {false, true}) {
        p.setTypeface(Typeface.create(face, weight, italic));
        c.drawText(getString(R.string.font_sample), 0, 50, p);
      }
    }
    if (p.measureText("Themer") <= 0) throw new IOException("nothing was drawn");
  }

  private static void clear(File dir, String prefix) {
    File[] files = dir.listFiles();
    if (files != null) for (File f : files) if (f.getName().startsWith(prefix)) f.delete();
  }

  private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
  private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
