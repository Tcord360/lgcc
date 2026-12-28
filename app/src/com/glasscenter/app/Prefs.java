package com.glasscenter.app;

import android.content.Context;
import android.content.SharedPreferences;

/** Look settings, all 0..100. DEFAULTS and the presets list values in the order of KEYS. */
final class Prefs {
    static final String[] KEYS = {"bgblur", "dim", "glblur", "bend", "light", "color", "edge", "fringe", "tint"};
    static final int[] DEFAULTS = {42, 40, 42, 60, 50, 50, 50, 50, 0};
    static final String[] PRESETS = {"Default", "Clear", "Frosted", "Dark", "Vivid"};
    static final int[][] PRESET = {DEFAULTS,
        {30, 30, 6, 85, 58, 52, 75, 70, 0},
        {60, 25, 80, 35, 58, 45, 40, 15, 28},
        {55, 65, 50, 55, 22, 40, 45, 40, 0},
        {35, 30, 28, 90, 62, 85, 90, 100, 0}};

    static SharedPreferences of(Context c) { return c.getSharedPreferences("glass", Context.MODE_PRIVATE); }
    static boolean swap(Context c) { return of(c).getBoolean("swap", false); }
    static int tintColor(Context c) { return of(c).getInt("tintcolor", 0xFFFFFFFF); }
    /** Damping ratio picked with the Bounce slider. */
    static float damping(Context c) { return 1 - 0.68f * get(c, "bounce"); }
    /** How far things give when pulled: 0 not at all, 1 as designed, 2 twice as far. */
    static float give(Context c) { return get(c, "stretch") * 2; }
    static float controlScale(Context c) { return get(c, "cscale"); }
    static float notifScale(Context c) { return get(c, "nscale"); }
    /** Every other number the app stores, with its default. */
    private static final java.util.Map<String, Integer> MORE = new java.util.HashMap<>();
    static {
        Object[] m = {"bounce", 60, "speed", 50, "ripple", 50, "cscale", 100, "round", 100, "icons", 100, "iconstyle", 0, "status", 1, "haptic", 1,
            "nscale", 100, "nround", 60, "ngap", 40, "nlines", 2, "nfill", 25, "swiperight", 1, "swipeleft", 1,
            "clockstyle", 1, "clockfill", 0, "clocksize", 100, "clockalign", 1, "clockstack", 0, "clockhours", 0, "clockdate", 1, "clockalpha", 100, "clockshow", 1, "clockx", 0, "clocky", 0, "listtop", 0, "listbottom", 1000,
            "enabled", 1, "pill", 1, "fast", 0, "live", 0, "parallax", 0, "parallaxamt", 60, "island", 1, "split", 50, "pull", 50, "stretch", 50, "lock", 0, "lockask", 1};
        for (int i = 0; i < m.length; i += 2) MORE.put((String) m[i], (Integer) m[i + 1]);
    }
    /** The main switch. When off, Samsung's own panels are back. */
    static boolean on(Context c) { return raw(c, "enabled") == 1; }
    static int raw(Context c, String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return of(c).getInt(key, DEFAULTS[i]);
        Integer d = MORE.get(key);
        if (d == null) throw new IllegalArgumentException(key);
        return of(c).getInt(key, d);
    }
    static void reset(Context c, String... keys) {
        SharedPreferences.Editor e = of(c).edit();
        for (String k : keys) e.remove(k);
        e.apply();
    }
    /** Spring stiffness factor from the Speed slider, 0.5 to 2. */
    static float speed(Context c) { return (float) Math.pow(2, (get(c, "speed") - 0.5f) * 2); }
    static float get(Context c, String key) { return raw(c, key) / 100f; }
    static void preset(Context c, int n) {
        SharedPreferences.Editor e = of(c).edit();
        for (int i = 0; i < KEYS.length; i++) e.putInt(KEYS[i], PRESET[n][i]);
        e.putInt("tintcolor", 0xFFFFFFFF).apply();
    }
}
