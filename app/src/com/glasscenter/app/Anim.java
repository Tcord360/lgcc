package com.glasscenter.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * A way for controls or notification cards to come in or leave, made by hand: the path they travel, how big and how turned
 * they are at the far end, who goes first and the easing. Distances are in layout units, 494 to the screen width.
 * The built-in animations are not among these, so they can't be changed or deleted.
 */
final class Anim {
    static final String[] ORDERS = {"Corner first", "Top first", "Bottom first", "Middle first", "All at once"};
    /** Where a chosen animation is kept: controls opening and closing, then notifications. */
    static final String[] SLOTS = {"anim", "animclose", "nanim", "nanimclose"};
    static final String[] SLOT_NAMES = {"Controls opening", "Controls closing", "Notifications opening", "Notifications closing"};
    static final String[] EASES = {"Spring", "Linear", "Ease in", "Ease out", "Ease in and out", "Overshoot", "Wind-up", "Custom curve", "Keyframes"};
    static final int SPRING = 0, CUSTOM = 7, KEYS = 8;
    private static final float[][] CURVES = {null, {0.33f, 0.33f, 0.67f, 0.67f}, {0.42f, 0, 1, 1}, {0, 0, 0.58f, 1}, {0.42f, 0, 0.58f, 1},
        {0.34f, 1.56f, 0.64f, 1}, {0.36f, -0.5f, 0.7f, 1}};

    String name;
    /** Used for closing: the path still ends where the thing belongs, it is just travelled outwards. */
    boolean closing;
    /** Spring uses the app's bounce and speed, and only works for opening. The others take ms milliseconds. */
    int ease, ms = 420;
    float[] curve = {0.25f, 0.1f, 0.25f, 1};
    /** Keyframes easing: pairs of (share of the time, share of the way), in time order, between the fixed 0,0 and 1,1. */
    float[] keys = {0.5f, 0.5f};
    /** Glide through the keyframes, or go straight from one to the next. */
    boolean smooth = true;
    /** x, y pairs from the start to the end, measured from the end; the last pair is 0, 0. */
    float[] path = {0, 160, 0, 0};
    float size = 0.6f, turn = 0, fade = 0, stagger = 1;
    int order;
    /** Every control starts at the same spot instead of moving the same way. */
    boolean oneSpot;

    Anim(String name) { this.name = name; }

    static List<Anim> all(Context c) {
        List<Anim> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.of(c).getString("anims", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Anim n = new Anim(o.getString("name"));
                JSONArray p = o.getJSONArray("path");
                if (p.length() >= 4 && p.length() % 2 == 0) {
                    n.path = new float[p.length()];
                    for (int j = 0; j < n.path.length; j++) n.path[j] = (float) p.getDouble(j);
                }
                n.size = (float) o.optDouble("size", 0.6); n.turn = (float) o.optDouble("turn", 0); n.fade = (float) o.optDouble("fade", 0);
                n.stagger = (float) o.optDouble("stagger", 1); n.order = o.optInt("order", 0); n.oneSpot = o.optBoolean("spot", false);
                n.closing = o.optBoolean("closing", false); n.ms = Math.max(100, Math.min(2000, o.optInt("ms", 420)));
                n.ease = Math.max(n.closing ? 1 : 0, Math.min(KEYS, o.optInt("ease", n.closing ? 2 : 0)));
                JSONArray q = o.optJSONArray("curve");
                if (q != null && q.length() == 4) for (int j = 0; j < 4; j++) n.curve[j] = (float) q.getDouble(j);
                JSONArray k = o.optJSONArray("keys");
                if (k != null && k.length() % 2 == 0) {
                    n.keys = new float[k.length()];
                    for (int j = 0; j < n.keys.length; j++) n.keys[j] = (float) k.getDouble(j);
                }
                n.smooth = o.optBoolean("smooth", true);
                out.add(n);
            }
        } catch (Exception ignored) { } // a damaged list counts as empty; the built-in one still works
        return out;
    }
    static void save(Context c, List<Anim> l) {
        JSONArray a = new JSONArray();
        try {
            for (Anim n : l) {
                JSONArray p = new JSONArray(), q = new JSONArray();
                for (float f : n.path) p.put((double) f);
                for (float f : n.curve) q.put((double) f);
                JSONArray k = new JSONArray();
                for (float f : n.keys) k.put((double) f);
                a.put(new JSONObject().put("name", n.name).put("path", p).put("size", n.size).put("turn", n.turn)
                    .put("fade", n.fade).put("stagger", n.stagger).put("order", n.order).put("spot", n.oneSpot)
                    .put("closing", n.closing).put("ease", n.ease).put("ms", n.ms).put("curve", q).put("keys", k).put("smooth", n.smooth));
            }
        } catch (Exception e) { return; }
        Prefs.of(c).edit().putString("anims", a.toString()).apply();
    }
    /** 0 is the built-in one, 1 the first of the list. */
    static int chosen(Context c, int slot) {
        int n = Prefs.of(c).getInt(SLOTS[slot], 0);
        List<Anim> l = all(c);
        return n > 0 && n <= l.size() && l.get(n - 1).closing == (slot % 2 == 1) ? n : 0;
    }
    static void choose(Context c, int slot, int n) { Prefs.of(c).edit().putInt(SLOTS[slot], n).apply(); }
    /** Takes one out of the list and keeps every slot pointing at what it pointed at. */
    static void delete(Context c, List<Anim> l, int index) {
        int[] was = new int[SLOTS.length];
        for (int s = 0; s < SLOTS.length; s++) was[s] = chosen(c, s);
        l.remove(index);
        save(c, l);
        for (int s = 0; s < SLOTS.length; s++) choose(c, s, was[s] == index + 1 ? 0 : was[s] > index + 1 ? was[s] - 1 : was[s]);
    }
    /** Null means the built-in animation. */
    static Anim current(Context c, int slot) { int n = chosen(c, slot); return n == 0 ? null : all(c).get(n - 1); }

    /** The easing: how far along it is at share t of its time. */
    float ease(float t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        if (ease == KEYS) return keyed(t);
        float[] k = ease == CUSTOM || ease <= SPRING ? curve : CURVES[ease];
        float lo = 0, hi = 1, s = t;
        for (int i = 0; i < 24; i++) { // find the point on the curve that lies at time t
            s = (lo + hi) / 2;
            if (bezier(s, k[0], k[2]) < t) lo = s; else hi = s;
        }
        return bezier(s, k[1], k[3]);
    }
    /** Straight or gliding (Catmull-Rom) from one keyframe to the next. */
    private float keyed(float t) {
        int n = keys.length / 2 + 2, i = 1;
        while (i < n - 1 && keyT(i) < t) i++;
        float t0 = keyT(i - 1), t1 = keyT(i), p0 = keyP(i - 1), p1 = keyP(i), span = Math.max(0.001f, t1 - t0), s = (t - t0) / span;
        if (!smooth) return p0 + (p1 - p0) * s;
        float m0 = slope(i - 1) * span, m1 = slope(i) * span, s2 = s * s, s3 = s2 * s;
        return (2 * s3 - 3 * s2 + 1) * p0 + (s3 - 2 * s2 + s) * m0 + (-2 * s3 + 3 * s2) * p1 + (s3 - s2) * m1;
    }
    private float keyT(int i) { return i == 0 ? 0 : i > keys.length / 2 ? 1 : keys[2 * i - 2]; }
    private float keyP(int i) { return i == 0 ? 0 : i > keys.length / 2 ? 1 : keys[2 * i - 1]; }
    private float slope(int i) {
        int a = Math.max(0, i - 1), b = Math.min(keys.length / 2 + 1, i + 1);
        return (keyP(b) - keyP(a)) / Math.max(0.001f, keyT(b) - keyT(a));
    }
    private static float bezier(float s, float a, float b) { float r = 1 - s; return 3 * r * r * s * a + 3 * r * s * s * b + s * s * s; }
    float[] shape() { return ease >= CUSTOM || ease <= SPRING ? curve : CURVES[ease]; }
    /** Seconds one thing takes, and everything together with the ones that start late. */
    float seconds() { return ms / 1000f; }
    float total() { return seconds() + 0.135f * stagger; }
    /** The share q of the way in, time seconds after the start, for something that starts d late. Only for timed easing. */
    float at(float time, float d) {
        float p = (time - Math.min(0.135f * stagger, 0.015f * d)) / seconds();
        return closing ? 1 - ease(p) : ease(p);
    }

    /** How late a control at this grid spot starts, on the same scale as the built-in ripple. far is its distance from the corner. */
    float delay(float far, int row, int col, int cw, int ch) {
        float d = order == 1 ? row * 1.2f : order == 2 ? Math.max(0, 7 - row - ch + 1) * 1.2f
            : order == 3 ? (float) Math.hypot(col + cw / 2f - 2, (row + ch / 2f - 3) * 0.8f) * 2 : order == 4 ? 0 : far;
        return d * stagger;
    }

    /** The point a share q of the way along the path. Past the end it carries on, which is the bounce. */
    private void along(float q, float[] out) {
        int n = path.length / 2;
        float total = 0;
        for (int i = 1; i < n; i++) total += (float) Math.hypot(path[2 * i] - path[2 * i - 2], path[2 * i + 1] - path[2 * i - 1]);
        if (q > 1) { // carry on in the direction of the last tenth
            along(0.9f, out);
            float k = (q - 1) / 0.1f;
            out[0] = -out[0] * k; out[1] = -out[1] * k;
            return;
        }
        float left = Math.max(0, q) * total;
        for (int i = 1; i < n; i++) {
            float ax = path[2 * i - 2], ay = path[2 * i - 1], bx = path[2 * i], by = path[2 * i + 1], len = (float) Math.hypot(bx - ax, by - ay);
            if (left <= len || i == n - 1) {
                float f = len == 0 ? 1 : Math.min(1, left / len);
                out[0] = ax + (bx - ax) * f; out[1] = ay + (by - ay) * f;
                return;
            }
            left -= len;
        }
        out[0] = out[1] = 0;
    }
    /**
     * Where a control is: out gets {moved x, moved y, scale, degrees, opacity}. q and grow are the two springs, 0 to 1
     * and a bit beyond; homeX/Y is where the control belongs, midX/Y the middle of the grid.
     */
    void pose(float q, float grow, float homeX, float homeY, float midX, float midY, float[] out) {
        along(q, out);
        float x = out[0], y = out[1], away = 1 - q;
        // a closing that is drawn to an edge or corner of the screen is meant to disappear into it
        boolean into = closing && atEdge(midX + path[0], midY + path[1]);
        if (oneSpot || into) { x += (midX - homeX) * away; y += (midY - homeY) * away; }
        float shown = Math.max(0, Math.min(1, q));
        out[0] = x; out[1] = y;
        out[2] = Math.max(0.05f, size + (1 - size) * grow);
        out[3] = turn * away;
        // on the way out it stays visible until it is nearly there, so it is seen to arrive where the path ends
        out[4] = closing ? fade + (1 - fade) * Math.min(1, shown / 0.15f) : (fade + (1 - fade) * shown) * Math.min(1, shown * 8);
        if (into) { // shrunk and faded away over the last stretch, so nothing is left lying half on screen
            float left = Math.min(1, shown / 0.4f);
            out[2] *= 0.1f + 0.9f * left;
            out[4] = left;
        }
    }
    /** In the panel's units, which are 494 across and about 1130 down. */
    static boolean atEdge(float x, float y) { return x < 60 || x > 434 || y < 60 || y > 1040; }
}
