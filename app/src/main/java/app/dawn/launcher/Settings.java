package app.dawn.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.WallpaperManager;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;

/** One plain list of settings. Rows are rebuilt after every change, so each shows its live value. */
public class Settings extends Activity {
    private SharedPreferences prefs;
    private LinearLayout box;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Ui.prefs(this);
        ScrollView scroll = new ScrollView(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 16), Ui.dp(this, 24), Ui.dp(this, 40));
        scroll.addView(box);
        LinearLayout frame = new LinearLayout(this);
        frame.addView(scroll, -1, -1);
        Ui.edgeToEdge(this, frame);
        setContentView(frame);
    }

    @Override protected void onResume() {
        super.onResume();
        show();
    }

    private void show() {
        box.removeAllViews();
        TextView title = Ui.text(this, "Dawn", 34, Ui.WHITE);
        title.setTypeface(Ui.light());
        title.setPadding(0, Ui.dp(this, 12), 0, 0);
        box.addView(title);

        if (!isDefault()) row("Make Dawn your home screen", "Not set yet", this::becomeDefault);

        head("Wallpaper");
        String now = Wallpapers.current(this);
        if (!now.isEmpty()) {
            row(Wallpapers.title(this, now), Wallpapers.credit(now), () -> startActivity(new Intent(this, Gallery.class).putExtra("key", now)));
        }
        row("Next wallpaper", "Skip to another one now", () -> {
            Ui.toast(this, "Changing…");
            Wallpapers.IO.execute(() -> {
                boolean ok = Wallpapers.next(this);
                runOnUiThread(() -> { if (!ok) Ui.toast(this, "Couldn't download it. Check your connection."); if (!isDestroyed()) show(); });
            });
        });
        row("Browse the collection", Wallpapers.all(this).size() + " wallpapers", () -> startActivity(new Intent(this, Gallery.class)));
        toggle("New wallpaper every day", "daily", true, () -> DailyJob.schedule(this));
        row("Pick from", kindNames(), this::chooseKinds);
        int[] where = {WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK, WallpaperManager.FLAG_SYSTEM, WallpaperManager.FLAG_LOCK};
        choice("Show it on", "where", where[0], where, "Home and lock screen", "Home screen", "Lock screen");
        toggle("Download on Wi-Fi only", "wifi", false, () -> DailyJob.schedule(this));

        head("Home screen");
        choice("Number of apps", "slots", 5, new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8}, "0", "1", "2", "3", "4", "5", "6", "7", "8");
        toggle("App icons", "icons", true, null);
        if (prefs.getBoolean("icons", true)) {
            int size = prefs.getInt("iconsize", 36), shape = prefs.getInt("iconshape", Icons.ORIGINAL);
            iconChoice("Icon size", "iconsize", size, new int[]{28, 36, 44, 52}, new String[]{"Small", "Medium", "Large", "Extra large"}, v -> icon(v, shape));
            iconChoice("Icon shape", "iconshape", shape, new int[]{0, 1, 2, 3, 4, 5}, Icons.NAMES, v -> icon(size, v));
        }
        int count = Widgets.saved(prefs).size();
        row("Add a widget", count == 0 ? "None yet" : count + " on home. Hold one to move, resize or change its look.",
                () -> startActivity(new Intent(this, Home.class).putExtra("widget", true)));
        choice("Alignment", "align", 0, new int[]{0, 1, 2}, "Left", "Centre", "Right");
        choice("Text size", "size", 26, new int[]{20, 23, 26, 30, 34}, "Extra small", "Small", "Medium", "Large", "Extra large");
        choice("Darken wallpaper", "dim", -1, new int[]{-1, 0, 20, 40, 60}, "Automatic", "Off", "A little", "Medium", "A lot");
        toggle("Clock", "clock", true, null);
        toggle("Battery level", "battery", true, null);
        boolean usage = prefs.getBoolean("usage", false);
        row("Screen time today", !usage ? "Off" : usageAllowed() ? "On" : "Needs permission: tap to allow", () -> {
            if (usage && usageAllowed()) prefs.edit().putBoolean("usage", false).apply();
            else {
                prefs.edit().putBoolean("usage", true).apply();
                if (!usageAllowed()) open(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
            }
            show();
        });
        toggle("Status bar", "statusbar", true, null);

        head("Gestures");
        row("Swipe left", gestureApp("left", "Camera"), () -> pick("left"));
        row("Swipe right", gestureApp("right", "Phone"), () -> pick("right"));
        row("Swipe down", prefs.getBoolean("downsearch", false) ? "Search" : "Notifications", () -> {
            prefs.edit().putBoolean("downsearch", !prefs.getBoolean("downsearch", false)).apply();
            show();
        });

        head("App list");
        toggle("Open keyboard straight away", "keyboard", true, null);
        toggle("Open the app when only one matches", "autolaunch", true, null);
        row("Hidden apps", Apps.hidden(this).size() + " hidden", this::showHidden);
    }

    // --- rows -----------------------------------------------------------------------------

    private void head(String s) {
        TextView t = Ui.text(this, s, 14, Ui.ACCENT);
        t.setPadding(0, Ui.dp(this, 28), 0, Ui.dp(this, 4));
        box.addView(t);
    }

    private void row(String title, String value, Runnable tap) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setMinimumHeight(Ui.dp(this, 56));
        l.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        l.addView(Ui.text(this, title, 18, Ui.WHITE));
        l.addView(Ui.text(this, value, 14, Ui.DIM));
        l.setOnClickListener(v -> tap.run());
        box.addView(l, -1, -2);
    }

    private void toggle(String title, String key, boolean def, Runnable after) {
        boolean on = prefs.getBoolean(key, def);
        row(title, on ? "On" : "Off", () -> {
            prefs.edit().putBoolean(key, !on).apply();
            if (after != null) after.run();
            show();
        });
    }

    private void choice(String title, String key, int def, int[] values, String... names) {
        int at = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == prefs.getInt(key, def)) at = i;
        int selected = at;
        row(title, names[at], () -> new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, selected, (d, i) -> {
            prefs.edit().putInt(key, values[i]).apply();
            d.dismiss();
            show();
        }).show());
    }

    /** Like choice, with a picture of each option. */
    private void iconChoice(String title, String key, int now, int[] values, String[] names, IntFunction<Drawable> picture) {
        int at = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == now) at = i;
        int selected = at;
        row(title, names[at], () -> new AlertDialog.Builder(this).setTitle(title).setAdapter(new ArrayAdapter<String>(this, 0, names) {
            @Override public View getView(int i, View old, ViewGroup parent) {
                TextView t = Ui.text(Settings.this, names[i], 18, i == selected ? Ui.ACCENT : Ui.WHITE);
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(Ui.dp(Settings.this, 24), Ui.dp(Settings.this, 8), Ui.dp(Settings.this, 24), Ui.dp(Settings.this, 8));
                t.setCompoundDrawablesRelativeWithIntrinsicBounds(picture.apply(values[i]), null, null, null);
                t.setCompoundDrawablePadding(Ui.dp(Settings.this, 20));
                return t;
            }
        }, (d, i) -> {
            prefs.edit().putInt(key, values[i]).apply();
            show();
        }).show());
    }

    /** Dawn's own icon, as an example. */
    private Drawable icon(int size, int shape) {
        return new BitmapDrawable(getResources(), Icons.draw(getApplicationInfo().loadIcon(getPackageManager()), Ui.dp(this, size), shape));
    }

    // --- what the rows do -----------------------------------------------------------------

    private String kindNames() {
        String k = Wallpapers.kinds(this);
        List<String> l = new ArrayList<>();
        for (int i = 0; i < 4; i++) if (k.indexOf(Wallpapers.KINDS.charAt(i)) >= 0) l.add(Wallpapers.KIND_NAMES[i]);
        return String.join(", ", l);
    }

    private void chooseKinds() {
        boolean[] on = new boolean[4];
        for (int i = 0; i < 4; i++) on[i] = Wallpapers.kinds(this).indexOf(Wallpapers.KINDS.charAt(i)) >= 0;
        new AlertDialog.Builder(this).setTitle("Pick from").setMultiChoiceItems(Wallpapers.KIND_NAMES, on, (d, i, c) -> on[i] = c)
                .setPositiveButton("Done", (d, w) -> {
                    StringBuilder k = new StringBuilder();
                    for (int i = 0; i < 4; i++) if (on[i]) k.append(Wallpapers.KINDS.charAt(i));
                    if (k.length() == 0) { Ui.toast(this, "Choose at least one"); return; }
                    prefs.edit().putString("kinds", k.toString()).apply();
                    DailyJob.schedule(this);
                    show();
                }).show();
    }

    private String gestureApp(String id, String standard) { return prefs.getString(id + "name", standard); }

    private void pick(String id) { startActivity(new Intent(this, Home.class).putExtra("pick", id)); }

    private void showHidden() {
        List<Apps.App> l = new ArrayList<>();
        Set<String> hidden = Apps.hidden(this);
        for (Apps.App a : Apps.load(this)) if (hidden.contains(a.key)) l.add(a);
        if (l.isEmpty()) { Ui.toast(this, "Hold an app in the app list to hide it"); return; }
        String[] names = l.stream().map(a -> a.label).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("Hidden apps").setItems(names, (d, i) -> {
            Apps.App a = l.get(i);
            new AlertDialog.Builder(this).setTitle(a.label)
                    .setPositiveButton("Open", (d2, w) -> Apps.launch(this, a))
                    .setNegativeButton("Unhide", (d2, w) -> { Apps.setHidden(this, a.key, false); show(); }).show();
        }).show();
    }

    private boolean usageAllowed() {
        return getSystemService(AppOpsManager.class).checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    private boolean isDefault() {
        android.content.pm.ResolveInfo r = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        return r != null && r.activityInfo.packageName.equals(getPackageName());
    }

    private void becomeDefault() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
                return;
            }
        }
        open(new Intent(android.provider.Settings.ACTION_HOME_SETTINGS));
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (RuntimeException e) { Ui.toast(this, "This phone has no such page"); }
    }
}
