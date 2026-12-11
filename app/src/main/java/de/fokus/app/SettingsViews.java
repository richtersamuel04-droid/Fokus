package de.fokus.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Selbst gezeichnete Bausteine der Einstellungen: Tagesbalken und Ansichts-Vorschauen. */
final class SettingsViews {
    private SettingsViews() {}

    static final int BG = 0xFF0B0B0C;
    static final int CARD = 0xFF1A1A1C;
    static final int LINE = 0xFF2A2A2D;
    static final int MUTED = 0xFF3A3A3D;
    static final int TEXT = 0xFFF2F2F2;
    static final int SUB = 0xFF9A9AA0;
    static final int HEAD = 0xFF8A8A90;
    static final int WARN = 0xFFFF9F0A;
    static final int NIGHT = 0xFF2C2C4A;

    /** 24-Stunden-Balken: Ruhiger Start (Akzent, blass), Abendmodus (dunkelblau), Jetzt-Strich. */
    static final class RhythmBar extends View {
        int quiet = 8, evening = 22, accent = 0xFF3DDC84;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();

        RhythmBar(Context c) { super(c); }

        void set(int quiet, int evening, int accent) {
            this.quiet = quiet;
            this.evening = evening;
            this.accent = accent;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = h * 0.27f;
            clip.reset();
            r.set(0, 0, w, h);
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            p.setColor(CARD);
            c.drawRect(0, 0, w, h, p);
            if (evening >= 0) {
                p.setColor(NIGHT);
                c.drawRect(0, 0, x(5, w), h, p);
                c.drawRect(x(evening, w), 0, w, h, p);
            }
            if (quiet > 5) {
                p.setColor((accent & 0x00FFFFFF) | 0x48000000);
                c.drawRect(x(5, w), 0, x(quiet, w), h, p);
            }
            java.time.LocalTime t = java.time.LocalTime.now();
            float now = x(t.getHour() + t.getMinute() / 60f, w);
            p.setColor(0xFFFFFFFF);
            float d = getResources().getDisplayMetrics().density;
            r.set(now - d, h * 0.15f, now + d, h * 0.85f);
            c.drawRoundRect(r, d, d, p);
            c.restore();
        }

        private static float x(float hour, float w) { return hour / 24f * w; }
    }

    /** Mini-Vorschau der Sechs-Monats-Ansicht: 0 = Kompakt, 1 = Zeitstrahl, 2 = Ring + Woche. */
    static final class PlannerPreview extends View {
        final int style;
        int accent = 0xFF3DDC84;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        PlannerPreview(Context c, int style) {
            super(c);
            this.style = style;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            p.setStyle(Paint.Style.FILL);
            if (style == 0) {
                bar(c, 0, h / 2 - 9 * d, w * 0.8f, 6 * d, MUTED);
                bar(c, 0, h / 2 + 3 * d, 12 * d, 12 * d, accent);
                bar(c, 18 * d, h / 2 + 6 * d, w * 0.5f, 6 * d, MUTED);
            } else if (style == 1) {
                float y = h / 2;
                bar(c, 0, y - d, w, 2 * d, MUTED);
                bar(c, 0, y - d, w * 0.4f, 2 * d, accent);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(w * 0.4f, y, 5 * d, p);
                diamond(c, w * 0.66f, y, 5 * d, accent);
                diamond(c, w * 0.9f, y, 5 * d, 0xFF5A5A60);
            } else {
                float rad = 15 * d, cx = rad + 2 * d, cy = h / 2;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4 * d);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(MUTED);
                c.drawCircle(cx, cy, rad, p);
                p.setColor(accent);
                r.set(cx - rad, cy - rad, cx + rad, cy + rad);
                c.drawArc(r, -90, 140, false, p);
                p.setStyle(Paint.Style.FILL);
                float lx = cx + rad + 10 * d;
                bar(c, lx, cy - 7 * d, w - lx, 5 * d, MUTED);
                bar(c, lx, cy + 3 * d, (w - lx) * 0.7f, 5 * d, MUTED);
            }
        }

        private void bar(Canvas c, float x, float y, float bw, float bh, int color) {
            p.setColor(color);
            r.set(x, y, x + bw, y + bh);
            float rad = Math.min(bh, bw) / 2f;
            if (bh > 8 * getResources().getDisplayMetrics().density) rad = bh / 4f;
            c.drawRoundRect(r, rad, rad, p);
        }

        private void diamond(Canvas c, float cx, float cy, float s, int color) {
            Path path = new Path();
            path.moveTo(cx, cy - s);
            path.lineTo(cx + s, cy);
            path.lineTo(cx, cy + s);
            path.lineTo(cx - s, cy);
            path.close();
            p.setColor(color);
            c.drawPath(path, p);
        }
    }
}
