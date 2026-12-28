package com.glasscenter.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * A way for the controls to appear, made by hand: the path a control travels, how big and how turned it starts,
 * and who goes first. The springs (bounce and speed) stay the app's. Distances are in layout units, 494 to the screen width.
 * The built-in appearance is not one of these, so it can't be changed or deleted.
 */
final class Anim {
    static final String[] ORDERS = {"Corner first", "Top first", "Bottom first", "Middle first", "All at once"};
    String name;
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
                out.add(n);
            }
        } catch (Exception ignored) { } // a damaged list counts as empty; the built-in one still works
        return out;
    }
    /** chosen: 0 is the built-in appearance, 1 the first of the list. */
    static void save(Context c, List<Anim> l, int chosen) {
        JSONArray a = new JSONArray();
        try {
            for (Anim n : l) {
                JSONArray p = new JSONArray();
                for (float f : n.path) p.put((double) f);
                a.put(new JSONObject().put("name", n.name).put("path", p).put("size", n.size).put("turn", n.turn)
                    .put("fade", n.fade).put("stagger", n.stagger).put("order", n.order).put("spot", n.oneSpot));
            }
        } catch (Exception e) { return; }
        Prefs.of(c).edit().putString("anims", a.toString()).putInt("anim", chosen).apply();
    }
    static int chosen(Context c) { int n = Prefs.of(c).getInt("anim", 0); return n >= 0 && n <= all(c).size() ? n : 0; }
    /** Null means the built-in appearance. */
    static Anim current(Context c) { int n = chosen(c); return n == 0 ? null : all(c).get(n - 1); }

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
        if (oneSpot) { x += (midX - homeX) * away; y += (midY - homeY) * away; }
        float shown = Math.max(0, Math.min(1, q));
        out[0] = x; out[1] = y;
        out[2] = Math.max(0.05f, size + (1 - size) * grow);
        out[3] = turn * away;
        out[4] = (fade + (1 - fade) * shown) * Math.min(1, shown * 8);
    }
}
