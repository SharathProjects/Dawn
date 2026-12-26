package app.dawn.launcher;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.net.ConnectivityManager;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The collection and the daily change. A wallpaper is a key whose first letter is its kind:
 * p = photo (Picsum id), a = art (Art Institute of Chicago image id), n = space (NASA id~size),
 * g = minimal (a number, drawn on the phone).
 */
final class Wallpapers {
    static final String KINDS = "pang";
    static final String[] KIND_NAMES = {"Photos", "Art", "Space", "Minimal"};
    static final int MINIMAL_COUNT = 600;
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final long CACHE_LIMIT = 25_000_000;

    private static List<String[]> all; // {key, title}

    static synchronized List<String[]> all(Context c) {
        if (all != null) return all;
        List<String[]> l = new ArrayList<>(2600);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("index.txt")))) {
            for (String s; (s = r.readLine()) != null; ) l.add(s.split("\t", 2));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        Collections.shuffle(l, new Random(7)); // the file is grouped by artist; mix it for browsing
        for (int i = 0; i < MINIMAL_COUNT; i++) l.add(new String[]{"g" + i, "Minimal no. " + (i + 1)});
        return all = l;
    }

    static String title(Context c, String key) {
        for (String[] w : all(c)) if (w[0].equals(key)) return w[1];
        return "Minimal";
    }

    static String credit(String key) {
        switch (key.isEmpty() ? ' ' : key.charAt(0)) {
            case 'p': return "Photo from Unsplash, via Picsum";
            case 'a': return "Art Institute of Chicago, public domain";
            case 'n': return "NASA image library";
            default: return "Drawn on your phone";
        }
    }

    // --- settings -------------------------------------------------------------------------

    static boolean daily(Context c) { return Ui.prefs(c).getBoolean("daily", true); }

    static boolean wifiOnly(Context c) { return Ui.prefs(c).getBoolean("wifi", false); }

    static String kinds(Context c) { return Ui.prefs(c).getString("kinds", KINDS); }

    static String current(Context c) { return Ui.prefs(c).getString("now", ""); }

    static Set<String> loved(Context c) {
        return new HashSet<>(Ui.prefs(c).getStringSet("loved", Collections.emptySet()));
    }

    /** Flips the heart and returns the new state. */
    static boolean toggleLoved(Context c, String key) {
        Set<String> s = loved(c);
        boolean now = !s.remove(key);
        if (now) s.add(key);
        Ui.prefs(c).edit().putStringSet("loved", s).apply();
        return now;
    }

    // --- choosing -------------------------------------------------------------------------

    /** Shuffled once with a fixed seed, then walked one step a day: no repeats until every one has been shown. */
    static String pick(List<String> keys, long seed, long step) {
        List<String> l = new ArrayList<>(keys);
        Collections.shuffle(l, new Random(seed));
        return l.get((int) Math.floorMod(step, (long) l.size()));
    }

    private static String pick(Context c, long day) {
        SharedPreferences p = Ui.prefs(c);
        if (!p.contains("seed")) p.edit().putLong("seed", System.nanoTime()).apply();
        String kinds = kinds(c);
        List<String> keys = new ArrayList<>();
        for (String[] w : all(c)) if (kinds.indexOf(w[0].charAt(0)) >= 0) keys.add(w[0]);
        return pick(keys, p.getLong("seed", 0), day + p.getLong("skip", 0));
    }

    // --- changing (call on IO) ------------------------------------------------------------

    /** Returns true when a new day's wallpaper was set. */
    static boolean changeIfNewDay(Context c) {
        long today = LocalDate.now().toEpochDay();
        if (!daily(c) || Ui.prefs(c).getLong("day", 0) == today) return false;
        // With no connection a minimal one is drawn instead, so the wallpaper still changes.
        return set(c, pick(c, today)) || set(c, "g" + today);
    }

    /** Moves on to the next wallpaper now. */
    static boolean next(Context c) {
        SharedPreferences p = Ui.prefs(c);
        long skip = p.getLong("skip", 0) + 1;
        p.edit().putLong("skip", skip).commit();
        return set(c, pick(c, LocalDate.now().toEpochDay()));
    }

    /** Sets this wallpaper; it stays until the next day. */
    static boolean set(Context c, String key) {
        try {
            Point size = screen(c);
            Bitmap b = image(c, key, size.x, size.y);
            int where = Ui.prefs(c).getInt("where", WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
            WallpaperManager.getInstance(c).setBitmap(b, null, true, where);
            Ui.prefs(c).edit().putString("now", key).putLong("day", LocalDate.now().toEpochDay())
                    .putFloat("light", brightness(b)).commit();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static boolean prefetch(Context c, long day) {
        try {
            String key = pick(c, day);
            if (key.charAt(0) != 'g') download(c, url(key, screen(c)));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    // --- images ---------------------------------------------------------------------------

    static Point screen(Context c) {
        Point p = new Point();
        c.getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(p);
        return new Point(Math.min(p.x, p.y), Math.max(p.x, p.y));
    }

    static Bitmap image(Context c, String key, int w, int h) throws IOException {
        if (key.charAt(0) == 'g') return Minimal.draw(Long.parseLong(key.substring(1)), w, h);
        return crop(download(c, url(key, screen(c))), w, h, inset(key));
    }

    static Bitmap thumb(Context c, String key, int w, int h) throws IOException {
        if (key.charAt(0) == 'g') return Minimal.draw(Long.parseLong(key.substring(1)), w, h);
        return crop(download(c, thumbUrl(key)), w, h, inset(key));
    }

    /** Trims scan borders: paper edges on the art, thin frames on some space images. */
    private static float inset(String key) {
        return key.charAt(0) == 'a' ? .05f : key.charAt(0) == 'n' ? .03f : 0;
    }

    static String url(String key, Point size) {
        String id = key.substring(1);
        switch (key.charAt(0)) {
            case 'p': return "https://picsum.photos/id/" + id + "/" + size.x + "/" + size.y;
            case 'a': {
                int cut = id.indexOf('~'); // "~843" marks originals too small for the large size
                return "https://www.artic.edu/iiif/2/" + (cut < 0 ? id : id.substring(0, cut)) + "/full/"
                        + (cut < 0 ? "1686" : id.substring(cut + 1)) + ",/0/default.jpg";
            }
            default: {
                String name = id.substring(0, id.lastIndexOf('~'));
                return "https://images-assets.nasa.gov/image/" + name + "/" + id + ".jpg";
            }
        }
    }

    static String thumbUrl(String key) {
        String id = key.substring(1);
        switch (key.charAt(0)) {
            case 'p': return "https://picsum.photos/id/" + id + "/200/400";
            case 'a': return "https://www.artic.edu/iiif/2/" + id.split("~")[0] + "/full/200,/0/default.jpg";
            default: {
                String name = id.substring(0, id.lastIndexOf('~'));
                return "https://images-assets.nasa.gov/image/" + name + "/" + name + "~thumb.jpg";
            }
        }
    }

    /** Returns the cached file, downloading it first if needed. */
    private static File download(Context c, String url) throws IOException {
        File dir = new File(c.getCacheDir(), "w");
        dir.mkdirs();
        File f = new File(dir, Integer.toHexString(url.hashCode()) + url.length());
        if (f.exists()) {
            f.setLastModified(System.currentTimeMillis());
            return f;
        }
        if (wifiOnly(c) && c.getSystemService(ConnectivityManager.class).isActiveNetworkMetered())
            throw new IOException("Waiting for Wi-Fi");
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(12_000);
        con.setReadTimeout(20_000);
        con.setRequestProperty("User-Agent", "DawnLauncher/1.0");
        File part = File.createTempFile("part", null, dir);
        try {
            if (con.getResponseCode() != 200) throw new IOException("HTTP " + con.getResponseCode());
            try (InputStream in = con.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16_384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            if (!part.renameTo(f)) throw new IOException("Can't save");
        } finally {
            part.delete();
            con.disconnect();
        }
        trim(dir);
        return f;
    }

    /** Keeps the cache small by deleting the files used longest ago. */
    private static void trim(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= CACHE_LIMIT) return;
        Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (int i = 0; i < files.length - 1 && total > CACHE_LIMIT; i++) {
            total -= files[i].length();
            files[i].delete();
        }
    }

    /** Decodes and centre-crops to exactly w x h. */
    private static Bitmap crop(File f, int w, int h, float inset) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        Bitmap src = BitmapFactory.decodeFile(f.getPath(), o);
        if (src == null) {
            f.delete();
            throw new IOException("Not an image");
        }
        float sw = src.getWidth() * (1 - 2 * inset), sh = src.getHeight() * (1 - 2 * inset);
        float scale = Math.max(w / sw, h / sh);
        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate((w - src.getWidth() * scale) / 2, (h - src.getHeight() * scale) / 2);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(src, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        src.recycle();
        return out;
    }

    /** Average brightness 0..1, used to dim bright wallpapers so white text stays readable. */
    private static float brightness(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 16, 32, true);
        float sum = 0;
        for (int y = 0; y < 32; y++) for (int x = 0; x < 16; x++) {
            int p = s.getPixel(x, y);
            sum += (.3f * (p >> 16 & 255) + .59f * (p >> 8 & 255) + .11f * (p & 255)) / 255;
        }
        return sum / 512;
    }
}
