package app.dawn.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Browse the whole collection, preview one full screen, set it or keep it as a favourite. */
public class Gallery extends Activity {
    private static final String[] TABS = {"Photos", "Art", "Space", "Minimal", "♥\uFE0E"};

    private final ExecutorService loader = Executors.newFixedThreadPool(4);
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(24_000_000) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final List<String> keys = new ArrayList<>();
    private final Grid grid = new Grid();
    private LinearLayout tabs, buttons;
    private GridView gridView;
    private FrameLayout preview;
    private ImageView big;
    private TextView caption;
    private ProgressBar busy;
    private String open; // key in the preview, or null
    private int tab;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        tabs = new LinearLayout(this);
        tabs.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        for (int i = 0; i < TABS.length; i++) {
            int n = i;
            TextView t = Ui.text(this, TABS[i], 17, Ui.DIM);
            t.setPadding(Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16));
            if (i == 4) t.setContentDescription("Favourites");
            t.setOnClickListener(v -> show(n));
            tabs.addView(t);
        }
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(tabs);
        page.addView(strip);
        gridView = new GridView(this);
        gridView.setNumColumns(3);
        gridView.setHorizontalSpacing(Ui.dp(this, 3));
        gridView.setVerticalSpacing(Ui.dp(this, 3));
        gridView.setFastScrollEnabled(true);
        gridView.setAdapter(grid);
        gridView.setOnItemClickListener((p, v, i, id) -> preview(keys.get(i)));
        TextView empty = Ui.text(this, "No favourites yet. Open a wallpaper and tap Favourite to keep it here.", 16, Ui.DIM);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Ui.dp(this, 40), 0, Ui.dp(this, 40), 0);
        FrameLayout body = new FrameLayout(this);
        body.addView(empty, -1, -1);
        body.addView(gridView, -1, -1);
        gridView.setEmptyView(empty);
        page.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(page, -1, -1);
        Ui.edgeToEdge(this, page);

        preview = new FrameLayout(this);
        preview.setBackgroundColor(0xFF000000);
        preview.setClickable(true);
        preview.setVisibility(View.GONE);
        big = new ImageView(this);
        big.setScaleType(ImageView.ScaleType.CENTER_CROP);
        preview.addView(big, -1, -1);
        busy = new ProgressBar(this);
        preview.addView(busy, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0, 0xD9000000}));
        caption = Ui.text(this, "", 15, Ui.WHITE);
        caption.setPadding(Ui.dp(this, 24), Ui.dp(this, 48), Ui.dp(this, 24), Ui.dp(this, 4));
        foot.addView(caption);
        buttons = new LinearLayout(this);
        buttons.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 12));
        foot.addView(buttons);
        FrameLayout footPad = new FrameLayout(this);
        footPad.addView(foot);
        footPad.setOnApplyWindowInsetsListener((v, in) -> {
            foot.setPadding(0, 0, 0, in.getSystemWindowInsetBottom());
            return in;
        });
        preview.addView(footPad, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(preview, -1, -1);
        setContentView(root);

        show(0);
        if (state == null && getIntent().hasExtra("key")) preview(getIntent().getStringExtra("key"));
    }

    @Override protected void onDestroy() {
        loader.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (open == null) { super.onBackPressed(); return; }
        open = null;
        big.setImageDrawable(null);
        preview.setVisibility(View.GONE);
        if (tab == 4) show(4); // a favourite may have been removed
    }

    private void show(int n) {
        tab = n;
        for (int i = 0; i < TABS.length; i++) ((TextView) tabs.getChildAt(i)).setTextColor(i == n ? Ui.ACCENT : Ui.DIM);
        Set<String> loved = Wallpapers.loved(this);
        keys.clear();
        for (String[] w : Wallpapers.all(this))
            if (n == 4 ? loved.contains(w[0]) : w[0].charAt(0) == Wallpapers.KINDS.charAt(n)) keys.add(w[0]);
        grid.notifyDataSetChanged();
        gridView.setSelection(0);
    }

    private void preview(String key) {
        open = key;
        preview.setVisibility(View.VISIBLE);
        busy.setVisibility(View.VISIBLE);
        big.setImageBitmap(thumbs.get(key));
        caption.setText(Wallpapers.title(this, key) + "\n" + Wallpapers.credit(key));
        showButtons();
        loader.execute(() -> {
            Bitmap b = null;
            try {
                android.graphics.Point s = Wallpapers.screen(this);
                b = Wallpapers.image(this, key, s.x, s.y);
            } catch (IOException e) { /* reported below */ }
            Bitmap done = b;
            runOnUiThread(() -> {
                if (!key.equals(open)) return;
                busy.setVisibility(View.GONE);
                if (done != null) big.setImageBitmap(done); else Ui.toast(this, "Couldn't load it. Check your connection.");
            });
        });
    }

    private void showButtons() {
        buttons.removeAllViews();
        String key = open;
        button("Set wallpaper", () -> {
            busy.setVisibility(View.VISIBLE);
            Wallpapers.IO.execute(() -> {
                boolean ok = Wallpapers.set(this, key);
                runOnUiThread(() -> {
                    busy.setVisibility(View.GONE);
                    Ui.toast(this, !ok ? "Couldn't download it. Check your connection." : Wallpapers.daily(this) ? "Set until tomorrow" : "Wallpaper set");
                });
            });
        });
        button(Wallpapers.loved(this).contains(key) ? "♥\uFE0E Favourite" : "♡\uFE0E Favourite", () -> { Wallpapers.toggleLoved(this, key); showButtons(); });
    }

    private void button(String s, Runnable tap) {
        TextView t = Ui.text(this, s, 17, Ui.ACCENT);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 14));
        t.setOnClickListener(v -> tap.run());
        buttons.addView(t);
    }

    private final class Grid extends BaseAdapter {
        @Override public int getCount() { return keys.size(); }
        @Override public Object getItem(int i) { return keys.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            int w = parent.getWidth() / 3, h = w * 19 / 10;
            ImageView v = old != null ? (ImageView) old : new ImageView(Gallery.this);
            v.setLayoutParams(new AbsListView.LayoutParams(-1, h));
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setBackgroundColor(0xFF17171C);
            String key = keys.get(i);
            v.setTag(key);
            v.setContentDescription(Wallpapers.title(Gallery.this, key));
            Bitmap b = thumbs.get(key);
            v.setImageBitmap(b);
            if (b == null && w > 0) loader.execute(() -> {
                if (v.getTag() != key) return; // scrolled away
                try {
                    Bitmap t = Wallpapers.thumb(Gallery.this, key, w, h);
                    thumbs.put(key, t);
                    runOnUiThread(() -> { if (v.getTag() == key) v.setImageBitmap(t); });
                } catch (IOException e) { /* the tile stays blank; it is retried when scrolled back */ }
            });
            return v;
        }
    }
}
