package com.glasscenter.app;

import android.accessibilityservice.AccessibilityService;
import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.concurrent.Executor;

/**
 * Keeps a floating capsule from another app (MaterialCapsule and the like) in front of the panel. Both live in the same
 * window layer, where the newest is on top, so the panel draws a fresh copy of the capsule and lets touches there through.
 */
@TargetApi(34)
final class Island {
    private final CoreService s; private final Host host; private final Executor worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stopped;
    private int misses;

    Island(CoreService s, Host host, Executor worker) { this.s = s; this.host = host; this.worker = worker; }
    void start(int in) { main.postDelayed(this::tick, in); }
    void stop() { stopped = true; main.removeCallbacksAndMessages(null); }

    private void tick() {
        if (stopped) return;
        AccessibilityWindowInfo w = find();
        if (w == null) { host.island(null, null); again(1000); return; }
        final Rect at = new Rect(); w.getBoundsInScreen(at);
        try {
            s.takeScreenshotOfWindow(w.getId(), worker, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    Bitmap cut = null; final Rect box = new Rect();
                    try (HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace()), sw = hw.copy(Bitmap.Config.ARGB_8888, false);
                        hw.recycle();
                        if (sw.getWidth() > at.width() + 2 && sw.getWidth() >= host.getWidth()) at.offsetTo(0, 0);
                        if (visible(sw, box)) cut = Bitmap.createBitmap(sw, box.left, box.top, box.width(), box.height());
                    } catch (Throwable ignored) { }
                    box.offset(at.left, at.top);
                    final Bitmap out = cut;
                    main.post(() -> { if (!stopped) { misses = 0; host.island(out, out == null ? null : box); } });
                }
                @Override public void onFailure(int code) { main.post(() -> { if (!stopped && ++misses > 4) host.island(null, null); }); }
            });
        } catch (Exception ignored) { }
        again(342);
    }
    private void again(int ms) { main.postDelayed(this::tick, ms); }

    private AccessibilityWindowInfo find() {
        int h = host.getHeight();
        try {
            for (AccessibilityWindowInfo w : s.getWindows()) {
                int t = w.getType();
                if (t != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && t != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                if (w.getDisplayId() != Display.DEFAULT_DISPLAY) continue;
                Rect r = new Rect(); w.getBoundsInScreen(r);
                AccessibilityNodeInfo root = w.getRoot();
                String pkg = root == null || root.getPackageName() == null ? "" : root.getPackageName().toString();
                if (wanted(t, pkg, w.getTitle(), r, h, s.getPackageName())) return w;
            }
        } catch (Exception ignored) { }
        return null;
    }
    static boolean wanted(int type, String pkg, CharSequence title, Rect r, int screen, String own) {
        if (pkg.equals(own) || pkg.equals("com.android.systemui") || (title != null && title.toString().startsWith("Glass"))) return false;
        if (pkg.isEmpty() && type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return false;
        return !r.isEmpty() && r.top < screen * 0.12f && r.height() < screen * 0.6f;
    }
    /** Finds the part of the window that isn't see-through. */
    static boolean visible(Bitmap b, Rect out) {
        int w = b.getWidth(), h = b.getHeight(); int[] row = new int[w];
        int l = w, t = h, r = -1, m = -1;
        for (int y = 0; y < h; y++) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) if (row[x] >>> 24 > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; m = y; }
        }
        if (r < l || m < t) return false;
        out.set(l, t, r + 1, m + 1);
        return true;
    }
}
