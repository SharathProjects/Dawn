package app.dawn.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

/** Draws app icons at a chosen size and shape. */
final class Icons {
    static final int ORIGINAL = 0;
    static final String[] NAMES = {"Original", "Circle", "Squircle", "Rounded square", "Square", "Teardrop"}; // saved by position

    static Bitmap draw(Drawable icon, int size, int shape) {
        Bitmap full = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(full);
        if (shape == ORIGINAL) {
            icon.setBounds(0, 0, size, size);
            icon.draw(c);
            return full;
        }
        if (icon instanceof AdaptiveIconDrawable) {
            // The two layers are made half as large again as the visible part, so any shape can be cut from them.
            int extra = Math.round(size * AdaptiveIconDrawable.getExtraInsetFraction());
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) icon;
            for (Drawable layer : new Drawable[]{a.getBackground(), a.getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(-extra, -extra, size + extra, size + extra);
                layer.draw(c);
            }
        } else { // an older icon with its own outline: set it on a white plate
            c.drawColor(0xFFFFFFFF);
            int edge = Math.round(size * .17f);
            icon.setBounds(edge, edge, size - edge, size - edge);
            icon.draw(c);
        }
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); // painting through the shape, unlike clipping, gives smooth edges
        p.setShader(new BitmapShader(full, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(out).drawPath(outline(shape, size), p);
        return out;
    }

    private static Path outline(int shape, float s) {
        Path p = new Path();
        float r = s / 2;
        switch (shape) {
            case 1:
                p.addCircle(r, r, r, Path.Direction.CW);
                break;
            case 2: // superellipse
                for (int i = 0; i < 180; i++) {
                    double t = Math.PI * i / 90, cos = Math.cos(t), sin = Math.sin(t);
                    float x = r + r * (float) (Math.signum(cos) * Math.sqrt(Math.abs(cos)));
                    float y = r + r * (float) (Math.signum(sin) * Math.sqrt(Math.abs(sin)));
                    if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
                }
                p.close();
                break;
            case 3:
                p.addRoundRect(0, 0, s, s, s * .22f, s * .22f, Path.Direction.CW);
                break;
            case 4:
                p.addRect(0, 0, s, s, Path.Direction.CW);
                break;
            default: { // round, with one small corner at the bottom right
                float k = s * .12f;
                p.addRoundRect(0, 0, s, s, new float[]{r, r, r, r, k, k, r, r}, Path.Direction.CW);
            }
        }
        return p;
    }
}
