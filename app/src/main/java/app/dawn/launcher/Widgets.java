package app.dawn.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.UserHandle;
import android.os.UserManager;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The widgets: a layer over the whole home screen where each one sits wherever it was dragged to. */
final class Widgets {
    private static final int BIND = 11, CONFIGURE = 12, MIN = 48;
    static final int ORIGINAL = 0, SOFT = 1, CLEAR = 2;
    private static final String[] LOOKS = {"Original", "Soft", "Clear"};

    /** Position and size in dp, measured from the top left of the home screen. */
    static final class Spot {
        int id, x, y, w, h, look;

        Spot(int id, int x, int y, int w, int h, int look) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.look = look;
        }
    }

    final FrameLayout view;
    private final Activity a;
    private final SharedPreferences prefs;
    private final AppWidgetManager manager;
    private final AppWidgetHost host;
    private Editor editor; // while a widget is being moved or resized

    Widgets(Activity a) {
        this.a = a;
        prefs = Ui.prefs(a);
        manager = AppWidgetManager.getInstance(a);
        host = new AppWidgetHost(a.getApplicationContext(), 1) {
            @Override protected AppWidgetHostView onCreateView(Context c, int id, AppWidgetProviderInfo info) { return new Holdable(c); }
        };
        view = new FrameLayout(a);
        show();
    }

    void start() { host.startListening(); }

    void stop() { host.stopListening(); }

    // --- saved list: "id:x:y:w:h:look,..." --------------------------------------------------

    static List<Spot> saved(SharedPreferences p) { return parse(p.getString("widgets", ""), 304); }

    /** Version 1.3 and earlier saved "id:height" for a column of full-width widgets; those are stacked under the clock. */
    static List<Spot> parse(String text, int fullWidth) {
        List<Spot> l = new ArrayList<>();
        int below = 200;
        for (String s : text.split(",")) {
            if (s.isEmpty()) continue;
            String[] t = s.split(":");
            int[] v = new int[t.length];
            for (int i = 0; i < v.length; i++) v[i] = Integer.parseInt(t[i]);
            if (v.length == 2) {
                l.add(new Spot(v[0], 28, below, fullWidth, v[1], SOFT));
                below += v[1] + 12;
            } else l.add(new Spot(v[0], v[1], v[2], v[3], v[4], v[5]));
        }
        return l;
    }

    static String format(List<Spot> l) {
        StringBuilder s = new StringBuilder();
        for (Spot w : l) s.append(s.length() == 0 ? "" : ",").append(w.id).append(':').append(w.x).append(':').append(w.y)
                .append(':').append(w.w).append(':').append(w.h).append(':').append(w.look);
        return s.toString();
    }

    private void save(List<Spot> l) { prefs.edit().putString("widgets", format(l)).apply(); }

    /** Saves one changed or new widget. */
    private void save(Spot spot) {
        List<Spot> l = load();
        l.removeIf(w -> w.id == spot.id);
        l.add(spot); // last, so the one touched most recently is on top
        save(l);
    }

    private List<Spot> load() { return parse(prefs.getString("widgets", ""), fullWidth()); }

    private int fullWidth() { return a.getResources().getConfiguration().screenWidthDp - 56; } // the home screen's side margins

    private void show() {
        view.removeAllViews();
        Configuration screen = a.getResources().getConfiguration();
        for (Spot s : load()) {
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(s.id);
            if (info == null) continue; // its app was removed
            Holdable v = (Holdable) host.createView(a, s.id, info);
            v.setPadding(0, 0, 0, 0); // the outline you drag is then exactly the widget
            v.spot = s;
            // Keep a piece within reach if the screen became smaller.
            s.x = Math.max(MIN - s.w, Math.min(s.x, screen.screenWidthDp - MIN));
            s.y = Math.max(0, Math.min(s.y, screen.screenHeightDp - MIN));
            view.addView(v, new FrameLayout.LayoutParams(0, 0));
            place(v);
            tellSize(v);
        }
    }

    private void place(Holdable v) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = Ui.dp(a, v.spot.x);
        lp.topMargin = Ui.dp(a, v.spot.y);
        lp.width = Ui.dp(a, v.spot.w);
        lp.height = Ui.dp(a, v.spot.h);
        v.setLayoutParams(lp);
    }

    /** Lets the widget choose the layout that suits its new size. */
    private void tellSize(Holdable v) { v.updateAppWidgetSize(null, v.spot.w, v.spot.h, v.spot.w, v.spot.h); }

    // --- adding ---------------------------------------------------------------------------

    /** First the app, then which of its widgets. */
    void choose() {
        Map<String, List<AppWidgetProviderInfo>> byApp = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (UserHandle u : a.getSystemService(UserManager.class).getUserProfiles())
            for (AppWidgetProviderInfo i : manager.getInstalledProvidersForProfile(u)) {
                if ((i.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0) continue;
                byApp.computeIfAbsent(appName(i), k -> new ArrayList<>()).add(i);
            }
        if (byApp.isEmpty()) { Ui.toast(a, "None of your apps has a widget"); return; }
        String[] names = byApp.keySet().toArray(new String[0]);
        new AlertDialog.Builder(a).setTitle("Add a widget")
                .setItems(names, (d, n) -> chooseFrom(names[n], byApp.get(names[n]))).show();
    }

    private String appName(AppWidgetProviderInfo i) {
        try {
            return a.getPackageManager().getApplicationLabel(a.getPackageManager().getApplicationInfo(i.provider.getPackageName(), 0)).toString();
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { // only in the work profile
            return i.loadLabel(a.getPackageManager());
        }
    }

    private void chooseFrom(String app, List<AppWidgetProviderInfo> list) {
        new AlertDialog.Builder(a).setTitle(app).setAdapter(new ArrayAdapter<AppWidgetProviderInfo>(a, 0, list) {
            @Override public View getView(int n, View old, ViewGroup parent) {
                AppWidgetProviderInfo i = list.get(n);
                LinearLayout row = new LinearLayout(a);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(a, 24), Ui.dp(a, 10), Ui.dp(a, 24), Ui.dp(a, 10));
                ImageView picture = new ImageView(a);
                Drawable d = i.loadPreviewImage(a, 0);
                picture.setImageDrawable(d != null ? d : i.loadIcon(a, 0));
                row.addView(picture, Ui.dp(a, 96), Ui.dp(a, 72));
                TextView t = Ui.text(a, i.loadLabel(a.getPackageManager()), 17, Ui.WHITE);
                t.setPadding(Ui.dp(a, 16), 0, 0, 0);
                row.addView(t);
                return row;
            }
        }, (d, n) -> add(list.get(n))).show();
    }

    private void add(AppWidgetProviderInfo info) {
        int id = host.allocateAppWidgetId();
        prefs.edit().putInt("newWidget", id).apply(); // kept in prefs: Android may restart Dawn behind the next page
        if (manager.bindAppWidgetIdIfAllowed(id, info.getProfile(), info.provider, null)) configure(id);
        else a.startActivityForResult(new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.getProfile()), BIND);
    }

    private void configure(int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        boolean optional = Build.VERSION.SDK_INT >= 28 && info != null
                && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0;
        if (info == null || info.configure == null || optional) { finish(id); return; }
        openSetup(id, CONFIGURE);
    }

    private void openSetup(int id, int request) {
        try {
            host.startAppWidgetConfigureActivityForResult(a, id, 0, request, null);
        } catch (RuntimeException e) { // the app's setup page is missing or private
            if (request == CONFIGURE) finish(id); else Ui.toast(a, "This widget has no settings");
        }
    }

    void onResult(int request, boolean ok) {
        if (request != BIND && request != CONFIGURE) return;
        int id = prefs.getInt("newWidget", 0);
        if (!ok) host.deleteAppWidgetId(id);
        else if (request == BIND) configure(id);
        else finish(id);
    }

    private void finish(int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info == null) { Ui.toast(a, "Couldn't add this widget"); return; }
        float density = a.getResources().getDisplayMetrics().density;
        int w = Math.round(info.minWidth / density), h = Math.max(MIN, Math.round(info.minHeight / density));
        w = w > 200 ? fullWidth() : Math.max(MIN, w);
        int y = 200; // under the clock, or under the lowest widget while there is room
        for (Spot s : load()) y = Math.max(y, s.y + s.h + 12);
        y = Math.max(0, Math.min(y, a.getResources().getConfiguration().screenHeightDp - h - 80));
        save(new Spot(id, 28, y, w, h, SOFT));
        show();
        edit((Holdable) view.getChildAt(view.getChildCount() - 1));
    }

    // --- moving and resizing --------------------------------------------------------------

    private void edit(Holdable v) {
        done();
        v.bringToFront();
        editor = new Editor(v);
        view.addView(editor, -1, -1);
    }

    /** Stops editing, if a widget is being edited. */
    void done() {
        if (editor == null) return;
        view.removeView(editor);
        tellSize(editor.target);
        save(editor.target.spot);
        editor = null;
    }

    /** Where an edge lands: on an 8 dp grid, so widgets are easy to line up with each other. */
    static int snap(float dp) { return Math.round(dp / 8) * 8; }

    /** Lies over the home screen while editing: drag the widget to move it, drag an edge or corner to resize it. */
    private final class Editor extends FrameLayout {
        final Holdable target;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final LinearLayout bar;
        private float fromX, fromY;
        private int left, top, right, bottom; // the widget's edges when the drag began, in dp
        private boolean l, t, r, b; // edges being dragged; all four = moving

        Editor(Holdable target) {
            super(a);
            this.target = target;
            setWillNotDraw(false);
            line.setColor(Ui.ACCENT);
            line.setStrokeWidth(Ui.dp(a, 2));
            bar = new LinearLayout(a);
            GradientDrawable pill = new GradientDrawable();
            pill.setColor(0xF0202024);
            pill.setCornerRadius(Ui.dp(a, 28));
            bar.setBackground(pill);
            bar.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), 0);
            addView(bar, new LayoutParams(-2, -2));
            fillBar();
        }

        private void fillBar() {
            bar.removeAllViews();
            button("Look: " + LOOKS[target.spot.look], () -> {
                target.spot.look = (target.spot.look + 1) % LOOKS.length;
                target.applyLook();
                fillBar();
            });
            AppWidgetProviderInfo info = target.getAppWidgetInfo();
            if (Build.VERSION.SDK_INT >= 28 && info != null && info.configure != null
                    && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0)
                button("Settings", () -> openSetup(target.spot.id, 0));
            button("Remove", () -> {
                int id = target.spot.id;
                done();
                List<Spot> list = load();
                list.removeIf(w -> w.id == id);
                save(list);
                host.deleteAppWidgetId(id);
                show();
            });
            button("Done", Widgets.this::done);
            // Out of the way: at the top when the widget is in the lower half.
            boolean low = (target.spot.y + target.spot.h / 2) * 2 > a.getResources().getConfiguration().screenHeightDp;
            LayoutParams lp = (LayoutParams) bar.getLayoutParams();
            lp.gravity = Gravity.CENTER_HORIZONTAL | (low ? Gravity.TOP : Gravity.BOTTOM);
            lp.topMargin = lp.bottomMargin = Ui.dp(a, 16);
            bar.setLayoutParams(lp);
        }

        private void button(String s, Runnable tap) {
            TextView v = Ui.text(a, s, 16, Ui.ACCENT);
            v.setPadding(Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14));
            v.setOnClickListener(x -> tap.run());
            bar.addView(v);
        }

        void begin(float rawX, float rawY) {
            fromX = rawX;
            fromY = rawY;
            left = target.spot.x;
            top = target.spot.y;
            right = left + target.spot.w;
            bottom = top + target.spot.h;
            l = t = r = b = true;
        }

        void drag(float rawX, float rawY) {
            float density = getResources().getDisplayMetrics().density;
            float dx = (rawX - fromX) / density, dy = (rawY - fromY) / density;
            int width = Math.round(getWidth() / density), height = Math.round(getHeight() / density);
            Spot s = target.spot;
            if (l && r && t && b) {
                s.x = Math.max(0, Math.min(snap(left + dx), width - s.w));
                s.y = Math.max(0, Math.min(snap(top + dy), height - s.h));
                if (Math.abs(left + dx + s.w / 2f - width / 2f) < 6) s.x = (width - s.w) / 2; // centre of the screen
            } else {
                int x1 = l ? Math.max(0, Math.min(snap(left + dx), right - MIN)) : left;
                int y1 = t ? Math.max(0, Math.min(snap(top + dy), bottom - MIN)) : top;
                int x2 = r ? Math.min(width, Math.max(snap(right + dx), left + MIN)) : right;
                int y2 = b ? Math.min(height, Math.max(snap(bottom + dy), top + MIN)) : bottom;
                s.x = x1;
                s.y = y1;
                s.w = x2 - x1;
                s.h = y2 - y1;
            }
            place(target);
            invalidate();
        }

        void drop() {
            tellSize(target);
            fillBar();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    getParent().requestDisallowInterceptTouchEvent(true); // or it would count as a home screen swipe
                    float x = e.getX(), y = e.getY(), out = Ui.dp(a, 28);
                    float x1 = target.getLeft(), y1 = target.getTop(), x2 = target.getRight(), y2 = target.getBottom();
                    if (x < x1 - out || x > x2 + out || y < y1 - out || y > y2 + out) { done(); return true; }
                    begin(e.getRawX(), e.getRawY());
                    float inX = Math.min(Ui.dp(a, 20), (x2 - x1) / 4), inY = Math.min(Ui.dp(a, 20), (y2 - y1) / 4);
                    boolean nl = x < x1 + inX, nr = x > x2 - inX, nt = y < y1 + inY, nb = y > y2 - inY;
                    if (nl || nr || nt || nb) { l = nl; r = nr; t = nt; b = nb; }
                    break;
                }
                case MotionEvent.ACTION_MOVE: if (editor == this) drag(e.getRawX(), e.getRawY()); break;
                case MotionEvent.ACTION_UP: if (editor == this) drop(); break;
            }
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float d = Ui.dp(a, 1);
            float x1 = Ui.dp(a, target.spot.x), y1 = Ui.dp(a, target.spot.y);
            float x2 = x1 + Ui.dp(a, target.spot.w), y2 = y1 + Ui.dp(a, target.spot.h);
            line.setStyle(Paint.Style.STROKE);
            c.drawRoundRect(x1, y1, x2, y2, 8 * d, 8 * d, line);
            line.setStyle(Paint.Style.FILL);
            for (float x : new float[]{x1, (x1 + x2) / 2, x2}) for (float y : new float[]{y1, (y1 + y2) / 2, y2})
                if (x != (x1 + x2) / 2 || y != (y1 + y2) / 2) c.drawCircle(x, y, 6 * d, line);
        }
    }

    // --- looks ----------------------------------------------------------------------------

    /**
     * Colour matrix for the Clear look. It turns the widget's background transparent and everything that stands out from
     * it white, like the rest of the home screen. "back" is the background's brightness, 0 to 1; "light" means dark on light.
     */
    static float[] clear(float back, boolean light) {
        // Strength is how far a colour is from the background. Adding alpha - 1 keeps soft edges soft and empty areas empty.
        float gain = light ? -1 / Math.max(.2f, back) : 1 / Math.max(.2f, 1 - back);
        float offset = (light ? 1 : -back * gain) - 1;
        return new float[]{0, 0, 0, 0, 255, 0, 0, 0, 0, 255, 0, 0, 0, 0, 255, .3f * gain, .59f * gain, .11f * gain, 1, offset * 255};
    }

    /** A widget that starts moving when held, whatever it does with ordinary touches. */
    private final class Holdable extends AppWidgetHostView {
        Spot spot;
        private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        private float x, y, rawX, rawY;
        private boolean held;
        private final Runnable restyle = this::applyLook;
        private final Runnable hold = () -> {
            held = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, x, y, 0);
            super.dispatchTouchEvent(cancel); // so letting go doesn't also press something in the widget
            cancel.recycle();
            getParent().requestDisallowInterceptTouchEvent(true);
            edit(this);
            editor.begin(rawX, rawY); // the same finger can go straight on to drag it
        };

        Holdable(Context c) { super(c); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    held = false;
                    x = e.getX();
                    y = e.getY();
                    rawX = e.getRawX();
                    rawY = e.getRawY();
                    postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (held && editor != null) editor.drag(e.getRawX(), e.getRawY());
                    else if (Math.hypot(e.getX() - x, e.getY() - y) > slop) removeCallbacks(hold);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(hold);
                    if (held && editor != null) editor.drop();
            }
            if (!held) super.dispatchTouchEvent(e);
            return true;
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(hold);
            super.onDetachedFromWindow();
        }

        // The app redraws its widget whenever it likes, so the look is put back after every update and layout.
        @Override public void updateAppWidget(RemoteViews views) {
            super.updateAppWidget(views);
            if (restyle != null) post(restyle); // null while the superclass is still being built
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            post(restyle);
        }

        void applyLook() {
            if (spot == null || getWidth() == 0 || getHeight() == 0) return;
            List<Object> backs = new ArrayList<>();
            findBacks(this, backs);
            fade(backs, 255); // measure the widget as its app drew it
            float[] seen = sample();
            boolean light = seen[0] > .5f;
            if (spot.look == SOFT) fade(backs, light ? 165 : 115); // light cards need more, for their dark text
            boolean round = spot.look == SOFT && !backs.isEmpty();
            setOutlineProvider(!round ? ViewOutlineProvider.BACKGROUND : new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(a, 20)); }
            });
            setClipToOutline(round);
            if (spot.look == CLEAR) {
                // Without a background of its own, the widget is only text and pictures: keep them all, in white.
                boolean card = seen[1] > .5f;
                Paint p = new Paint();
                p.setColorFilter(new ColorMatrixColorFilter(card ? clear(seen[0], light) : clear(light ? 0 : 1, !light)));
                setLayerType(LAYER_TYPE_HARDWARE, p);
            } else setLayerType(LAYER_TYPE_NONE, null);
        }

        private void fade(List<Object> backs, int alpha) {
            for (Object o : backs) {
                if (o instanceof ImageView) ((ImageView) o).setImageAlpha(alpha);
                else ((Drawable) o).mutate().setAlpha(alpha);
            }
        }

        /** The most common brightness in the widget, and how much of it is filled, both 0 to 1. */
        private float[] sample() {
            int n = 40;
            Bitmap small = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.scale((float) n / getWidth(), (float) n / getHeight());
            try {
                draw(c);
            } catch (RuntimeException e) { // some pictures can only be drawn by the graphics chip
                return new float[]{0, 1};
            }
            int[] px = new int[n * n], count = new int[16];
            small.getPixels(px, 0, n, 0, 0, n, n);
            int filled = 0, most = 0;
            for (int p : px) {
                if (p >>> 24 < 60) continue;
                filled++;
                count[(int) (.3f * (p >> 16 & 255) + .59f * (p >> 8 & 255) + .11f * (p & 255)) >> 4]++;
            }
            for (int i = 0; i < 16; i++) if (count[i] > count[most]) most = i;
            return new float[]{filled == 0 ? 1 : most / 15f, (float) filled / px.length};
        }

        /** Collects whatever paints a card behind the content: large backgrounds, and pictures used as one. */
        private void findBacks(View v, List<Object> out) {
            boolean large = (long) v.getWidth() * v.getHeight() * 10 > (long) getWidth() * getHeight() * 6;
            if (v != this && !large) return;
            if (v != this && v.getBackground() != null) out.add(v.getBackground());
            if (!(v instanceof ViewGroup) || v instanceof android.widget.AdapterView) return;
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View k = g.getChildAt(i);
                if (k instanceof ImageView && i < g.getChildCount() - 1 && k.getWidth() >= g.getWidth() * .9f && k.getHeight() >= g.getHeight() * .9f) out.add(k);
                else findBacks(k, out);
            }
        }
    }
}
