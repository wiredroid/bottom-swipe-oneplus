package dev.local.bottomswipenav;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

record MarkStyle(int opacity, int length, int thickness, int gap, String color, boolean haptics, int intensity,
                 boolean backOnLeft) {
    static final String GROUP = "marks";
    static final MarkStyle DEFAULT = new MarkStyle(55, 63, 25, 21, "", true, 55, false);

    static MarkStyle read(SharedPreferences prefs) {
        if (prefs == null) return DEFAULT;
        return new MarkStyle(
                bounded(prefs.getInt("opacity", DEFAULT.opacity), 15, 100),
                bounded(prefs.getInt("length", DEFAULT.length), 24, 80),
                bounded(prefs.getInt("thickness", DEFAULT.thickness), 10, 60),
                bounded(prefs.getInt("gap", DEFAULT.gap), 4, 44),
                prefs.getString("color", ""), prefs.getBoolean("haptics", true),
                bounded(prefs.getInt("intensity", DEFAULT.intensity), 15, 100),
                prefs.getBoolean("backOnLeft", false));
    }

    private static int bounded(int value, int low, int high) {
        return Math.max(low, Math.min(value, high));
    }

    float step(float width, float scale) {
        return Math.min((length + gap) * scale, width / 2f - (length / 2f + 5) * scale);
    }

    void draw(Canvas canvas, Paint paint, float x, float y, float scale, float darkIntensity) {
        draw(canvas, paint, x, y, scale, darkIntensity, false);
    }

    void draw(Canvas canvas, Paint paint, float x, float y, float scale, float darkIntensity, boolean vertical) {
        int shade = Math.round(255 * (1 - Math.max(0, Math.min(darkIntensity, 1))));
        int chosen = Color.rgb(shade, shade, shade);
        if (color != null && color.matches("#[0-9a-fA-F]{6}")) {
            chosen = Color.parseColor(color);
        }
        paint.setColor(chosen);
        paint.setAlpha(Math.round(255f * opacity / 100));
        paint.setStrokeWidth(thickness * scale / 10);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float half = (length - thickness / 10f) * scale / 2;
        if (vertical) canvas.drawLine(x, y - half, x, y + half, paint);
        else canvas.drawLine(x - half, y, x + half, y, paint);
    }
}
