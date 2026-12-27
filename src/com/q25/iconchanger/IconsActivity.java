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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Lists the installed apps; tap one to choose its icon. */
public final class IconsActivity extends Activity {
  private static final int MAX_PX = 384;
  private static final int PACK_PX = 192;  // smaller, as the hooked processes keep every icon they show in memory
  private static final int IMAGE = 1, PACK = 2, EXPORT = 3, IMPORT = 4, RESET = 5, APPLY_PACK = 6;
  private static final String RESET_WORD = "RESET", APPLY_WORD = "APPLY";  // the same in every language

  private static final class App {
    String pkg, label;
    Drawable original, custom;
  }

  /** One for all: after a rotation the new activity loads its list once the old one's work is saved. */
  private static final ExecutorService worker = Executors.newSingleThreadExecutor();
  /** For files the user chose, e.g. in the cloud: one that hangs must not hold up the worker. */
  private static final ExecutorService files = Executors.newCachedThreadPool();
  private static IconsActivity current;  // main thread only
  // Choices are numbered: an image that loads slowly must not replace what was chosen, and saved, after it.
  private static final AtomicLong number = new AtomicLong();
  // The last choice saved per app, and for all. Only used on the worker.
  private static final Map<String, Long> saved = new HashMap<>();
  private static long savedForAll;
  private final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
  private final Adapter adapter = new Adapter();
  private SharedPreferences index;  // null if the module isn't active
  private EditText search;
  private String picking;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    current = this;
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

  @Override protected void onStart() { super.onStart(); current = this; }

  @Override protected void onDestroy() {
    super.onDestroy();
    if (current == this) current = null;
  }

  @Override protected void onSaveInstanceState(Bundle s) { super.onSaveInstanceState(s); s.putString("picking", picking); }

  @SuppressWarnings("deprecation")  // Vector moves these files to a folder the hooked processes can read
  private SharedPreferences prefs(String name) { return getSharedPreferences(name, Context.MODE_WORLD_READABLE); }

  private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  private void load() {
    if (isDestroyed()) return;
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
    for (App a : all) if (a.label.toLowerCase(Locale.ROOT).contains(q) || a.pkg.toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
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
      actions.add(() -> worker.execute(() -> {
        String old = index.getString(a.pkg, null);
        if (old == null) return;  // reset meanwhile
        if (!index.edit().putString(a.pkg, mask ? Icon.PLAIN : Icon.MASK).commit()) notSaved(a.pkg, old);
        changed(a.pkg);
      }));
      items.add(getString(R.string.reset));
      actions.add(() -> {
        long n = number.incrementAndGet();
        worker.execute(() -> {
          String old = index.getString(a.pkg, null);
          if (old == null) return;
          if (index.edit().remove(a.pkg).commit()) {
            prefs(Icon.file(a.pkg)).edit().clear().commit();
            saved.put(a.pkg, n);
          } else notSaved(a.pkg, old);
          changed(a.pkg);
        });
      });
    }
    new AlertDialog.Builder(this).setTitle(a.label)
        .setItems(items.toArray(new String[0]), (d, which) -> actions.get(which).run()).show();
  }

  /** Android keeps a value that couldn't be written in memory: this puts the old one back. */
  private void notSaved(String pkg, String shape) {
    MainActivity.rollBack(this, Icon.INDEX, index.edit().putString(pkg, shape));
    toast(getString(R.string.save_failed));
  }

  private void pick(String pkg) {
    picking = pkg;
    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), IMAGE);
  }

  @Override public boolean onCreateOptionsMenu(Menu m) {
    if (index == null) return false;
    m.add(0, EXPORT, 0, R.string.export_icons);
    m.add(0, IMPORT, 0, R.string.import_icons);
    m.add(0, APPLY_PACK, 0, R.string.apply_pack);
    m.add(0, RESET, 0, R.string.reset_all);
    return true;
  }

  @Override public boolean onOptionsItemSelected(MenuItem i) {
    if (i.getItemId() == APPLY_PACK) {
      choosePack();
    } else if (i.getItemId() == EXPORT) {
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

  private void choosePack() {
    Map<String, String> packs = Pack.installed(getPackageManager());
    if (packs.isEmpty()) { toast(getString(R.string.no_packs)); return; }
    List<String> pkgs = new ArrayList<>(packs.keySet());
    new AlertDialog.Builder(this).setTitle(R.string.apply_pack)
        .setItems(packs.values().toArray(new String[0]), (d, which) -> {
          String pkg = pkgs.get(which), label = packs.get(pkg);
          toast(getString(R.string.pack_reading));
          files.execute(() -> readPack(pkg, label));
        }).show();
  }

  /** Finds the pack's icon for every app. Nothing is changed until the user confirms. */
  private void readPack(String packPkg, String label) {
    try {
      Map<String, String> launchers = new HashMap<>();
      for (ResolveInfo ri : getPackageManager().queryIntentActivities(
          new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0))
        launchers.putIfAbsent(ri.activityInfo.packageName, ri.activityInfo.name);
      Pack pack = new Pack(this, packPkg);
      Map<String, Backup.Entry> icons = new TreeMap<>();
      for (Map.Entry<String, Set<String>> e : pack.matches(launchers).entrySet())
        for (String name : e.getValue()) {
          try {
            Bitmap b = pack.bitmap(name);
            if (b == null) continue;  // listed but not in the pack
            icons.put(e.getKey(), entry(b, PACK_PX));
            break;
          } catch (Throwable t) {  // one bad icon must not cost the others
            Log.e("Q25IconChanger", "pack icon " + name, t);
          }
        }
      runOnUiThread(() -> {
        if (current != null && !current.isFinishing()) current.askPack(label, icons, launchers.size());
      });
    } catch (Throwable e) {  // also out of memory
      Log.e("Q25IconChanger", "icon pack", e);
      toast(getString(R.string.pack_failed, e.getMessage()));
    }
  }

  private void askPack(String label, Map<String, Backup.Entry> icons, int apps) {
    if (index == null) return;
    if (icons.isEmpty()) { toast(getString(R.string.pack_none, label)); return; }
    Set<String> custom = new TreeSet<>(icons.keySet());
    custom.retainAll(index.getAll().keySet());
    String message = getString(R.string.pack_ask, icons.size(), apps);
    if (!custom.isEmpty()) message += "\n\n" + getString(R.string.pack_ask_custom, custom.size());
    message += "\n\n" + getString(R.string.pack_ask_type, APPLY_WORD);
    AlertDialog.Builder b = new AlertDialog.Builder(this)
        .setPositiveButton(custom.isEmpty() ? R.string.pack_apply : R.string.pack_replace, (d, w) ->
            applyAll(icons, false, getString(R.string.pack_done, icons.size())));
    if (!custom.isEmpty() && custom.size() < icons.size())
      b.setNeutralButton(R.string.pack_keep, (d, w) -> worker.execute(() -> applyUnchanged(icons)));
    askTyped(b, label, message, APPLY_WORD);
  }

  /** Only for apps without a custom icon. On the worker, where no choice can be saved in between. */
  private void applyUnchanged(Map<String, Backup.Entry> icons) {
    Map<String, Backup.Entry> unchanged = new TreeMap<>(icons);
    unchanged.keySet().removeAll(index.getAll().keySet());
    // Number 0: an image chosen earlier that is still loading is a custom icon too, so it may replace the pack's.
    apply(unchanged, false, getString(R.string.pack_done, unchanged.size()), 0);
  }

  private void askReset() {
    askTyped(new AlertDialog.Builder(this).setPositiveButton(R.string.reset_confirm, (d, w) ->
        applyAll(new TreeMap<>(), true, getString(R.string.reset_done))),
        getString(R.string.reset_all), getString(R.string.reset_ask, index.getAll().size(), RESET_WORD), RESET_WORD);
  }

  /** Adds Cancel. The other buttons stay disabled until the word is typed exactly. */
  private void askTyped(AlertDialog.Builder builder, String heading, String text, String expected) {
    EditText word = new EditText(this);
    word.setHint(expected);
    word.setSingleLine();
    // Makes keyboards type plain letters: a Chinese one would otherwise hold them back to compose a word.
    word.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    word.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_FORCE_ASCII | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    TextView title = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_DialogWindowTitle);
    title.setText(heading);
    TextView message = new TextView(this, null, 0, android.R.style.TextAppearance_DeviceDefault_Small);
    message.setText(text);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(24), dp(16), dp(24), 0);
    box.addView(title);
    box.addView(message);
    box.addView(word);
    // One scrolling part: above an on-screen keyboard only the word and the buttons fit on this short screen.
    ScrollView scroll = new ScrollView(this);
    scroll.addView(box);
    AlertDialog d = builder.setView(scroll).setNegativeButton(android.R.string.cancel, null).show();
    d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE), other = d.getButton(AlertDialog.BUTTON_NEUTRAL);
    ok.setEnabled(false);
    other.setEnabled(false);
    word.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void afterTextChanged(Editable s) {
        boolean typed = expected.contentEquals(s);
        ok.setEnabled(typed);
        other.setEnabled(typed);
      }
    });
    word.requestFocus();
  }

  private void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

  private void exportTo(Uri uri) {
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
      files.execute(() -> write(uri, zip.toByteArray(), icons.size(), skipped));
    } catch (Throwable e) {
      Log.e("Q25IconChanger", "export", e);
      toast(getString(R.string.export_failed, e.getMessage()));
    }
  }

  private void write(Uri uri, byte[] zip, int count, List<String> skipped) {
    boolean opened = false;
    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
      if (out == null) throw new IOException("no access");
      opened = true;
      out.write(zip);
    } catch (Throwable e) {
      Log.e("Q25IconChanger", "export", e);
      if (opened) try { DocumentsContract.deleteDocument(getContentResolver(), uri); } catch (Exception x) { /* leaves a partial file */ }
      toast(getString(R.string.export_failed, e.getMessage()));
      return;
    }
    byte[] back = null;
    try (InputStream in = getContentResolver().openInputStream(uri)) { back = in.readAllBytes(); }
    catch (Throwable e) { Log.w("Q25IconChanger", "export not checked", e); }
    // Not deleted: a cloud service may only show the old content for a while
    if (back != null && !Arrays.equals(back, zip)) toast(getString(R.string.export_failed, "the file is incomplete"));
    else toast(skipped.isEmpty() ? getString(R.string.exported, count)
        : getString(R.string.exported_skipped, count, skipped.size(), TextUtils.join(", ", skipped)));
  }

  private void importFrom(Uri uri) {
    try {
      Map<String, Backup.Entry> icons;
      try (InputStream in = getContentResolver().openInputStream(uri)) { icons = Backup.read(in, MAX_PX); }
      runOnUiThread(() -> { if (current != null && !current.isFinishing()) current.askImport(icons); });
    } catch (Throwable e) {  // also out of memory
      Log.e("Q25IconChanger", "import", e);
      toast(getString(R.string.import_failed, e.getMessage()));
    }
  }

  private void askImport(Map<String, Backup.Entry> icons) {
    if (index == null) return;
    String done = getString(R.string.imported, icons.size());
    new AlertDialog.Builder(this).setTitle(R.string.import_icons)
        .setMessage(getString(R.string.import_ask, icons.size(), index.getAll().size()))
        .setPositiveButton(R.string.import_merge, (d, w) -> applyAll(icons, false, done))
        .setNeutralButton(R.string.import_replace, (d, w) -> applyAll(icons, true, done))
        .setNegativeButton(android.R.string.cancel, null).show();
  }

  private void applyAll(Map<String, Backup.Entry> icons, boolean replace, String done) {
    long n = number.incrementAndGet();
    worker.execute(() -> apply(icons, replace, done, n));
  }

  private void apply(Map<String, Backup.Entry> icons, boolean replace, String done, long n) {
    Set<String> removed = new TreeSet<>();
    if (replace) {
      removed.addAll(index.getAll().keySet());
      removed.removeAll(icons.keySet());
    }
    Set<String> changed = new TreeSet<>(icons.keySet());
    changed.addAll(removed);
    boolean ok = store(icons, removed);
    if (ok && replace) savedForAll = n;
    else if (ok) for (String pkg : icons.keySet()) saved.merge(pkg, n, Math::max);
    notifyHooks(changed.toArray(new String[0]));
    load();
    toast(ok ? done : getString(R.string.save_failed));
  }

  /**
   * Images first and the index last, in one write: the index is what makes the hooks look for an image.
   * If anything can't be saved, what was already written is put back.
   */
  private boolean store(Map<String, Backup.Entry> icons, Set<String> removed) {
    Map<String, ?> before = index.getAll();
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
          MainActivity.rollBack(this, Icon.file(e.getKey()), e.getValue().isEmpty() ? p.clear() : p.putString(Icon.KEY_PNG, e.getValue()));
        }
        SharedPreferences.Editor edit = index.edit();
        Set<String> changed = new TreeSet<>(icons.keySet());
        changed.addAll(removed);
        for (String pkg : changed)
          if (before.containsKey(pkg)) edit.putString(pkg, (String) before.get(pkg)); else edit.remove(pkg);
        MainActivity.rollBack(this, Icon.INDEX, edit);
      }
    }
    return saved;
  }

  private static void save(SharedPreferences.Editor e) throws IOException { if (!e.commit()) throw new IOException("not saved"); }

  @Override protected void onActivityResult(int request, int result, Intent data) {
    if (request == EXPORT || request == IMPORT) {
      if (result != RESULT_OK || data == null || data.getData() == null || index == null) return;
      Uri uri = data.getData();
      if (request == EXPORT) worker.execute(() -> exportTo(uri)); else files.execute(() -> importFrom(uri));
      return;
    }
    String pkg = picking;
    picking = null;
    if (result != RESULT_OK || data == null || pkg == null || index == null) return;
    long n = number.incrementAndGet();
    files.execute(() -> {
      try {
        Backup.Entry icon = entry(request == PACK
            ? new Pack(this, data.getStringExtra(PackActivity.EXTRA_PACK)).bitmap(data.getStringExtra(PackActivity.EXTRA_NAME))
            : decode(data.getData()), MAX_PX);
        worker.execute(() -> {
          if (saved.getOrDefault(pkg, 0L) > n || savedForAll > n) return;
          if (store(Map.of(pkg, icon), Set.of())) saved.put(pkg, n); else toast(getString(R.string.save_failed));
          changed(pkg);
        });
      } catch (Throwable e) {  // also out of memory
        Log.e("Q25IconChanger", "import", e);
        runOnUiThread(() -> Toast.makeText(this, getString(R.string.failed, e.getMessage()), Toast.LENGTH_LONG).show());
      }
    });
  }

  private static Backup.Entry entry(Bitmap image, int maxPx) throws IOException {
    Bitmap b = square(image, maxPx);
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    b.compress(Bitmap.CompressFormat.PNG, 100, png);
    return new Backup.Entry(opaque(b) ? Icon.MASK : Icon.PLAIN, png.toByteArray());
  }

  private Bitmap decode(Uri uri) throws java.io.IOException {
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri), (d, info, s) -> {
      d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
      int w = info.getSize().getWidth(), h = info.getSize().getHeight(), m = Math.max(w, h);
      if (m > MAX_PX) d.setTargetSize(Math.max(1, w * MAX_PX / m), Math.max(1, h * MAX_PX / m));
    });
  }

  /** Centred on a transparent square, so it is never stretched, and at most maxPx. The source is left unchanged. */
  private static Bitmap square(Bitmap b, int maxPx) throws java.io.IOException {
    if (b == null) throw new java.io.IOException("no image");
    int w = b.getWidth(), h = b.getHeight(), n = Math.min(maxPx, Math.max(w, h));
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
    return clear * 100 < px.length;
  }

  /** One broadcast for all: each one makes every hooked process look up all changed apps again. */
  private void notifyHooks(String... pkgs) {
    sendBroadcast(new Intent(Icon.ACTION).putExtra(Icon.EXTRA_PACKAGES, pkgs).addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
  }

  /** Also updates the page on the screen, which is another one after a rotation. */
  private void changed(String pkg) {
    notifyHooks(pkg);
    runOnUiThread(() -> { if (current != null) current.refresh(pkg); });
  }

  private void refresh(String pkg) {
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
