package com.glasscenter.app;

import android.accessibilityservice.AccessibilityService;
import android.annotation.TargetApi;
import android.graphics.*;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Keeps the glass up to date while a panel is open. It pictures only the app windows, never the panel itself.
 * Android allows each service one picture per window every 333 ms. The Host blends each one into the next.
 */
@TargetApi(34)
final class Live {
    private static final int GAP = 342;
    private final CoreService s;
    private final Host host;
    private final Executor worker;
    private final Bitmap base;
    private final float scale;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int[] seen;
    private int round, done, waiting, again;
    private long movedAt;
    private Glass.Shot last;
    private volatile boolean stopped;
    /** Everyone who may take a picture, and when each last did. More of them means more pictures a second. */
    private final List<AccessibilityService> takers = new ArrayList<>();
    private final java.util.Map<AccessibilityService, Long> used = new java.util.HashMap<>();

    /** base is the reduced picture taken before the panel opened; only the worker touches it from here on. */
    Live(CoreService s, Host host, Executor worker, Bitmap base, int screenWidth) {
        this.s = s; this.host = host; this.worker = worker; this.base = base;
        scale = base.getWidth() / (float) screenWidth;
    }
    void start(int in) { movedAt = SystemClock.uptimeMillis(); main.postDelayed(tick, in); }
    void stop() { stopped = true; main.removeCallbacksAndMessages(null); }

    /** Time between pictures when count services share the work. */
    static int gap(int count) { return Math.max(46, GAP / Math.max(1, count)); }

    private void tick() {
        if (stopped) return;
        long now = SystemClock.uptimeMillis();
        takers.clear(); takers.add(s);
        if (Helper.wanted(s)) takers.addAll(Helper.READY);
        int gap = now - movedAt > 3500 ? 500 : gap(takers.size()); // when nothing moves, look less often
        if (host.closing || waiting > 2) { next(gap); return; }
        AccessibilityService who = null; long oldest = Long.MAX_VALUE;
        for (AccessibilityService t : takers) { long at = used.getOrDefault(t, 0L); if (at < oldest) { oldest = at; who = t; } }
        if (now - oldest < GAP) { next((int) (GAP - (now - oldest))); return; }
        used.put(who, now);
        next(gap); // counted from the request, so slow processing does not lower the rate
        shoot(who, ++round);
    }
    private void next(int in) { main.removeCallbacks(tick); main.postDelayed(tick, in); }
    private final Runnable tick = this::tick;

    private void shoot(AccessibilityService who, int my) {
        List<AccessibilityWindowInfo> apps = new ArrayList<>();
        final Rect keys = new Rect();
        try {
            for (AccessibilityWindowInfo w : s.getWindows()) // topmost first
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { Region g = new Region(); w.getRegionInScreen(g); keys.set(g.getBounds()); }
                else if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION && w.getDisplayId() == Display.DEFAULT_DISPLAY && apps.size() < 4) apps.add(0, w);
        } catch (Exception ignored) { }
        if (apps.isEmpty()) return;
        final Bitmap[] got = new Bitmap[apps.size()];
        final Rect[] at = new Rect[apps.size()];
        final int[] left = {apps.size()};
        waiting++;
        for (int i = 0; i < got.length; i++) {
            final int n = i;
            at[i] = new Rect(); apps.get(i).getBoundsInScreen(at[i]);
            try {
                // both answers arrive on the one worker thread, so the counter needs no lock
                who.takeScreenshotOfWindow(apps.get(i).getId(), worker, new AccessibilityService.TakeScreenshotCallback() {
                    @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                        try (HardwareBuffer hb = r.getHardwareBuffer()) {
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                            got[n] = hw.copy(Bitmap.Config.ARGB_8888, false);
                            hw.recycle();
                        } catch (Throwable ignored) { }
                        if (--left[0] == 0) finish(my, got, at, keys);
                    }
                    @Override public void onFailure(int code) { if (--left[0] == 0) finish(my, got, at, keys); }
                });
            } catch (Exception e) { worker.execute(() -> { if (--left[0] == 0) finish(my, got, at, keys); }); }
        }
    }

    private void finish(int my, Bitmap[] got, Rect[] at, Rect keys) {
        if (stopped) return;
        // With gesture navigation the app lays itself out again once the bar is hidden (see Host): what sits at its
        // bottom edge moves down. That strip keeps the first picture, so nothing jumps; everything above stays live.
        if (Host.gestures(s)) {
            Canvas c = new Canvas(base); int floor = Math.round(base.getHeight() * KEEP);
            Bitmap strip = Bitmap.createBitmap(base, 0, floor, base.getWidth(), base.getHeight() - floor);
            boolean any = compose(base, scale, got, at, keys);
            c.drawBitmap(strip, 0, floor, null); strip.recycle();
            publish(my, any);
        } else publish(my, compose(base, scale, got, at, keys));
    }
    private static final float KEEP = 0.86f;
    private void publish(int my, boolean any) {
        int[] now = any ? sign(base) : null;
        boolean moved = any && differs(seen, now);
        Glass.Shot shot = moved ? Glass.shot(s, base) : null;
        if (moved) seen = now;
        main.post(() -> {
            waiting--;
            // the first picture is the one that is waited for: if it did not come, ask again at once
            if (!stopped && !any && done == 0 && my <= 4) { used.clear(); next(80); }
            if (stopped || !any || my < done) return;
            done = my;
            if (shot != null) { last = shot; again = 2; movedAt = SystemClock.uptimeMillis(); host.feed(shot); }
            else if (again > 0 && last != null) { again--; host.feed(last); } // lets the blend run out to the last picture
        });
    }

    /** Paints each window over the reduced picture at its place on screen. */
    static boolean compose(Bitmap base, float scale, Bitmap[] got, Rect[] at) { return compose(base, scale, got, at, null); }
    /** keys is where an open keyboard lies; the first picture already shows it, so nothing is painted over it. */
    static boolean compose(Bitmap base, float scale, Bitmap[] got, Rect[] at, Rect keys) {
        Canvas c = new Canvas(base); if (keys != null && !keys.isEmpty()) c.clipOutRect(keys.left * scale, keys.top * scale, keys.right * scale, keys.bottom * scale);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG); RectF d = new RectF();
        boolean any = false;
        for (int i = 0; i < got.length; i++) if (got[i] != null) {
            place(at[i], got[i].getWidth(), got[i].getHeight(), Math.round(base.getHeight() / scale), d);
            d.set(d.left * scale, d.top * scale, d.right * scale, d.bottom * scale);
            c.drawBitmap(got[i], null, d, p); got[i].recycle(); got[i] = null; any = true;
        }
        return any;
    }
    /**
     * Where a window's picture belongs on screen. The bounds Android reports leave out what the status bar, the
     * keyboard and the like cover, but the picture is of the whole window: squeezed into the bounds, the app looks
     * shrunk and moved. So a picture that is larger than its bounds keeps its own size.
     */
    static void place(Rect at, int w, int h, int screenHeight, RectF out) {
        float left = at.left, top = at.top, wide = Math.max(w, at.width()), tall = at.height();
        if (h > at.height()) {
            tall = h;
            // only the status bar is above it, or it reaches past the bottom: the window starts higher than its bounds
            top = at.top <= screenHeight / 16 ? Math.min(0, at.top) : Math.min(at.top, screenHeight - h);
        }
        out.set(left, top, left + wide, top + tall);
    }
    /** A tiny version of the picture, enough to tell whether anything visible moved. */
    static int[] sign(Bitmap b) {
        Bitmap t = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(b, 108, 234, true), 27, 58, true);
        int[] o = new int[27 * 58]; t.getPixels(o, 0, 27, 0, 0, 27, 58);
        return o;
    }
    static boolean differs(int[] a, int[] b) {
        if (a == null) return true;
        for (int i = 0; i < a.length; i++)
            for (int s = 0; s < 24; s += 8) if (Math.abs((a[i] >> s & 255) - (b[i] >> s & 255)) > 3) return true;
        return false;
    }
}
