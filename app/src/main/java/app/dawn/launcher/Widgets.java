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
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.UserHandle;
import android.os.UserManager;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The widgets between the clock and the home apps: a full-width column that scrolls if it gets too tall. */
final class Widgets {
    private static final int BIND = 11, CONFIGURE = 12, MIN_HEIGHT = 48, MAX_HEIGHT = 480;

    final ScrollView view;
    private final Activity a;
    private final SharedPreferences prefs;
    private final AppWidgetManager manager;
    private final AppWidgetHost host;
    private final LinearLayout column;

    Widgets(Activity a) {
        this.a = a;
        prefs = Ui.prefs(a);
        manager = AppWidgetManager.getInstance(a);
        host = new AppWidgetHost(a.getApplicationContext(), 1) {
            @Override protected AppWidgetHostView onCreateView(Context c, int id, AppWidgetProviderInfo info) { return new Holdable(c); }
        };
        column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        view = new ScrollView(a) {
            // Unless there is something to scroll, touches belong to the home screen's own gestures.
            @Override public boolean onTouchEvent(MotionEvent e) {
                return (canScrollVertically(1) || canScrollVertically(-1)) && super.onTouchEvent(e);
            }
        };
        view.setVerticalScrollBarEnabled(false);
        view.addView(column, -1, -2);
        show();
    }

    void start() { host.startListening(); }

    void stop() { host.stopListening(); }

    // --- saved list: "id:height,id:height", heights in dp -----------------------------------

    static List<int[]> saved(SharedPreferences p) {
        List<int[]> l = new ArrayList<>();
        for (String s : p.getString("widgets", "").split(",")) {
            if (s.isEmpty()) continue;
            String[] v = s.split(":");
            l.add(new int[]{Integer.parseInt(v[0]), Integer.parseInt(v[1])});
        }
        return l;
    }

    private void save(List<int[]> l) {
        StringBuilder s = new StringBuilder();
        for (int[] w : l) s.append(s.length() == 0 ? "" : ",").append(w[0]).append(':').append(w[1]);
        prefs.edit().putString("widgets", s.toString()).apply();
    }

    private void show() {
        column.removeAllViews();
        for (int[] w : saved(prefs)) {
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(w[0]);
            if (info == null) continue; // its app was removed
            AppWidgetHostView v = host.createView(a, w[0], info);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(a, w[1]));
            lp.topMargin = Ui.dp(a, 12);
            column.addView(v, lp);
            tellSize(v, w[1]);
        }
    }

    private void tellSize(AppWidgetHostView v, int height) {
        int width = a.getResources().getConfiguration().screenWidthDp - 56; // home screen side margins
        v.updateAppWidgetSize(null, width, height, width, height);
    }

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
        List<int[]> l = saved(prefs);
        int height = Math.round(info.minHeight / a.getResources().getDisplayMetrics().density);
        l.add(new int[]{id, Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, height))});
        save(l);
        show();
    }

    // --- changing -------------------------------------------------------------------------

    private void menu(AppWidgetHostView v) {
        int id = v.getAppWidgetId();
        List<int[]> l = saved(prefs);
        int at = 0;
        while (at < l.size() && l.get(at)[0] != id) at++;
        if (at == l.size()) return;
        int n = at;
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        names.add("Change height"); actions.add(() -> resize(v, l, n));
        if (n > 0) { names.add("Move up"); actions.add(() -> { Collections.swap(l, n, n - 1); save(l); show(); }); }
        if (n < l.size() - 1) { names.add("Move down"); actions.add(() -> { Collections.swap(l, n, n + 1); save(l); show(); }); }
        AppWidgetProviderInfo info = v.getAppWidgetInfo();
        if (Build.VERSION.SDK_INT >= 28 && info != null && info.configure != null
                && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0) {
            names.add("Widget settings"); actions.add(() -> openSetup(id, 0));
        }
        names.add("Remove"); actions.add(() -> { l.remove(n); save(l); host.deleteAppWidgetId(id); show(); });
        new AlertDialog.Builder(a).setItems(names.toArray(new String[0]), (d, i) -> actions.get(i).run()).show();
    }

    private void resize(AppWidgetHostView v, List<int[]> l, int n) {
        SeekBar bar = new SeekBar(a);
        bar.setMax(MAX_HEIGHT - MIN_HEIGHT);
        bar.setProgress(l.get(n)[1] - MIN_HEIGHT);
        bar.setPadding(Ui.dp(a, 28), Ui.dp(a, 24), Ui.dp(a, 28), Ui.dp(a, 8));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                l.get(n)[1] = MIN_HEIGHT + p;
                v.getLayoutParams().height = Ui.dp(a, MIN_HEIGHT + p);
                v.requestLayout();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { tellSize(v, l.get(n)[1]); save(l); }
        });
        AlertDialog d = new AlertDialog.Builder(a).setTitle("Height").setView(bar).setPositiveButton("Done", null).create();
        d.getWindow().setGravity(Gravity.BOTTOM);
        d.getWindow().setDimAmount(0); // so the change can be seen while dragging
        d.show();
    }

    /** A widget that opens its menu when held, whatever it does with ordinary touches. */
    private final class Holdable extends AppWidgetHostView {
        private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        private float x, y;
        private boolean held;
        private final Runnable hold = () -> {
            held = true;
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, x, y, 0);
            super.dispatchTouchEvent(cancel); // so letting go doesn't also press something in the widget
            cancel.recycle();
            menu(this);
        };

        Holdable(Context c) { super(c); }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    held = false;
                    x = e.getX();
                    y = e.getY();
                    postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.hypot(e.getX() - x, e.getY() - y) > slop) removeCallbacks(hold);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(hold);
            }
            if (!held) super.dispatchTouchEvent(e);
            return true;
        }

        @Override protected void onDetachedFromWindow() {
            removeCallbacks(hold);
            super.onDetachedFromWindow();
        }
    }
}
