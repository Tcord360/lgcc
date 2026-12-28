package com.glasscenter.app;

import android.content.Context;
import android.graphics.*;
import android.text.format.DateFormat;
import java.util.Calendar;
import java.util.Date;

/** The clock and date above the notifications. */
final class Clock {
    static final String[] STYLES = {"Thin", "Light", "Regular", "Bold", "Condensed", "Serif", "Mono"};
    private static final String[] FAMILY = {"sans-serif", "sans-serif", "sans-serif", "sans-serif", "sans-serif-condensed", "serif", "monospace"};
    private static final int[] WEIGHT = {200, 300, 400, 700, 500, 400, 400};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float size, unit, digit;
    private int align, hours, w; private float alpha;
    private boolean stack, date, glassy;

    static Typeface face(Context c) {
        int s = Prefs.raw(c, "clockstyle");
        return Typeface.create(Typeface.create(FAMILY[s], Typeface.NORMAL), WEIGHT[s], false);
    }
    /** How wide the time is, for placing it. */
    float width(boolean full) { return size == 0 ? 120 * unit : p.measureText(stack ? "00" : full ? "00:00" : "0:00"); }
    /** Reads the settings and returns the height it will take. */
    float setup(Context c, int width) {
        w = width; unit = w / 494f;
        int s = Prefs.raw(c, "clockstyle");
        size = 100 * unit * Prefs.get(c, "clocksize"); align = Prefs.raw(c, "clockalign"); hours = Prefs.raw(c, "clockhours");
        stack = Prefs.raw(c, "clockstack") == 1; date = Prefs.raw(c, "clockdate") == 1; glassy = Prefs.raw(c, "clockfill") == 1;
        alpha = 0.2f + 0.8f * Prefs.get(c, "clockalpha");
        p.setTypeface(Typeface.create(Typeface.create(FAMILY[s], Typeface.NORMAL), WEIGHT[s], false));
        p.setFontFeatureSettings("tnum"); p.setLetterSpacing(-0.03f); p.setTextSize(size);
        digit = -p.ascent() * 0.78f; // height of a figure, without the font's own headroom
        rim.setStyle(Paint.Style.STROKE); rim.setStrokeWidth(1.3f * unit);
        if (size == 0) return date ? 34 * unit : 0;
        return (date ? 40 * unit : 6 * unit) + digit * (stack ? 2.14f : 1);
    }
    void draw(Canvas c, Panel v, float y, float shift, float a) {
        a *= alpha;
        if (a <= 0.004f) return;
        Date now = new Date(); Calendar cal = Calendar.getInstance();
        float pad = 26 * unit, x = (align == 0 ? pad : align == 1 ? w / 2f : w - pad) + shift;
        Paint.Align al = align == 0 ? Paint.Align.LEFT : align == 1 ? Paint.Align.CENTER : Paint.Align.RIGHT;
        if (date) {
            v.text.setTextAlign(al);
            v.label(c, DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"), now), x, y + 20 * unit, 20 * unit, w - 2 * pad, 0xD9FFFFFF, a, false);
            v.text.setTextAlign(Paint.Align.LEFT);
        }
        if (size == 0) return;
        boolean full = hours == 2 || (hours == 0 && DateFormat.is24HourFormat(v.getContext()));
        int h = cal.get(Calendar.HOUR_OF_DAY); if (!full) { h %= 12; if (h == 0) h = 12; }
        String hh = full || stack ? String.format("%02d", h) : "" + h, mm = String.format("%02d", cal.get(Calendar.MINUTE));
        float base = y + (date ? 40 * unit : 6 * unit) + digit;
        p.setTextAlign(al);
        line(c, v, stack ? hh : hh + ":" + mm, x, base, a);
        if (stack) line(c, v, mm, x, base + digit * 1.14f, a);
    }
    private void line(Canvas c, Panel v, String s, float x, float base, float a) {
        if (!glassy) { p.setColor(Color.WHITE); p.setAlpha((int) (255 * a)); c.drawText(s, x, base, p); return; }
        // see-through figures: a light fill that keeps the backdrop visible, and a rim lit from the top left
        p.setColor(Color.WHITE); p.setAlpha((int) (105 * a)); c.drawText(s, x, base, p);
        p.getTextPath(s, 0, s.length(), x, base, path);
        rim.setShader(new LinearGradient(0, base - digit, size * 0.35f, base, new int[]{0xF2FFFFFF, 0x59FFFFFF, 0xCCFFFFFF}, null, Shader.TileMode.CLAMP));
        rim.setAlpha((int) (255 * a)); c.drawPath(path, rim);
    }
}
