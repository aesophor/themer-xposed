package com.q25.iconchanger;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shows an icon pack's icons and returns the name of the one tapped. */
public final class PackActivity extends Activity {
  static final String EXTRA_PACK = "pack", EXTRA_APP = "app", EXTRA_NAME = "name";

  private final ExecutorService worker = Executors.newFixedThreadPool(2);
  private final LruCache<String, Bitmap> cache = new LruCache<>(150);
  private final List<String> all = new ArrayList<>(), shown = new ArrayList<>();
  private final Set<String> suggested = new HashSet<>();
  private final Adapter adapter = new Adapter();
  private Pack pack;
  private EditText search;

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    search = new EditText(this);
    search.setHint(R.string.search_icons);
    search.setSingleLine();
    search.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
      @Override public void afterTextChanged(Editable s) { filter(); }
    });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(dp(12), 0, dp(12), 0);
    root.addView(search, lp);
    GridView grid = new GridView(this);
    grid.setNumColumns(GridView.AUTO_FIT);
    grid.setColumnWidth(dp(84));
    grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
    grid.setAdapter(adapter);
    grid.setOnItemClickListener((p, v, pos, id) -> {
      setResult(RESULT_OK, new Intent().putExtra(EXTRA_PACK, pack.pkg).putExtra(EXTRA_NAME, shown.get(pos)));
      finish();
    });
    root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
    setTitle(getIntent().getStringExtra(Intent.EXTRA_TITLE));

    worker.execute(() -> {
      try {
        Pack p = new Pack(this, getIntent().getStringExtra(EXTRA_PACK));
        List<String> s = new ArrayList<>(), l = p.names(getIntent().getStringExtra(EXTRA_APP), s);
        runOnUiThread(() -> { pack = p; all.addAll(l); suggested.addAll(s); filter(); });
      } catch (Exception e) {
        Log.e("Q25IconChanger", "icon pack", e);
        runOnUiThread(() -> {
          Toast.makeText(this, getString(R.string.failed, e.getMessage()), Toast.LENGTH_LONG).show();
          finish();
        });
      }
    });
  }

  @Override protected void onDestroy() { super.onDestroy(); worker.shutdownNow(); }

  private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

  private void filter() {
    String q = search.getText().toString().trim().toLowerCase(Locale.ROOT).replace(' ', '_');
    shown.clear();
    for (String n : all) if (n.toLowerCase(Locale.ROOT).contains(q)) shown.add(n);
    adapter.notifyDataSetChanged();
  }

  private final class Adapter extends BaseAdapter {
    @Override public int getCount() { return shown.size(); }
    @Override public Object getItem(int i) { return shown.get(i); }
    @Override public long getItemId(int i) { return i; }
    @Override public View getView(int i, View v, ViewGroup parent) {
      if (v == null) {
        LinearLayout cell = new LinearLayout(PackActivity.this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(4), dp(10), dp(4), dp(6));
        cell.addView(new ImageView(PackActivity.this), dp(52), dp(52));
        TextView t = new TextView(PackActivity.this);
        t.setTextSize(11);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER);
        cell.addView(t);
        v = cell;
      }
      String n = shown.get(i);
      ImageView image = (ImageView) ((ViewGroup) v).getChildAt(0);
      ((TextView) ((ViewGroup) v).getChildAt(1)).setText((suggested.contains(n) ? "★ " : "") + n.replace('_', ' '));
      image.setTag(n);
      Bitmap b = cache.get(n);
      image.setImageBitmap(b);
      if (b == null) worker.execute(() -> {
        if (!n.equals(image.getTag())) return;  // scrolled past
        Bitmap loaded;
        try { loaded = pack.bitmap(n); } catch (Throwable e) {  // one bad icon must not close the app
          Log.e("Q25IconChanger", "pack icon " + n, e);
          return;
        }
        if (loaded == null) return;
        cache.put(n, loaded);
        runOnUiThread(() -> { if (n.equals(image.getTag())) image.setImageBitmap(loaded); });
      });
      return v;
    }
  }
}
