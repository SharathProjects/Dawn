package app.dawn.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The installed apps, with the user's own names and hidden list applied. */
final class Apps {
    static final class App {
        final String key, label;
        final ComponentName component;
        final UserHandle user;
        private final LauncherActivityInfo info;
        volatile Bitmap icon; // null until loadIcons has reached it

        App(String key, String label, LauncherActivityInfo info, UserHandle user) {
            this.key = key;
            this.label = label;
            this.info = info;
            this.component = info.getComponentName();
            this.user = user;
        }
    }

    static List<App> load(Context c) {
        LauncherApps la = c.getSystemService(LauncherApps.class);
        UserManager um = c.getSystemService(UserManager.class);
        SharedPreferences p = Ui.prefs(c);
        List<App> out = new ArrayList<>();
        for (UserHandle user : la.getProfiles()) {
            boolean own = user.equals(Process.myUserHandle());
            for (LauncherActivityInfo a : la.getActivityList(null, user)) {
                ComponentName cn = a.getComponentName();
                if (own && cn.getPackageName().equals(c.getPackageName())) continue;
                String key = cn.flattenToShortString() + "#" + um.getSerialNumberForUser(user);
                String label = p.getString("name:" + key, a.getLabel() + (own ? "" : " (work)"));
                out.add(new App(key, label, a, user));
            }
        }
        Collator collator = Collator.getInstance();
        Collections.sort(out, (a, b) -> collator.compare(a.label, b.label));
        return out;
    }

    /** Draws every icon at the size it is shown, so the full-size artwork isn't kept in memory. */
    static void loadIcons(Context c, List<App> apps, int size, int shape) {
        for (App a : apps) {
            Bitmap b = Icons.draw(a.info.getIcon(0), size, shape);
            if (!a.user.equals(Process.myUserHandle())) { // work profile: add Android's briefcase badge
                Drawable d = c.getPackageManager().getUserBadgedIcon(new BitmapDrawable(c.getResources(), b), a.user);
                b = Icons.draw(d, size, Icons.ORIGINAL);
            }
            a.icon = b;
        }
    }

    static Set<String> hidden(Context c) {
        return new HashSet<>(Ui.prefs(c).getStringSet("hidden", Collections.emptySet()));
    }

    static void setHidden(Context c, String key, boolean hide) {
        Set<String> h = hidden(c);
        if (hide) h.add(key); else h.remove(key);
        Ui.prefs(c).edit().putStringSet("hidden", h).apply();
    }

    static boolean launch(Context c, App a) {
        try {
            c.getSystemService(LauncherApps.class).startMainActivity(a.component, a.user, null, null);
            return true;
        } catch (RuntimeException e) { // app was disabled or removed a moment ago
            Ui.toast(c, "Can't open " + a.label);
            return false;
        }
    }

    /** Lower is better, -1 is no match: start of name, start of a word, initials, anywhere. */
    static int rank(String label, String query) {
        String l = label.toLowerCase(), q = query.toLowerCase().trim();
        if (l.startsWith(q)) return 0;
        if (l.contains(" " + q)) return 1;
        StringBuilder initials = new StringBuilder();
        for (String w : l.split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) initials.append(w.charAt(0));
        if (q.length() > 1 && initials.indexOf(q) == 0) return 2;
        return l.replace(" ", "").contains(q.replace(" ", "")) ? 3 : -1;
    }
}
