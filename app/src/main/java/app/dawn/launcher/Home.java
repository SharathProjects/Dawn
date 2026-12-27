package app.dawn.launcher;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.SearchManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.content.pm.LauncherApps;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextClock;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The home screen and the app drawer that slides over it. */
public class Home extends Activity {
    static final int MAX_SLOTS = 8;

    private SharedPreferences prefs;
    private List<Apps.App> apps = Collections.emptyList();
    private View scrim;
    private FrameLayout home;
    private LinearLayout clockBox, slots;
    private TextClock clock;
    private TextView date, info;
    private LinearLayout drawer;
    private EditText search;
    private ListView list;
    private final Rows rows = new Rows();
    private Widgets widgets;
    private boolean iconsLoading;
    private String iconStyle = ""; // size and shape the current icons were drawn with
    private String pickFor; // setting that the next app chosen in the drawer is saved to, or null to open it
    private String batteryText = "";

    private final LauncherApps.Callback appChanges = new LauncherApps.Callback() {
        @Override public void onPackageAdded(String p, UserHandle u) { reload(); }
        @Override public void onPackageRemoved(String p, UserHandle u) { reload(); }
        @Override public void onPackageChanged(String p, UserHandle u) { reload(); }
        @Override public void onPackagesAvailable(String[] p, UserHandle u, boolean r) { reload(); }
        @Override public void onPackagesUnavailable(String[] p, UserHandle u, boolean r) { reload(); }
    };

    private final BroadcastReceiver ticks = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(i.getAction())) {
                batteryText = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)) + "%";
                showDate();
            } else {
                checkDay();
                showDate();
                showInfo();
            }
        }
    };

    // --- lifecycle ------------------------------------------------------------------------

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Ui.prefs(this);
        widgets = new Widgets(this);
        setContentView(build());
        getSystemService(LauncherApps.class).registerCallback(appChanges);
        DailyJob.schedule(this);
        reload();
        onPick(getIntent());
    }

    @Override protected void onDestroy() {
        getSystemService(LauncherApps.class).unregisterCallback(appChanges);
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        widgets.start();
    }

    @Override protected void onStop() {
        widgets.stop();
        super.onStop();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) { widgets.onResult(request, result == RESULT_OK); }

    @Override protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_TIME_TICK);
        registerReceiver(ticks, f);
        checkDay();
        style();
        showSlots();
        showInfo();
        rows.filter();
        loadIcons();
    }

    @Override protected void onPause() {
        unregisterReceiver(ticks);
        widgets.done();
        super.onPause();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        widgets.done();
        if (!onPick(i)) closeDrawer();
    }

    @Override public void onBackPressed() {
        widgets.done();
        closeDrawer();
    }

    private boolean onPick(Intent i) {
        if (i.getBooleanExtra("widget", false)) {
            i.removeExtra("widget");
            widgets.choose();
            return false;
        }
        String key = i.getStringExtra("pick");
        if (key == null) return false;
        i.removeExtra("pick");
        openDrawer(key);
        return true;
    }

    private void checkDay() {
        Wallpapers.IO.execute(() -> {
            if (Wallpapers.changeIfNewDay(this)) {
                DailyJob.schedule(this);
                runOnUiThread(this::style);
            }
        });
    }

    private void reload() {
        new Thread(() -> {
            List<Apps.App> l = Apps.load(this);
            runOnUiThread(() -> {
                apps = l;
                iconsLoading = false;
                if (!prefs.contains("slot0")) fillFirstSlots();
                showSlots();
                rows.filter();
                loadIcons();
            });
        }).start();
    }

    private void loadIcons() {
        List<Apps.App> l = apps;
        int size = Ui.dp(this, prefs.getInt("iconsize", 36)), shape = prefs.getInt("iconshape", Icons.ORIGINAL);
        String style = size + "/" + shape;
        if (iconsLoading || l.isEmpty() || !prefs.getBoolean("icons", true)) return;
        if (l.get(l.size() - 1).icon != null && style.equals(iconStyle)) return;
        iconsLoading = true;
        new Thread(() -> {
            Apps.loadIcons(this, l, size, shape);
            runOnUiThread(() -> {
                if (l != apps) return; // the list changed meanwhile and has its own icons coming
                iconsLoading = false;
                iconStyle = style;
                showSlots();
                rows.notifyDataSetChanged();
                loadIcons(); // in case the setting changed while drawing
            });
        }).start();
    }

    /** Puts the icon beside the name, on the outer side when the text is aligned right. */
    private void setIcon(TextView t, Apps.App a) {
        Bitmap b = a != null && prefs.getBoolean("icons", true) ? a.icon : null;
        Drawable d = b == null ? null : new BitmapDrawable(getResources(), b);
        boolean end = gravity() == Gravity.END;
        t.setCompoundDrawablesRelativeWithIntrinsicBounds(end ? null : d, null, end ? d : null, null);
        t.setCompoundDrawablePadding(Ui.dp(this, 16));
    }

    // --- views ----------------------------------------------------------------------------

    private View build() {
        FrameLayout root = new FrameLayout(this);
        scrim = new View(this);
        root.addView(scrim, -1, -1);

        home = new Swipes(this);
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(Ui.dp(this, 28), Ui.dp(this, 40), Ui.dp(this, 28), Ui.dp(this, 36));

        clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextSize(68);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-thin", 0));
        clock.setIncludeFontPadding(false);
        clock.setOnClickListener(v -> open(new Intent(AlarmClock.ACTION_SHOW_ALARMS)));
        date = Ui.text(this, "", 17, Ui.WHITE);
        date.setOnClickListener(v -> open(new Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon()
                .appendPath("time").appendPath("" + System.currentTimeMillis()).build())));
        info = Ui.text(this, "", 14, Ui.DIM);
        for (TextView t : new TextView[]{clock, date, info}) {
            t.setTextColor(t == info ? Ui.DIM : Ui.WHITE);
            shadow(t);
            t.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            clockBox.addView(t, -2, -2);
        }
        slots = new LinearLayout(this);
        slots.setOrientation(LinearLayout.VERTICAL);
        inner.addView(clockBox, -1, -2);
        inner.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        inner.addView(slots, -1, -2);
        home.addView(inner, -1, -1);
        home.addView(widgets.view, -1, -1);
        root.addView(home, -1, -1);

        drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(0xCC0B0B0F);
        drawer.setClickable(true);
        drawer.setVisibility(View.GONE);
        search = new EditText(this);
        search.setTextSize(22);
        search.setTypeface(Ui.light());
        search.setTextColor(Ui.WHITE);
        search.setHintTextColor(0x80FFFFFF);
        search.setBackground(null);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setPadding(Ui.dp(this, 28), Ui.dp(this, 20), Ui.dp(this, 28), Ui.dp(this, 14));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { rows.filter(); rows.autoLaunch(); }
        });
        search.setOnEditorActionListener((v, id, e) -> { if (rows.getCount() > 0) rows.click(0); return true; });
        list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        list.setFastScrollEnabled(true);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, Ui.dp(this, 24));
        list.setAdapter(rows);
        list.setOnItemClickListener((p, v, i, id) -> rows.click(i));
        list.setOnItemLongClickListener((p, v, i, id) -> {
            if (pickFor == null && rows.items.get(i) instanceof Apps.App) appMenu((Apps.App) rows.items.get(i), null);
            return true;
        });
        // Pulling down at the top of the list closes the drawer.
        list.setOnTouchListener(new View.OnTouchListener() {
            float from = -1;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (list.canScrollVertically(-1) || e.getAction() == MotionEvent.ACTION_UP) from = -1;
                else if (from < 0) from = e.getY();
                else if (e.getY() - from > Ui.dp(Home.this, 90)) { from = -1; closeDrawer(); }
                return false;
            }
        });
        drawer.addView(search, -1, -2);
        drawer.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(drawer, -1, -1);

        Ui.edgeToEdge(this, home);
        drawer.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom());
            return in;
        });
        return root;
    }

    private static void shadow(TextView t) { t.setShadowLayer(10, 0, 1, 0x99000000); }

    private int gravity() { return new int[]{Gravity.START, Gravity.CENTER_HORIZONTAL, Gravity.END}[prefs.getInt("align", 0)]; }

    /** Applies everything the settings screen can change. */
    private void style() {
        int dim = prefs.getInt("dim", -1); // percent, -1 = by brightness of the wallpaper
        float alpha = dim < 0 ? .05f + .55f * prefs.getFloat("light", .4f) : dim / 100f;
        scrim.setBackgroundColor(Math.round(alpha * 255) << 24);
        clockBox.setGravity(gravity());
        slots.setGravity(gravity());
        clock.setVisibility(prefs.getBoolean("clock", true) ? View.VISIBLE : View.GONE);
        if (prefs.getBoolean("statusbar", true)) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        showDate();
    }

    private void showDate() {
        String d = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM"), new Date()).toString();
        date.setText(prefs.getBoolean("battery", true) && !batteryText.isEmpty() ? d + "  ·  " + batteryText : d);
    }

    /** Next alarm and screen time. */
    private void showInfo() {
        AlarmManager.AlarmClockInfo a = getSystemService(AlarmManager.class).getNextAlarmClock();
        String alarm = a != null && a.getTriggerTime() - System.currentTimeMillis() < 86_400_000
                ? "Alarm " + DateFormat.getTimeFormat(this).format(new Date(a.getTriggerTime())) : "";
        boolean wantUsage = prefs.getBoolean("usage", false);
        new Thread(() -> {
            String used = wantUsage ? screenTime() : "";
            String s = alarm.isEmpty() || used.isEmpty() ? alarm + used : alarm + "  ·  " + used;
            runOnUiThread(() -> {
                info.setText(s);
                info.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
            });
        }).start();
    }

    private String screenTime() {
        long now = System.currentTimeMillis();
        long midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        UsageEvents events = getSystemService(UsageStatsManager.class).queryEvents(midnight, now);
        if (events == null || !events.hasNextEvent()) return "";
        UsageEvents.Event e = new UsageEvents.Event();
        String open = null;
        long since = 0, total = 0;
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            if (e.getEventType() == 27) open = null; // DEVICE_STARTUP: the phone was off, so don't count the gap
            boolean resumed = e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND;
            boolean ended = e.getEventType() == UsageEvents.Event.MOVE_TO_BACKGROUND && e.getPackageName().equals(open)
                    || e.getEventType() == 16 || e.getEventType() == 26; // SCREEN_NON_INTERACTIVE, DEVICE_SHUTDOWN
            if (!resumed && !ended) continue;
            if (open != null && !open.equals(getPackageName())) total += e.getTimeStamp() - since;
            open = resumed ? e.getPackageName() : null;
            since = e.getTimeStamp();
        }
        if (open != null && !open.equals(getPackageName())) total += now - since;
        long min = total / 60_000;
        return (min >= 60 ? min / 60 + "h " : "") + min % 60 + "m on screen";
    }

    // --- home apps ------------------------------------------------------------------------

    private Apps.App find(String key) {
        for (Apps.App a : apps) if (a.key.equals(key)) return a;
        return null;
    }

    /** First start: phone, messages, browser and camera, so the screen isn't empty. */
    private void fillFirstSlots() {
        Intent[] wanted = {new Intent(Intent.ACTION_DIAL), new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)};
        SharedPreferences.Editor e = prefs.edit().putString("slot0", "");
        int slot = 0;
        for (Intent i : wanted) {
            ResolveInfo r = getPackageManager().resolveActivity(i, 0);
            if (r == null) continue;
            for (Apps.App a : apps) if (a.component.getPackageName().equals(r.activityInfo.packageName)) {
                e.putString("slot" + slot, a.key).putString("slot" + slot++ + "name", a.label);
                break;
            }
        }
        e.apply();
    }

    private void showSlots() {
        slots.removeAllViews();
        int n = prefs.getInt("slots", 5);
        for (int i = 0; i < n; i++) {
            String id = "slot" + i, key = prefs.getString(id, "");
            Apps.App app = find(key);
            boolean set = app != null || apps.isEmpty() && !key.isEmpty(); // apps still loading: use the saved name
            TextView t = Ui.text(this, app != null ? app.label : set ? prefs.getString(id + "name", "") : "+", prefs.getInt("size", 26), set ? Ui.WHITE : 0x80FFFFFF);
            if (!set) t.setContentDescription("Choose an app");
            t.setTypeface(Ui.light());
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(0, Ui.dp(this, 9), Ui.dp(this, 0), Ui.dp(this, 9));
            t.setMinWidth(Ui.dp(this, 72));
            t.setGravity(gravity() | Gravity.CENTER_VERTICAL);
            setIcon(t, app);
            shadow(t);
            t.setOnClickListener(v -> { if (app != null) Apps.launch(this, app); else openDrawer(id); });
            t.setOnLongClickListener(v -> {
                if (app != null) appMenu(app, id); else openDrawer(id);
                return true;
            });
            slots.addView(t, -2, -2);
        }
        if (!prefs.getBoolean("hinted", false)) {
            TextView hint = Ui.text(this, "Swipe up for all apps. Hold the background for settings.", 14, Ui.DIM);
            shadow(hint);
            hint.setPadding(0, Ui.dp(this, 14), 0, 0);
            slots.addView(hint, -2, -2);
        }
    }

    // --- menus ----------------------------------------------------------------------------

    private void appMenu(Apps.App a, String slot) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        LauncherApps la = getSystemService(LauncherApps.class);
        if (la.hasShortcutHostPermission()) {
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery().setPackage(a.component.getPackageName())
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST);
            try {
                List<ShortcutInfo> found = la.getShortcuts(q, a.user);
                if (found != null) for (ShortcutInfo s : found) {
                    if (names.size() == 5) break;
                    names.add("›  " + s.getShortLabel());
                    actions.add(() -> {
                        try { la.startShortcut(s, null, null); } catch (RuntimeException e) { Ui.toast(this, "Can't open this shortcut"); }
                    });
                }
            } catch (IllegalStateException e) { /* profile is locked: no shortcuts */ }
        }
        if (slot != null) {
            names.add("Change app"); actions.add(() -> openDrawer(slot));
            names.add("Remove from home"); actions.add(() -> { prefs.edit().putString(slot, "").apply(); showSlots(); });
        } else {
            names.add("Add to home"); actions.add(() -> addToHome(a));
            boolean hidden = Apps.hidden(this).contains(a.key);
            names.add(hidden ? "Unhide" : "Hide"); actions.add(() -> { Apps.setHidden(this, a.key, !hidden); rows.filter(); });
        }
        names.add("Rename"); actions.add(() -> rename(a));
        names.add("App info"); actions.add(() -> la.startAppDetailsActivity(a.component, a.user, null, null));
        names.add("Uninstall"); actions.add(() -> open(new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.component.getPackageName(), null))
                .putExtra(Intent.EXTRA_USER, a.user)));
        new AlertDialog.Builder(this).setTitle(a.label)
                .setItems(names.toArray(new String[0]), (d, i) -> actions.get(i).run()).show();
    }

    private void addToHome(Apps.App a) {
        int n = prefs.getInt("slots", 5);
        for (int i = 0; i < MAX_SLOTS; i++) {
            if (i < n && find(prefs.getString("slot" + i, "")) != null) continue;
            prefs.edit().putString("slot" + i, a.key).putString("slot" + i + "name", a.label).putInt("slots", Math.max(n, i + 1)).apply();
            showSlots();
            Ui.toast(this, a.label + " added to home");
            return;
        }
        Ui.toast(this, "Home is full. Hold an app there to replace it.");
    }

    private void rename(Apps.App a) {
        EditText e = new EditText(this);
        e.setText(a.label);
        e.setSingleLine(true);
        e.selectAll();
        FrameLayout f = new FrameLayout(this);
        f.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle("Rename").setView(f)
                .setPositiveButton("Save", (d, w) -> {
                    String s = e.getText().toString().trim();
                    if (!s.isEmpty()) prefs.edit().putString("name:" + a.key, s).apply();
                    reload();
                })
                .setNeutralButton("Original name", (d, w) -> { prefs.edit().remove("name:" + a.key).apply(); reload(); })
                .setNegativeButton("Cancel", null).show();
    }

    private boolean open(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Ui.toast(this, "No app can do this");
            return false;
        }
    }

    // --- drawer ---------------------------------------------------------------------------

    private void openDrawer(String pick) {
        pickFor = pick;
        prefs.edit().putBoolean("hinted", true).apply();
        search.setHint(pick == null ? "Search" : "Choose an app");
        search.setText("");
        rows.filter();
        list.setSelection(0);
        drawer.setVisibility(View.VISIBLE);
        drawer.setAlpha(0);
        drawer.setTranslationY(Ui.dp(this, 60));
        drawer.animate().alpha(1).translationY(0).setDuration(160).start();
        home.animate().alpha(0).setDuration(100).start();
        search.requestFocus();
        if (prefs.getBoolean("keyboard", true))
            search.post(() -> getSystemService(InputMethodManager.class).showSoftInput(search, 0));
    }

    private void closeDrawer() {
        if (drawer.getVisibility() == View.GONE) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
        drawer.animate().alpha(0).translationY(Ui.dp(this, 60)).setDuration(120).withEndAction(() -> drawer.setVisibility(View.GONE)).start();
        home.animate().alpha(1).setDuration(160).start();
        pickFor = null;
        showSlots();
    }

    private void choose(Apps.App a) {
        if (pickFor == null) {
            Apps.launch(this, a);
        } else {
            prefs.edit().putString(pickFor, a.key).putString(pickFor + "name", a.label).apply();
            if (!pickFor.startsWith("slot")) startActivity(new Intent(this, Settings.class));
        }
        closeDrawer();
    }

    /** One line in the drawer that isn't an app. */
    private static final class Action {
        final String label;
        final Runnable run;
        Action(String label, Runnable run) { this.label = label; this.run = run; }
    }

    private final class Rows extends BaseAdapter {
        List<Object> items = new ArrayList<>();
        private int appCount;

        void filter() {
            String q = search.getText().toString().trim();
            Set<String> hidden = Apps.hidden(Home.this);
            List<Object> out = new ArrayList<>();
            if (q.isEmpty()) {
                for (Apps.App a : apps) if (!hidden.contains(a.key)) out.add(a);
            } else {
                for (int rank = 0; rank <= 3; rank++)
                    for (Apps.App a : apps) if (!hidden.contains(a.key) && Apps.rank(a.label, q) == rank) out.add(a);
            }
            appCount = out.size();
            if (!q.isEmpty() && pickFor == null) {
                String sum = Calc.eval(q);
                if (sum != null) out.add(0, new Action("= " + sum, () -> {
                    getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("result", sum));
                    Ui.toast(Home.this, "Copied " + sum);
                }));
                out.add(new Action("Search the web for “" + q + "”", () -> {
                    if (getPackageManager().resolveActivity(new Intent(Intent.ACTION_WEB_SEARCH), 0) == null)
                        open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
                    else open(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q));
                }));
                out.add(new Action("Find “" + q + "” in Play Store", () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + Uri.encode(q))))));
            }
            items = out;
            notifyDataSetChanged();
        }

        void autoLaunch() {
            if (appCount == 1 && search.length() > 1 && pickFor == null && prefs.getBoolean("autolaunch", true)
                    && items.get(0) instanceof Apps.App) click(0);
        }

        void click(int i) {
            Object o = items.get(i);
            if (o instanceof Apps.App) choose((Apps.App) o); else ((Action) o).run.run();
        }

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup parent) {
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = new LinearLayout(Home.this);
                row.setPadding(Ui.dp(Home.this, 28), Ui.dp(Home.this, 11), Ui.dp(Home.this, 28), Ui.dp(Home.this, 11));
                TextView t = Ui.text(Home.this, "", 22, Ui.WHITE);
                t.setTypeface(Ui.light());
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setGravity(Gravity.CENTER_VERTICAL);
                row.addView(t, -2, -2);
            }
            TextView t = (TextView) row.getChildAt(0);
            Object o = items.get(i);
            boolean app = o instanceof Apps.App;
            row.setGravity(app ? gravity() : Gravity.START);
            setIcon(t, app ? (Apps.App) o : null);
            t.setText(app ? ((Apps.App) o).label : ((Action) o).label);
            t.setTextSize(app ? 22 : 17);
            t.setTextColor(app ? Ui.WHITE : Ui.ACCENT);
            return row;
        }
    }

    // --- gestures -------------------------------------------------------------------------

    private void swipe(int dx, int dy) {
        if (dy < 0) openDrawer(null);
        else if (dy > 0) {
            if (prefs.getBoolean("downsearch", false)) openDrawer(null); else notifications();
        } else {
            String id = dx < 0 ? "left" : "right";
            Apps.App a = find(prefs.getString(id, ""));
            if (a != null) Apps.launch(this, a);
            else if (dx < 0) open(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
            else open(new Intent(Intent.ACTION_DIAL));
        }
    }

    @SuppressWarnings("JavaReflectionMemberAccess")
    private void notifications() {
        try {
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar"));
        } catch (ReflectiveOperationException e) {
            Ui.toast(this, "This phone doesn't allow opening notifications");
        }
    }

    /** Home layout that catches swipes even when they start on an app name or a widget. */
    private final class Swipes extends FrameLayout {
        private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop() * 3;
        private float x, y;
        private boolean done;
        private final GestureDetector taps = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public void onLongPress(MotionEvent e) {
                if (done) return;
                prefs.edit().putBoolean("hinted", true).apply();
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                startActivity(new Intent(Home.this, Settings.class));
            }
        });

        Swipes(Context c) { super(c); }

        private boolean track(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getX(); y = e.getY(); done = false; }
            float dx = e.getX() - x, dy = e.getY() - y;
            if (done || e.getActionMasked() != MotionEvent.ACTION_MOVE || Math.max(Math.abs(dx), Math.abs(dy)) < slop) return false;
            done = true;
            if (Math.abs(dy) > Math.abs(dx)) swipe(0, (int) Math.signum(dy)); else swipe((int) Math.signum(dx), 0);
            return true;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return track(e); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            // onInterceptTouchEvent has already seen the first DOWN; tracking it again is harmless.
            track(e);
            if (!done || e.getActionMasked() != MotionEvent.ACTION_MOVE) taps.onTouchEvent(e);
            return true;
        }
    }
}
