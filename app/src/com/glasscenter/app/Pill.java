package com.glasscenter.app;

import android.graphics.*;

/** Finds a floating capsule around the camera in a picture of the screen: one even color with round ends, wider than the camera. */
final class Pill {
    final Rect at; final float radius;
    static Pill last; private static int color;
    private Pill(Rect at, float radius) { this.at = at; this.radius = radius; }

    static Pill find(Bitmap b, Rect cam) {
        if (b == null || cam == null || cam.isEmpty()) return null;
        int w = b.getWidth(), h = (int) (b.getHeight() * 0.16f);
        if (cam.right + 12 >= w || cam.left < 12 || cam.bottom >= h) return null;
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int near : new int[]{13, 8, 4}) // on a dark app the difference is only a few steps
        for (float f : new float[]{0.58f, 0.5f, 0.68f, 0.42f}) for (int x : new int[]{cam.centerX(), cam.left - 4, cam.right + 4, cam.left + 4, cam.right - 4, cam.left - 11, cam.right + 11}) { // several spots, as some may lie on an icon
            Pill p = fill(px, w, h, x, (int) (cam.bottom * f), cam, near);
            if (p != null) { color = px[cam.bottom / 2 * w + cam.centerX()]; return last = p; }
        }
        // black on black can't be told apart; if the place it was last seen has its color, it is most likely still there
        if (last != null && last.at.bottom < h && last.at.right < w && near(px[last.at.centerY() * w + last.at.left + 4], color, 4) && near(px[last.at.centerY() * w + last.at.right - 5], color, 4)
            && near(px[(last.at.top + 4) * w + last.at.centerX()], color, 4)) return last;
        return null;
    }
    private static Pill fill(int[] px, int w, int h, int sx, int sy, Rect cam, int near) {
        int seed = px[sy * w + sx], n = 0, l = sx, r = sx, t = sy, m = sy;
        boolean[] in = new boolean[w * h]; int[] todo = new int[w * h];
        todo[n++] = sy * w + sx; in[sy * w + sx] = true;
        while (n > 0) {
            int i = todo[--n], x = i % w, y = i / w;
            if (x < 4 || x > w - 5 || y > h - 3 || y < 1) return null; // runs on to the edge: that is the app itself
            if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > m) m = y;
            for (int j : new int[]{i - 1, i + 1, i - w, i + w}) if (!in[j] && near(px[j], seed, near)) { in[j] = true; todo[n++] = j; }
        }
        int pw = r - l + 1, ph = m - t + 1;
        if (pw < cam.width() + 24 || ph < 24 || l > cam.left || r < cam.right || t > cam.centerY() || m < cam.centerY()) return null;
        // round corners, and otherwise full to its edges
        if (in[t * w + l] || in[t * w + r] || in[m * w + l] || in[m * w + r]) return null;
        int first = t; while (first < m && !in[first * w + l]) first++;
        int across = 0, down = 0; for (int x = l; x <= r; x++) if (in[t * w + x]) across++; for (int y = t; y <= m; y++) if (in[y * w + l]) down++;
        if (across < pw * 0.15f || down == 0) return null;
        return new Pill(new Rect(l - 1, t - 1, r + 2, m + 2), Math.min(ph / 2f, first - t + 3) + 1);
    }
    private static boolean near(int a, int b, int most) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) < most && Math.abs((a >> 8 & 255) - (b >> 8 & 255)) < most && Math.abs((a & 255) - (b & 255)) < most;
    }
}
