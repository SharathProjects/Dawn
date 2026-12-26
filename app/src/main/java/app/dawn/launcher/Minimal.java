package app.dawn.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

import java.util.Random;

/** Draws simple wallpapers from a number. The same number always gives the same picture. */
final class Minimal {
    // Each palette runs from the sky down to the foreground, light source last.
    private static final int[][] PALETTES = {
            {0xFF1B1E3C, 0xFF7A3F52, 0xFFE08A6A, 0xFF2A1F33, 0xFFFFD9A8},
            {0xFF0E1B2A, 0xFF1F4E5F, 0xFF79A8A9, 0xFF0A1218, 0xFFF4F7F7},
            {0xFF2D1B38, 0xFF6B3A6E, 0xFFD98BA3, 0xFF1A0F22, 0xFFFFE3D8},
            {0xFF10231C, 0xFF2F5D50, 0xFFA7C4A0, 0xFF08140F, 0xFFF2EBC9},
            {0xFF3A1C1C, 0xFFA6472F, 0xFFF0A35E, 0xFF200E10, 0xFFFFE9C7},
            {0xFF0B1026, 0xFF25316D, 0xFF5F6CAF, 0xFF060915, 0xFFE8EAFF},
            {0xFF22303C, 0xFF5C7A8A, 0xFFC9D6D8, 0xFF121A21, 0xFFFFFFFF},
            {0xFF26190F, 0xFF6E4B2A, 0xFFC99B62, 0xFF140C06, 0xFFFBE7C2},
            {0xFF13293D, 0xFF006494, 0xFF8AC6D0, 0xFF0A1622, 0xFFFFF3C9},
            {0xFF1E1B24, 0xFF4A4458, 0xFF9A8FA8, 0xFF0F0D13, 0xFFF0DFF5},
            {0xFF331832, 0xFFB33951, 0xFFF1A66A, 0xFF1C0C1C, 0xFFFFF0D0},
            {0xFF141414, 0xFF2E2E2E, 0xFF6B6B6B, 0xFF070707, 0xFFE9E9E9},
    };

    static Bitmap draw(long seed, int w, int h) {
        Random r = new Random(seed * 7919 + 17);
        int[] p = PALETTES[r.nextInt(PALETTES.length)];
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        switch ((int) Math.floorMod(seed, 4L)) {
            case 0: hills(c, r, p, w, h); break;
            case 1: glow(c, r, p, w, h); break;
            case 2: rings(c, r, p, w, h); break;
            default: night(c, r, p, w, h);
        }
        grain(c, r, w, h);
        return out;
    }

    private static void sky(Canvas c, int[] p, int w, int h, float end) {
        Paint q = new Paint(Paint.DITHER_FLAG);
        q.setShader(new LinearGradient(0, 0, 0, h * end, new int[]{p[0], p[1], p[2]}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, q);
    }

    private static void hills(Canvas c, Random r, int[] p, int w, int h) {
        sky(c, p, w, h, .8f);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        q.setColor(p[4]);
        c.drawCircle(w * (.25f + r.nextFloat() * .5f), h * (.38f + r.nextFloat() * .14f), w * (.08f + r.nextFloat() * .08f), q);
        int layers = 4 + r.nextInt(3);
        for (int i = 0; i < layers; i++) {
            float t = (i + 1f) / layers;
            q.setColor(mix(p[2], p[3], .25f + .75f * t));
            ridge(c, r, q, w, h, h * (.56f + .36f * i / layers), h * .05f * (1.3f - t * .5f));
        }
    }

    private static void night(Canvas c, Random r, int[] p, int w, int h) {
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        q.setShader(new LinearGradient(0, 0, 0, h, new int[]{p[3], p[0], p[1]}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, q);
        q.setShader(null);
        for (int i = 0; i < 170; i++) {
            float depth = r.nextFloat();
            q.setColor((int) (60 + 180 * depth) << 24 | p[4] & 0xFFFFFF);
            c.drawCircle(r.nextFloat() * w, (float) Math.pow(r.nextFloat(), 1.4) * h * .8f, w * (.0008f + .002f * depth * depth), q);
        }
        q.setColor(mix(p[1], p[3], .6f));
        ridge(c, r, q, w, h, h * .8f, h * .05f);
        q.setColor(p[3]);
        ridge(c, r, q, w, h, h * .88f, h * .04f);
    }

    /** One hill line made of three sine waves, filled down to the bottom. */
    private static void ridge(Canvas c, Random r, Paint q, int w, int h, float y, float height) {
        double a = r.nextDouble() * 6, b = r.nextDouble() * 6, d = r.nextDouble() * 6;
        double f = 2.5 + r.nextDouble() * 2.5;
        Path path = new Path();
        path.moveTo(0, h);
        for (int i = 0; i <= 120; i++) {
            double x = i / 120.0;
            double v = Math.sin(a + x * f) * .6 + Math.sin(b + x * f * 2.3) * .28 + Math.sin(d + x * f * 5.1) * .1;
            path.lineTo((float) (x * w), (float) (y - v * height));
        }
        path.lineTo(w, h);
        path.close();
        c.drawPath(path, q);
    }

    private static void glow(Canvas c, Random r, int[] p, int w, int h) {
        c.drawColor(p[0]);
        Paint q = new Paint(Paint.DITHER_FLAG);
        int[] order = {1, 2, 3, 1, 2};
        for (int k : order) {
            float x = r.nextFloat() * w, y = r.nextFloat() * h, radius = h * (.3f + r.nextFloat() * .3f);
            q.setShader(new RadialGradient(x, y, radius, new int[]{0xCC << 24 | p[k] & 0xFFFFFF, 0x55 << 24 | p[k] & 0xFFFFFF,
                    p[k] & 0xFFFFFF}, new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, q);
        }
    }

    private static void rings(Canvas c, Random r, int[] p, int w, int h) {
        c.drawColor(p[3]);
        float x = w * r.nextFloat(), y = h * (.62f + r.nextFloat() * .4f);
        int n = 7 + r.nextInt(5);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < n; i++) {
            float t = (float) i / (n - 1);
            q.setColor(t < .5f ? mix(p[3], p[0], t * 2) : mix(p[0], t < .8f ? p[1] : p[2], (t - .5f) * 2));
            c.drawCircle(x, y, h * .95f * (1 - t) + w * .1f, q);
        }
    }

    /** Light film grain; it also hides colour banding in the gradients. */
    private static void grain(Canvas c, Random r, int w, int h) {
        int n = 128;
        int[] px = new int[n * n];
        for (int i = 0; i < px.length; i++) px[i] = r.nextInt(12) << 24 | (r.nextBoolean() ? 0xFFFFFF : 0);
        Bitmap noise = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        Paint q = new Paint();
        q.setShader(new BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
        c.drawRect(0, 0, w, h, q);
    }

    static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int s = 16; s >= 0; s -= 8) out = out << 8 | Math.round((a >> s & 255) * (1 - t) + (b >> s & 255) * t);
        return out;
    }
}
