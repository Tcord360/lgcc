package com.glasscenter.app;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Puts an invisible strip over the status bar and opens a panel when it is pulled down. */
public class CoreService extends AccessibilityService {
    static CoreService self;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WindowManager wm;
    private Sys sys;
    private View strip;
    private Host panel;
    private Glass.Shot last;
    private long lastAt;
    private int pending = -1;
    private int ticket;
    private long quietUntil;
    private Live live;
    private Island island;
    void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show(); }
    private Bitmap raw; private Pill pill;

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override protected void onServiceConnected() {
        if (Build.VERSION.SDK_INT < 33) return;
        self = this;
        wm = getSystemService(WindowManager.class);
        sys = new Sys(this);
        sys.mendSaver();
        worker.execute(() -> Link.prepare(this));
        try { setCacheEnabled(false); } catch (Exception ignored) { } // no events are requested, so a cache would go stale
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON); f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
        registerReceiver(events, f, Context.RECEIVER_EXPORTED);
        windowAccess();
        updateStrip();
        try { Glass.warm(); } catch (Exception ignored) { }
        warm(0);
        if (Helper.wanted(this)) Helper.apply(this, true);
        ControlPanel.prepare(sys);
    }
    private boolean liveOn() { return Build.VERSION.SDK_INT >= 34 && (Prefs.raw(this, "live") == 1 || Helper.wanted(this)); }
    private void windowAccess() {
        android.accessibilityservice.AccessibilityServiceInfo i = getServiceInfo();
        if (i == null) return;
        int f = android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        i.flags |= f;
        setServiceInfo(i);
    }
    @Override public boolean onUnbind(Intent i) { stop(); return super.onUnbind(i); }
    @Override public void onDestroy() { stop(); worker.shutdown(); super.onDestroy(); }
    private void stop() {
        if (self != this) return;
        self = null;
        try { unregisterReceiver(events); } catch (Exception ignored) { }
        drop(); Helper.apply(this, false); removeStrip(); sys.release(); last = null;
    }

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(i.getAction())) { 
                // Home or Recents closes the panel. Closing Samsung's shade sends the same message, which must not.
                String why = i.getStringExtra("reason");
                boolean leave = "homekey".equals(why) || "recentapps".equals(why);
                if (panel != null && !locked() && (leave || SystemClock.uptimeMillis() > quietUntil)) panel.hide();
                return;
            }
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) { drop(); last = null; sys.sleep(); }
            if (Intent.ACTION_USER_PRESENT.equals(i.getAction()) && NotifService.changed != null) NotifService.changed.run(); // hidden contents may show again
            updateStrip();
        }
    };
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (self != this) return;
        // a dark-mode change also lands here; only a rotation should close the panel
        if (panel != null && c.orientation == Configuration.ORIENTATION_LANDSCAPE) drop();
        updateStrip();
    }

    int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : (int) (28 * getResources().getDisplayMetrics().density);
    }

    private boolean locked() { return UnlockActivity.locked(this); }
    /** Off in landscape (games, video), and on the lock screen unless that was switched on. */
    private void updateStrip() {
        boolean want = Prefs.on(this) && getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT
            && (!locked() || (Prefs.raw(this, "lock") == 1 && getSystemService(android.os.PowerManager.class).isInteractive()));
        if (!want) { removeStrip(); return; }
        if (strip != null) return;
        strip = new View(this);
        strip.setOnTouchListener(new Pull());
        WindowManager.LayoutParams p = params(statusBar());
        p.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        p.setTitle("GlassStrip");
        try { wm.addView(strip, p); } catch (Exception e) { strip = null; }
    }
    private void removeStrip() {
        if (strip != null) try { wm.removeViewImmediate(strip); } catch (Exception ignored) { }
        strip = null;
    }
    private WindowManager.LayoutParams params(int h) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        return p;
    }

    /** Follows the finger from the status bar down. */
    private final class Pull implements View.OnTouchListener {
        float y0, ly, v, p; long lt; boolean done, up; boolean active;
        @Override public boolean onTouch(View view, MotionEvent e) {
            float y = e.getRawY();
            float range = (0.18f + 0.32f * Prefs.get(CoreService.this, "pull")) * getResources().getDisplayMetrics().heightPixels;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (panel != null) { active = false; return true; }
                    ControlPanel.prepare(sys);
                    active = true; done = up = false; y0 = ly = y; v = p = 0; lt = e.getEventTime();
                    boolean swap = Prefs.swap(CoreService.this);
                    float share = Prefs.get(CoreService.this, "split"), at = e.getRawX() / view.getWidth();
                    begin(swap ? at < share : at > 1 - share, () -> {
                        if (up) { if (go()) panel.show(); else drop(); } else panel.dragTo(p);
                    });
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!active) return true;
                    float dt = Math.max(1, e.getEventTime() - lt) / 1000f;
                    v = 0.6f * v + 0.4f * (y - ly) / range / dt; ly = y; lt = e.getEventTime();
                    p = Math.max(0, (y - y0) / range);
                    if (panel != null) panel.dragTo(p);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!active) return true;
                    up = true; active = false;
                    if (panel != null) { if (go()) panel.release(Math.max(1, v)); else panel.release(-1); sweepShade(); }
                    return true;
            }
            return true;
        }
        /** A short flick counts, a plain tap does not. */
        boolean go() { return p > 0.4f || (v > 0.8f && p > 0.04f); }
    }

    void open(boolean control) { if (panel == null) begin(control, () -> panel.show()); }
    void openEditor() { if (panel == null) begin(true, () -> { panel.show(); panel.controls.setEdit(true); }); }

    /** Closes Samsung's own shade, which can slip open behind the panel from the same swipe. */
    void closeShade() {
        if (pending >= 0 || leaveShade) return;
        quietUntil = SystemClock.uptimeMillis() + 700;
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
    }
    private void sweepShade() { for (int t : new int[]{150, 550}) main.postDelayed(this::shutShadeIfOpen, t); }
    /** Asks first, off the main thread: closing a shade that isn't open still makes the system do work mid-animation. */
    private void shutShadeIfOpen() {
        if (self != this || locked()) return; // the lock screen itself would look like an open shade
        worker.execute(() -> { if (shadeOpen()) main.post(this::closeShade); });
    }
    private boolean shadeOpen() {
        try {
            int h = getResources().getDisplayMetrics().heightPixels;
            android.graphics.Rect r = new android.graphics.Rect();
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                if (w.getType() != android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM) continue;
                w.getBoundsInScreen(r);
                if (r.height() > h * 0.5f && owner(w).equals("com.android.systemui")) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }
    private static String owner(android.view.accessibility.AccessibilityWindowInfo w) {
        android.view.accessibility.AccessibilityNodeInfo n = w.getRoot();
        return n == null || n.getPackageName() == null ? "" : n.getPackageName().toString();
    }
    private Runnable afterClose;
    /** Runs something once the panel is completely gone, so nothing of it can get in the way. */
    void after(Runnable r) { if (panel == null) r.run(); else { afterClose = r; hideForPopup(); } }

    /**
     * The stand-in for the helper: opens Samsung's quick panel, presses the button with one of these names on whichever
     * page it is, and closes the panel again. It needs nothing but this accessibility service.
     */
    void press(java.util.List<String> labels, String name) {
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) { toast(name + " didn't switch"); return; }
        main.postDelayed(() -> look(labels, name, 0), 600);
    }
    private void look(java.util.List<String> labels, String name, int turn) {
        if (self != this || locked()) return;
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> pages = new java.util.ArrayList<>();
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                if (!owner(w).equals("com.android.systemui")) continue;
                android.view.accessibility.AccessibilityNodeInfo hit = find(w.getRoot(), labels, pages, 0);
                if (hit != null && hit.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
                    main.postDelayed(() -> performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE), 500);
                    return;
                }
            }
        } catch (Exception ignored) { }
        if (turn >= 11) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
            toast("Add " + name + " to Samsung's quick panel once, then this works");
            return;
        }
        // the panel opens on the page that was used last, so look to the right first and then all the way back
        int way = turn < 4 ? android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
        for (android.view.accessibility.AccessibilityNodeInfo p : pages) p.performAction(way);
        main.postDelayed(() -> look(labels, name, turn + 1), 350);
    }
    /** The button, or what can be tapped around its name. Everything that can scroll is noted on the way. */
    private static android.view.accessibility.AccessibilityNodeInfo find(android.view.accessibility.AccessibilityNodeInfo n,
            java.util.List<String> labels, java.util.List<android.view.accessibility.AccessibilityNodeInfo> pages, int depth) {
        if (n == null || depth > 40) return null;
        if (n.isScrollable()) pages.add(n);
        if (n.isVisibleToUser() && (Tiles.matches(Tiles.clean(n.getContentDescription()), labels) || Tiles.matches(Tiles.clean(n.getText()), labels))) {
            android.view.accessibility.AccessibilityNodeInfo t = n;
            for (int up = 0; t != null && up < 4; up++, t = t.getParent()) if (t.isClickable()) return t;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            android.view.accessibility.AccessibilityNodeInfo hit = find(n.getChild(i), labels, pages, depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    /** Turns the panels on or off without touching the Accessibility setting. */
    static void turn(Context c, boolean on) {
        Prefs.of(c).edit().putInt("enabled", on ? 1 : 0).apply();
        CoreService s = self;
        if (s != null) { if (!on) s.hidePanelNow(); s.updateStrip(); }
    }
    private void hidePanelNow() { if (panel != null) panel.hide(); }

    private void warm(int n) { main.postDelayed(() -> { if (self == this && Panel.warmIcon(this, n)) warm(n + 1); }, 12); }
    private boolean leaveShade;
    /** Closes the glass panel but touches nothing of Samsung's, so a popup that was just opened stays. */
    void hideForPopup() { if (panel != null) { leaveShade = true; panel.hide(); } }

    /** Takes the screen picture first, then adds the panel window, so the panel never appears in its own glass. */
    private void begin(boolean control, Runnable ready) {
        Panel.capsule.setEmpty();
        try { Panel.camera(wm.getMaximumWindowMetrics().getWindowInsets()); } catch (Exception ignored) { }
        final int my = ++ticket;
        final boolean[] used = {false};
        final boolean wantLive = liveOn() && !locked(); // live pictures would show the apps behind the lock screen
        raw = null; pill = null;
        final android.graphics.Rect cam = new android.graphics.Rect(Panel.hole);
        final boolean front = Prefs.raw(this, "island") == 1;
        final java.util.function.Consumer<Glass.Shot> then = b -> {
            if (used[0] || my != ticket || self != this) return;
            used[0] = true;
            if (b != null && !locked()) { last = b; lastAt = SystemClock.uptimeMillis(); }
            else if (b == null && !locked() && last != null && SystemClock.uptimeMillis() - lastAt < 1500) b = last;
            if (attach(control, b)) ready.run();
        };
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    Glass.Shot out = null; Bitmap half = null; Pill found = null;
                    try (android.hardware.HardwareBuffer hb = r.getHardwareBuffer()) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        Bitmap sw = hw.copy(Bitmap.Config.ARGB_8888, false);
                        if (front) found = Pill.find(sw, cam);
                        out = Glass.shot(CoreService.this, sw);
                        if (wantLive) {
                            half = Bitmap.createScaledBitmap(sw, sw.getWidth() / 2, sw.getHeight() / 2, true);
                            if (!half.isMutable()) half = half.copy(Bitmap.Config.ARGB_8888, true);
                        }
                        hw.recycle(); sw.recycle();
                    } catch (Throwable ignored) { }
                    final Glass.Shot b = out;
                    final Bitmap small = half;
                    final Pill cap = found;
                    main.post(() -> { if (my == ticket && !used[0]) { raw = small; pill = cap; } then.accept(b); });
                }
                @Override public void onFailure(int code) { main.post(() -> then.accept(null)); }
            });
        } catch (Exception e) { then.accept(null); return; }
        main.postDelayed(() -> then.accept(null), 400);
    }

    private boolean attach(boolean control, Glass.Shot b) {
        drop();
        leaveShade = false;
        Host n = new Host(this, sys, control);
        if (pill != null) { Panel.capsule.set(pill.at); Panel.hole.union(pill.at); n.capsule(pill); }
        n.setShot(b, statusBar());
        n.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        n.onTopPull = this::sweepShade;
        n.onClosing = this::shutShadeIfOpen;
        n.onClosed = () -> { if (panel == n) { drop(); if (afterClose != null) { Runnable z = afterClose; afterClose = null; main.postDelayed(z, 60); } if (pending >= 0) { int a = pending; pending = -1; main.postDelayed(() -> performGlobalAction(a), 120); } } };
        WindowManager.LayoutParams p = params(ViewGroup.LayoutParams.MATCH_PARENT);
        p.setTitle("GlassPanel");
        // The panel takes the back gesture but never the keyboard, so an open keyboard stays open underneath.
        p.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        if (pill != null) p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        android.graphics.Rect full = wm.getMaximumWindowMetrics().getBounds();
        p.width = full.width(); p.height = full.height();
        p.setFitInsetsTypes(0);
        try { wm.addView(n, p); } catch (Exception e) { return false; }
        panel = n;
        if (raw != null && b != null) { live = new Live(this, n, worker, raw, full.width()); live.start(500); }
        raw = null;
        if (Build.VERSION.SDK_INT >= 34 && Prefs.raw(this, "island") == 1 && !locked()) { island = new Island(this, n, worker); island.start(320); }
        sweepShade();
        return true;
    }
    private void drop() {
        if (live != null) live.stop();
        if (island != null) island.stop();
        island = null;
        live = null;
        Host p = panel; panel = null;
        if (p != null) try { wm.removeViewImmediate(p); } catch (Exception ignored) { }
    }
    /** Runs a system action such as a screenshot once the panel has gone. */
    void globalLater(int action) { pending = action; if (panel != null) panel.hide(); }
}
