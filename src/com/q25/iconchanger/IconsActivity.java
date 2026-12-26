package com.q25.iconchanger;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.Collator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lists the installed apps; tap one to choose its icon. */
public final class IconsActivity extends Activity {
  private static final int MAX_PX = 384;
  private static final int IMAGE = 1, PACK = 2, EXPORT = 3, IMPORT = 4, RESET = 5;
  private static final String RESET_WORD = "RESET";  // the same in every language

  private static final class App {
    String pkg, label;
    Drawable original, custom;
  }

  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
  private final Adapter adapter = new Adapter();
  private SharedPreferences index;  // null if the module isn't active
  private EditText search;
  private String picking;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    getActionBar().setDisplayHomeAsUpEnabled(true);
    if (state != null) picking = state.getString("picking");
    try {
      index = prefs(Icon.INDEX);
    } catch (SecurityException e) { /* Vector allows world-readable preferences only for enabled modules */ }

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    if (index == null) {
      TextView t = new TextView(this);
      t.setText(R.string.inactive);
      t.setPadding(dp(16), dp(12), dp(16), dp(12));
      root.addView(t);
    }
    search = new EditText(this);
    search.setHint(R.string.search);
    search.setSingleLine();
    search.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void afterTextChanged(Editable s) { filter(); }
    });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(dp(12), 0, dp(12), 0);
    root.addView(search, lp);
    ListView list = new ListView(this);
    list.setAdapter(adapter);
    list.setOnItemClickListener((p, v, pos, id) -> { if (index != null) menu(shown.get(pos)); });
    root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
    worker.execute(this::load);
  }

  @Override protected void onDestroy() { super.onDestroy(); worker.shutdown(); }
  @Override protected void onSaveInstanceState(Bundle s) { super.onSaveInstanceState(s); s.putString("picking", picking); }

  @SuppressWarnings("deprecation")  // Vector moves these files to a folder the hooked processes can read
  private SharedPreferences prefs(String name) { return getSharedPreferences(name, Context.MODE_WORLD_READABLE); }

  private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  private void load() {
    PackageManager pm = getPackageManager();
    Map<String, App> found = new TreeMap<>();
    for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      ApplicationInfo ai = ri.activityInfo.applicationInfo;
      if (found.containsKey(ai.packageName)) continue;
      App a = new App();
      a.pkg = ai.packageName;
      a.label = ri.loadLabel(pm).toString();
      a.original = ri.loadIcon(pm);
      a.custom = custom(a.pkg);
      found.put(a.pkg, a);
    }
    List<App> l = new ArrayList<>(found.values());
    Collator c = Collator.getInstance();
    // Changed apps first
    l.sort((x, y) -> (x.custom == null) != (y.custom == null) ? (x.custom == null ? 1 : -1) : c.compare(x.label, y.label));
    runOnUiThread(() -> { all.clear(); all.addAll(l); filter(); });
  }

  private Drawable custom(String pkg) {
    if (index == null || !index.contains(pkg)) return null;
    String png = prefs(Icon.file(pkg)).getString(Icon.KEY_PNG, null);
    Icon i = png == null ? null : Icon.decode(png, index.getString(pkg, null));
    return i == null ? null : i.drawable(getResources(), 0, false);
  }

  private void filter() {
    String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
    shown.clear();
    for (App a : all) if (a.label.toLowerCase(Locale.ROOT).contains(q) || a.pkg.contains(q)) shown.add(a);
    adapter.notifyDataSetChanged();
  }

  private void menu(App a) {
    List<String> items = new ArrayList<>();
    List<Runnable> actions = new ArrayList<>();
    items.add(getString(R.string.pick));
    actions.add(() -> pick(a.pkg));
    for (Map.Entry<String, String> p : Pack.installed(getPackageManager()).entrySet()) {
      items.add(getString(R.string.pack, p.getValue()));
      actions.add(() -> {
        picking = a.pkg;
        startActivityForResult(new Intent(this, PackActivity.class).putExtra(PackActivity.EXTRA_PACK, p.getKey())
            .putExtra(PackActivity.EXTRA_APP, a.pkg).putExtra(Intent.EXTRA_TITLE, p.getValue() + " → " + a.label), PACK);
      });
    }
    if (index.contains(a.pkg)) {
      boolean mask = Icon.MASK.equals(index.getString(a.pkg, null));
      items.add(getString(mask ? R.string.shape_plain : R.string.shape_mask));
      actions.add(() -> {
        index.edit().putString(a.pkg, mask ? Icon.PLAIN : Icon.MASK).commit();
        changed(a.pkg);
      });
      items.add(getString(R.string.reset));
      actions.add(() -> {
        index.edit().remove(a.pkg).commit();
        prefs(Icon.file(a.pkg)).edit().clear().commit();
        changed(a.pkg);
      });
    }
    new AlertDialog.Builder(this).setTitle(a.label)
        .setItems(items.toArray(new String[0]), (d, which) -> actions.get(which).run()).show();
  }

  private void pick(String pkg) {
    picking = pkg;
    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), IMAGE);
  }

  @Override public boolean onCreateOptionsMenu(Menu m) {
    if (index == null) return false;
    m.add(0, EXPORT, 0, R.string.export_icons);
    m.add(0, IMPORT, 0, R.string.import_icons);
    m.add(0, RESET, 0, R.string.reset_all);
    return true;
  }

  @Override public boolean onOptionsItemSelected(MenuItem i) {
    if (i.getItemId() == EXPORT) {
      if (index.getAll().isEmpty()) { toast(getString(R.string.no_icons)); return true; }
      String name = "icon-changer-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(new Date()) + ".zip";
      startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
          .setType("application/zip").putExtra(Intent.EXTRA_TITLE, name), EXPORT);
    } else if (i.getItemId() == IMPORT) {
      // Some file providers don't know the type of a zip.
      startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
          .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip-compressed", "application/octet-stream"}), IMPORT);
    } else if (i.getItemId() == RESET) {
      if (index.getAll().isEmpty()) toast(getString(R.string.no_icons)); else askReset();
    } else return super.onOptionsItemSelected(i);
    return true;
  }

  /** The button stays disabled until the word is typed exactly. */
  private void askReset() {
    EditText word = new EditText(this);
    word.setHint(RESET_WORD);
    word.setSingleLine();
    // Makes keyboards type plain letters: a Chinese one would otherwise hold them back to compose a word.
    word.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    word.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_FORCE_ASCII | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    TextView title = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_DialogWindowTitle);
    title.setText(R.string.reset_all);
    TextView message = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_Small);
    message.setText(getString(R.string.reset_ask, index.getAll().size(), RESET_WORD));
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(24), dp(16), dp(24), 0);
    box.addView(title);
    box.addView(message);
    box.addView(word);
    // One scrolling part: above an on-screen keyboard only the word and the buttons fit on this short screen.
    ScrollView scroll = new ScrollView(this);
    scroll.addView(box);
    AlertDialog d = new AlertDialog.Builder(this).setView(scroll)
        .setPositiveButton(R.string.reset_confirm, (x, w) ->
            worker.execute(() -> apply(new TreeMap<>(), true, getString(R.string.reset_done))))
        .setNegativeButton(android.R.string.cancel, null).show();
    d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
    ok.setEnabled(false);
    word.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void afterTextChanged(Editable s) { ok.setEnabled(RESET_WORD.contentEquals(s)); }
    });
    word.requestFocus();
  }

  private void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

  private void exportTo(Uri uri) {
    boolean opened = false;
    try {
      Map<String, Backup.Entry> icons = new TreeMap<>();
      List<String> skipped = new ArrayList<>();  // damaged: one of these would make the whole file fail to import
      for (Map.Entry<String, ?> e : index.getAll().entrySet()) {
        byte[] png = null;
        try {
          png = Base64.decode(prefs(Icon.file(e.getKey())).getString(Icon.KEY_PNG, ""), Base64.DEFAULT);
        } catch (IllegalArgumentException x) { /* not Base64 */ }
        if (png != null && Backup.valid(png, MAX_PX)) icons.put(e.getKey(), new Backup.Entry((String) e.getValue(), png));
        else skipped.add(e.getKey());
      }
      // Made and read back in memory first, so a problem can't cost the user a file they chose to overwrite.
      ByteArrayOutputStream zip = new ByteArrayOutputStream();
      Backup.write(zip, icons);
      if (!Backup.read(new ByteArrayInputStream(zip.toByteArray()), MAX_PX).keySet().equals(icons.keySet())) throw new IOException("check");
      opened = true;
      try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) { zip.writeTo(out); }
      try (InputStream in = getContentResolver().openInputStream(uri)) {
        if (!Arrays.equals(in.readAllBytes(), zip.toByteArray())) throw new IOException("the file is incomplete");
      }
      toast(skipped.isEmpty() ? getString(R.string.exported, icons.size())
          : getString(R.string.exported_skipped, icons.size(), skipped.size(), TextUtils.join(", ", skipped)));
    } catch (Throwable e) {
      Log.e("Q25IconChanger", "export", e);
      if (opened) try { DocumentsContract.deleteDocument(getContentResolver(), uri); } catch (Exception x) { /* leaves a partial file */ }
      toast(getString(R.string.export_failed, e.getMessage()));
    }
  }

  private void importFrom(Uri uri) {
    try {
      Map<String, Backup.Entry> icons;
      try (InputStream in = getContentResolver().openInputStream(uri)) { icons = Backup.read(in, MAX_PX); }
      runOnUiThread(() -> {
        if (isFinishing() || isDestroyed()) return;
        String done = getString(R.string.imported, icons.size());
        new AlertDialog.Builder(this).setTitle(R.string.import_icons)
            .setMessage(getString(R.string.import_ask, icons.size(), index.getAll().size()))
            .setPositiveButton(R.string.import_merge, (d, w) -> worker.execute(() -> apply(icons, false, done)))
            .setNeutralButton(R.string.import_replace, (d, w) -> worker.execute(() -> apply(icons, true, done)))
            .setNegativeButton(android.R.string.cancel, null).show();
      });
    } catch (Throwable e) {  // also out of memory
      Log.e("Q25IconChanger", "import", e);
      toast(getString(R.string.import_failed, e.getMessage()));
    }
  }

  /**
   * Images first and the index last, in one write: the index is what makes the hooks look for an image.
   * If anything can't be saved, what was already written is put back.
   */
  private void apply(Map<String, Backup.Entry> icons, boolean replace, String done) {
    Map<String, ?> before = index.getAll();
    Set<String> removed = new TreeSet<>();
    if (replace) {
      removed.addAll(before.keySet());
      removed.removeAll(icons.keySet());
    }
    Set<String> changed = new TreeSet<>(icons.keySet());
    changed.addAll(removed);
    Map<String, String> old = new TreeMap<>();
    boolean saved = false;
    try {
      SharedPreferences.Editor edit = index.edit();
      for (Map.Entry<String, Backup.Entry> e : icons.entrySet()) {
        SharedPreferences p = prefs(Icon.file(e.getKey()));
        old.put(e.getKey(), p.getString(Icon.KEY_PNG, ""));
        edit.putString(e.getKey(), e.getValue().shape);
        save(p.edit().putString(Icon.KEY_PNG, Base64.encodeToString(e.getValue().png, Base64.NO_WRAP)));
      }
      for (String pkg : removed) edit.remove(pkg);
      save(edit);
      saved = true;
      for (String pkg : removed) prefs(Icon.file(pkg)).edit().clear().commit();
    } catch (Throwable t) {
      Log.e("Q25IconChanger", "apply", t);
      if (!saved) {
        for (Map.Entry<String, String> e : old.entrySet()) {
          SharedPreferences.Editor p = prefs(Icon.file(e.getKey())).edit();
          (e.getValue().isEmpty() ? p.clear() : p.putString(Icon.KEY_PNG, e.getValue())).commit();
        }
        SharedPreferences.Editor edit = index.edit();
        for (String pkg : changed)
          if (before.containsKey(pkg)) edit.putString(pkg, (String) before.get(pkg)); else edit.remove(pkg);
        edit.commit();
      }
    }
    notifyHooks(changed.toArray(new String[0]));
    load();
    toast(saved ? done : getString(R.string.save_failed));
  }

  private static void save(SharedPreferences.Editor e) throws IOException { if (!e.commit()) throw new IOException("not saved"); }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    if (request == EXPORT || request == IMPORT) {
      if (result != RESULT_OK || data == null || data.getData() == null || index == null) return;
      Uri uri = data.getData();
      worker.execute(() -> { if (request == EXPORT) exportTo(uri); else importFrom(uri); });
      return;
    }
    String pkg = picking;
    picking = null;
    if (result != RESULT_OK || data == null || pkg == null || index == null) return;
    worker.execute(() -> {
      try {
        Bitmap b = square(request == PACK
            ? new Pack(this, data.getStringExtra(PackActivity.EXTRA_PACK)).bitmap(data.getStringExtra(PackActivity.EXTRA_NAME))
            : decode(data.getData()));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, png);
        // The image first: the index is what makes the hooks look for it.
        if (!prefs(Icon.file(pkg)).edit().putString(Icon.KEY_PNG, Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)).commit()
            || !index.edit().putString(pkg, opaque(b) ? Icon.MASK : Icon.PLAIN).commit()) throw new java.io.IOException("write");
        runOnUiThread(() -> changed(pkg));
      } catch (Exception e) {
        Log.e("Q25IconChanger", "import", e);
        runOnUiThread(() -> Toast.makeText(this, getString(R.string.failed, e.getMessage()), Toast.LENGTH_LONG).show());
      }
    });
  }

  private Bitmap decode(Uri uri) throws java.io.IOException {
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, info, s) -> {
      d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      int w = info.getSize().getWidth(), h = info.getSize().getHeight(), m = Math.max(w, h);
      if (m > MAX_PX) d.setTargetSize(Math.max(1, w * MAX_PX / m), Math.max(1, h * MAX_PX / m));
    });
  }

  /** Centred on a transparent square, so it is never stretched, and at most MAX_PX. The source is left unchanged. */
  private static Bitmap square(Bitmap b) throws java.io.IOException {
    if (b == null) throw new java.io.IOException("no image");
    int w = b.getWidth(), h = b.getHeight(), n = Math.min(MAX_PX, Math.max(w, h));
    float k = (float) n / Math.max(w, h), x = (n - w * k) / 2, y = (n - h * k) / 2;
    Bitmap out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
    new Canvas(out).drawBitmap(b, null, new RectF(x, y, x + w * k, y + h * k), new Paint(Paint.FILTER_BITMAP_FLAG));
    return out;
  }

  /** A full square image gets the system icon shape; one with transparency already has its own shape. */
  private static boolean opaque(Bitmap b) {
    int n = b.getWidth(), clear = 0;
    int[] px = new int[n * n];
    b.getPixels(px, 0, n, 0, 0, n, n);
    for (int p : px) if (p >>> 24 < 250) clear++;
    return clear < px.length / 100;
  }

  /** One broadcast for all: each one makes every hooked process look up all changed apps again. */
  private void notifyHooks(String... pkgs) {
    sendBroadcast(new Intent(Icon.ACTION).putExtra(Icon.EXTRA_PACKAGES, pkgs).addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
  }

  private void changed(String pkg) {
    notifyHooks(pkg);
    for (App a : all) if (a.pkg.equals(pkg)) a.custom = custom(pkg);
    adapter.notifyDataSetChanged();
  }

  private final class Adapter extends BaseAdapter {
    @Override public int getCount() { return shown.size(); }
    @Override public Object getItem(int i) { return shown.get(i); }
    @Override public long getItemId(int i) { return i; }
    @Override public View getView(int i, View v, ViewGroup parent) {
      if (v == null) {
        LinearLayout row = new LinearLayout(IconsActivity.this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        row.addView(new ImageView(IconsActivity.this), dp(40), dp(40));
        TextView t = new TextView(IconsActivity.this, null, 0, android.R.style.TextAppearance_DeviceDefault_Medium);
        t.setPadding(dp(16), 0, 0, 0);
        row.addView(t);
        v = row;
      }
      App a = shown.get(i);
      ((ImageView) ((ViewGroup) v).getChildAt(0)).setImageDrawable(a.custom != null ? a.custom : a.original);
      ((TextView) ((ViewGroup) v).getChildAt(1)).setText(a.custom == null ? a.label : a.label + "  ·  " + getString(R.string.changed));
      return v;
    }
  }
}
