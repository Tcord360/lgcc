package com.glasscenter.app;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.FrameLayout;

/** Holds the open/close spring and the row of pages: -1 is notifications, 0 and up are pages of controls. */
final class Host extends FrameLayout {
    final Spring open = new Spring(0, 1, 1), page = new Spring(0, 1, 1);
    final ControlPanel controls;
    final NotifPanel notifs;
    /** How far the rows and cards are pulled apart, in layout units. */
    final Spring spread = new Spring(0, 1, 1);
    private final float give;
    void spread(float px) {
        if (u <= 0) return; // no size yet: the finger can be faster than the first layout
        float d = Math.max(0, px) / u;
        spread.snap(give <= 0 ? 0 : 320 * give * (1 - 1 / (1 + d / (300 * give))));
        kick();
    }
    void unspread(float push) { spread.tune(230 * speed, Math.max(0.34f, bounce * 0.75f)); spread.target = 0; if (u > 0) spread.v += push / u * give; kick(); }
    boolean dragging, closing;
    /** The panel has been fully open, so from here a way down is a closing and not an opening taken back. */
    private boolean was;
    /** Seconds a hand-made closing takes; 0 while the spring is in charge. */
    private float closeSeconds;
    boolean leaving() { return was && (closing || open.x < 0.97f); }
    Runnable onClosed, onClosing, onTopPull;
    private final Glass glass = new Glass();
    private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill = new RectF(), r = new RectF();
    private final float bounce, speed;
    private final int side, slop;
    private Glass.Shot shot;
    private float u, downX, downY, lastX, lastY, vx, vy;
    private long lastT, frameAt;
    private int mode; // 0 undecided, 1 page, 2 pull
    private boolean onPill, bottom, fromTop, running;
    private float topX;

    Host(Context c, Sys sys, boolean startControls) {
        super(c);
        setWillNotDraw(false);
        setFocusable(true); setFocusableInTouchMode(true);
        bounce = Prefs.damping(c);
        side = Prefs.swap(c) ? 1 : -1; // where notifications sit relative to controls
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        controls = new ControlPanel(c, sys); notifs = new NotifPanel(c);
        controls.host = notifs.host = this;
        addView(controls); addView(notifs);
        speed = Prefs.speed(c); give = Prefs.give(c);
        page.tune(210 * speed, bounce);
        page.snap(startControls ? 0 : -1);
        lazy = startControls;
    }
    // ---- the Wi-Fi and Bluetooth menus ----

    private Picker menu;
    void menu(boolean bluetooth) {
        if (menu != null || closing) return;
        menu = new Picker(getContext(), this, controls.sys, bluetooth, Math.max(controls.top, Panel.hole.bottom));
        addView(menu, new LayoutParams(-1, -1));
        menu.setAlpha(0); menu.setScaleX(0.92f); menu.setScaleY(0.92f);
        menu.animate().alpha(1).scaleX(1).scaleY(1).setDuration(180).start();
        controls.setVisibility(INVISIBLE); // the pane takes the place of the buttons
        kick();
    }
    void closeMenu() {
        if (menu == null) return;
        keyboard(false);
        removeView(menu); menu = null;
        controls.setVisibility(VISIBLE);
        requestFocus();
        kick();
    }
    /** The panel stays out of the keyboard's way, except while a password is being typed into it. */
    void keyboard(boolean on) {
        if (!(getLayoutParams() instanceof WindowManager.LayoutParams)) return;
        WindowManager.LayoutParams p = (WindowManager.LayoutParams) getLayoutParams();
        int flags = on ? p.flags & ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM : p.flags | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        if (flags == p.flags) return;
        if (!on) getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(), 0);
        p.flags = flags;
        try { getContext().getSystemService(WindowManager.class).updateViewLayout(this, p); } catch (Exception ignored) { }
    }
    void setShot(Glass.Shot b, int statusBar) { shot = b; controls.setShot(b, statusBar); notifs.setShot(b, statusBar); setup(); }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startTilt();
        if (!demo) measureHandle();
        if (lazy) postDelayed(this::fillNotifs, 380);
    }
    /** Notifications are loaded after the controls have opened, or at once when they are about to be seen. */
    boolean lazy;
    void fillNotifs() { if (lazy) { lazy = false; notifs.layoutAll(); notifs.flight(1); kick(); } }
    private float cover() { return Math.min(1, open.x * 1.25f); }
    // With gesture navigation the bar is hidden while the panel is open, so a swipe up from the bottom closes the panel
    // instead of leaving the app. The panel draws the handle itself, so it never seems to go, and keeps its first picture,
    // so the app laying itself out again underneath is never seen.
    static boolean gestures(android.content.Context c) { return android.provider.Settings.Secure.getInt(c.getContentResolver(), "navigation_mode", 0) == 2; }
    /** True while the navigation bar is hidden. */
    private boolean barGone;
    private long barBack;
    private float veil;
    /** The app underneath takes a moment to move back once the bar returns. */
    private static final int REFLOW = 170;
    private void showBar() {
        if (!barGone) return;
        barGone = false; barBack = SystemClock.uptimeMillis();
        WindowInsetsController k = isAttachedToWindow() ? getWindowInsetsController() : null;
        if (k != null) k.show(WindowInsets.Type.navigationBars());
    }
    private void hideBar() {
        if (barGone || demo || homeZone == 0) return;
        WindowInsetsController k = isAttachedToWindow() ? getWindowInsetsController() : null;
        if (k != null) {
            k.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            k.hide(WindowInsets.Type.navigationBars()); barGone = true;
        }
    }
    private final RectF handle = new RectF();
    /** How far up from the bottom a touch belongs to the system's Home gesture. 0 without gesture navigation. */
    private float homeZone;
    private void measureHandle() {
        handle.setEmpty(); homeZone = 0;
        android.content.ContentResolver cr = getContext().getContentResolver();
        if (!gestures(getContext())) return;
        WindowMetrics m = getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics();
        homeZone = m.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures()).bottom;
        // Samsung lets the handle be turned off
        if (android.provider.Settings.Global.getInt(cr, "navigation_bar_gesture_hint", 1) == 0) return;
        float dp = getResources().getDisplayMetrics().density, w = m.getBounds().width(), h = m.getBounds().height();
        float half = 0.17f * w, y = h - 7.3f * dp;
        handle.set(w / 2f - half, y - 2 * dp, w / 2f + half, y + 2 * dp);
    }
    @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
        super.onLayout(ch, l, t, r, b);
        // keeps the back gesture from grabbing swipes that start near the sides
        if (!demo && cap != null) post(() -> { if (fresh && islandPic == null) island(null, null); });
        if (!demo) setSystemGestureExclusionRects(java.util.Collections.singletonList(new Rect(0, 0, r - l, b - t)));
    }
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); setup(); }
    private void setup() {
        if (getWidth() == 0) return;
        u = Math.min(getWidth() / 494f, getHeight() / 1130f);
        glass.setup(getContext(), shot, getWidth(), getHeight(), u);
        place();
    }
    Panel current() { return page.target < -0.5f ? notifs : controls; }
    /** True when higher page numbers lie to the right. */
    boolean right() { return side < 0; }
    int at() { return Math.max(0, Math.round(page.target)); }
    /** How far page k is from its place on screen. */
    float offset(int k) { return -side * (k - page.x) * getWidth() * 1.06f; }
    private int first() { return -1; }
    private int slots() { return controls.pages() + 1; }
    /** Centre of the n-th mark in the switcher; mark 0 is notifications. */
    private float slot(float n) { return pill.centerX() - side * (n - (slots() - 1) / 2f) * 22 * u; }
    private void place() {
        controls.shift = page.x > 0 ? 0 : offset(0);
        notifs.shift = offset(-1);
        float cx = getWidth() / 2f, y = getHeight() - 52 * u, half = slots() * 11 * u;
        pill.set(cx - half, y - 4 * u, cx + half, y + 4 * u);
    }

    void dragTo(float p) {
        dragging = true; closing = false; veil = 0;
        if (p < 0.97f) showBar();
        spread((p - 1) * 0.55f * getHeight());
        open.snap(p <= 0 ? 0 : p > 1 ? 1 + 0.30f * (1 - 1 / (1 + (p - 1) * 1.2f)) : p);
        kick();
    }
    /** v is in panel-heights per second, positive when moving open. */
    void release(float v) {
        boolean go = v > 0.8f || (v > -0.8f && open.x > 0.4f);
        open.v = Math.max(-9, Math.min(9, v));
        settle(go);
    }
    /** Fully open and still, for the preview in the app. */
    void still() { open.snap(1); for (Panel p : new Panel[]{controls, notifs}) for (Spring s : p.lag) s.snap(1); controls.flight(1); notifs.flight(1); place(); }
    void reload() { amount = Tilt.on(getContext()) ? Prefs.get(getContext(), "parallaxamt") : 0; tilting(0); controls.layoutAll(); notifs.layoutAll(); still(); controls.invalidate(); notifs.invalidate(); }
    boolean demo;
    private long mixAt, mixedAt; private float mixFor;
    /** A newer picture of what is behind the panel. The blend lasts about as long as the wait for the next one. */
    void feed(Glass.Shot s) {
        long now = SystemClock.uptimeMillis();
        long since = now - mixAt;
        mixFor = since < 220 ? Math.max(40, since * 1.1f) : since > 1200 ? 120 : Math.max(300, Math.min(500, since)); mixAt = now; // the first one after opening comes in quickly
        shot = controls.shot = notifs.shot = s;
        glass.feed(s); controls.glass.feed(s); notifs.glass.feed(s);
        kick();
    }
    /** Real-time pictures come fast enough to be shown as they are. */
    void now(Glass.Shot s) {
        mixFor = 0;
        shot = controls.shot = notifs.shot = s;
        glass.show(s); controls.glass.show(s); notifs.glass.show(s);
        invalidate(); controls.invalidate(); notifs.invalidate();
    }
    private Tilt tilt; private float amount, tiltX, tiltY;
    /** Buttons and cards float towards you: they slide against the background when the phone is turned. */
    float leanX() { return tiltX * 8 * u * amount; }
    float leanY() { return -tiltY * 8 * u * amount; }
    private boolean tilting(float dt) {
        float o = Panel.clamp(open.x), k = 1 - (float) Math.exp(-13 * dt);
        if (tilt != null) { tiltX += (tilt.x - tiltX) * k; tiltY += (tilt.y - tiltY) * k; }
        float far = 22 * u * amount * o;
        for (Glass g : new Glass[]{glass, controls.glass, notifs.glass})
            g.camera(-tiltX * far, tiltY * far, 1, tiltX * 0.9f * amount, -tiltY * 0.9f * amount);
        return tilt != null && Math.abs(tilt.x - tiltX) + Math.abs(tilt.y - tiltY) > 0.003f;
    }
    @Override protected void onDetachedFromWindow() { if (tilt != null) tilt.stop(); tilt = null; super.onDetachedFromWindow(); }
    private void startTilt() {
        amount = Tilt.on(getContext()) ? Prefs.get(getContext(), "parallaxamt") : 0;
        if (amount > 0 && tilt == null) { tilt = new Tilt(getContext(), this::kick); tilt.start(); }
    }
    boolean marker;
    private Pill cap; private boolean fresh = true;
    private final Paint cut = new Paint(Paint.ANTI_ALIAS_FLAG); { cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR)); }
    void capsule(Pill p) { cap = p; }
    /** The capsule was tapped. It is about to grow, which only shows with the panel out of the way. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { if (cap != null && islandPic == null && !closing) postDelayed(this::hide, 40); return false; }
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) homeTouch = e.getY() > getHeight() - homeZone;
        boolean used = super.dispatchTouchEvent(e);
        // the system takes the touch away when it becomes a Home or app-switch swipe: the panel leaves with it
        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL && homeTouch && !demo) { homeTouch = false; hide(); }
        return used;
    }
    private boolean homeTouch;
    private Bitmap islandPic; private Rect islandAt;
    /** Shows another app's floating capsule on top, and leaves its spot open so touches reach the real one. */
    void island(Bitmap b, Rect at) {
        boolean same = !fresh && (at == null ? islandAt == null : at.equals(islandAt));
        islandPic = b; islandAt = at;
        invalidate();
        if (same || getRootSurfaceControl() == null || getWidth() == 0) return;
        fresh = false;
        Rect open = at != null ? at : cap != null ? cap.at : null;
        Region all = new Region(0, 0, getWidth(), getHeight());
        if (open != null) all.op(open, Region.Op.DIFFERENCE);
        getRootSurfaceControl().setTouchableRegion(open == null ? null : all);
    }
    /** The corner this panel's controls come out of: the right one, unless the sides are swapped. */
    boolean cornerRight() { return side < 0; }
    /** Returns true while a blend is running. */
    private boolean blend() {
        if (mixFor == 0) return false;
        long now = SystemClock.uptimeMillis();
        if (now - mixedAt < 30) return true; // the blend is slow; 30 steps a second are plenty
        mixedAt = now;
        float m = Math.min(1, (SystemClock.uptimeMillis() - mixAt) / mixFor);
        glass.mix(m); controls.glass.mix(m); notifs.glass.mix(m);
        if (m == 1) mixFor = 0;
        return m < 1;
    }
    void show() { settle(true); }
    void hide() { settle(false); }
    private void settle(boolean go) {
        if (!go) closeMenu();
        if (!go && !closing && onClosing != null) onClosing.run();
        if (go) veil = 0;
        else if (!closing) { showBar(); if (SystemClock.uptimeMillis() - barBack < REFLOW) veil = cover(); }
        closeSeconds = go || !was ? 0 : current().closeSeconds();
        if (spread.x != 0) unspread(0);
        dragging = false; closing = !go; open.target = go ? 1 : 0;
        open.tune((go ? 260 : 560) * speed, 1); // the background never wobbles; each button brings its own bounce
        kick();
    }
    private void tapPill(float x) {
        int hit = 0;
        for (int n = 1; n < slots(); n++) if (Math.abs(slot(n) - x) < Math.abs(slot(hit) - x)) hit = n;
        // tapping the current mark steps on, so two marks still work as a plain switch
        if (hit - 1 == Math.round(page.target)) hit = hit == 0 ? 1 : hit == 1 ? 0 : 1;
        goPage(hit - 1);
    }
    /** Whether the finger came from the corner of the panel that is not showing. */
    private boolean otherWanted() {
        float share = Prefs.get(getContext(), "split"), f = topX / getWidth();
        return (side > 0 ? f < share : f > 1 - share) != (current() == controls);
    }
    /** Drops the panel that belongs to this top corner in from above. */
    private void pullOther() {
        if (onTopPull != null) onTopPull.run();
        boolean swap = side > 0; float share = Prefs.get(getContext(), "split"), f = topX / getWidth();
        boolean wantControls = swap ? f < share : f > 1 - share;
        if (wantControls == (current() == controls)) return;
        page.snap(wantControls ? 0 : -1);
        for (Spring q : (wantControls ? controls : notifs).lag) { q.x = 0.25f; q.v = 0; }
        if (wantControls) controls.flight(0); else { fillNotifs(); notifs.flight(0); }
        controls.buzz(HapticFeedbackConstants.CLOCK_TICK);
        kick();
    }
    /** A quick swipe over a control. dx is how far it went sideways. */
    void flick(float dx) {
        int was = Math.round(page.target), to = Math.max(-1, Math.min(controls.pages() - 1, was + (side * dx > 0 ? 1 : -1)));
        if (to != was) { page.v = Math.max(-7, Math.min(7, side * dx / getWidth() * 5)); goPage(to); }
    }
    void goPage(int n) {
        if (n < 0) fillNotifs();
        page.target = n;
        controls.buzz(HapticFeedbackConstants.CLOCK_TICK);
        kick();
    }

    private boolean landed;
    void kick() { if (!running) { running = true; frameAt = 0; postOnAnimation(step); } }
    private final Runnable step = this::tickFrame;
    private void tickFrame() {
        long now = SystemClock.uptimeMillis();
        boolean more = frame(frameAt == 0 ? 0.008f : (now - frameAt) / 1000f);
        frameAt = now; running = more;
        if (more) postOnAnimation(step);
    }
    /** Advances everything by dt seconds. */
    boolean frame(float dt) {
        boolean more;
        if (closing && !dragging && closeSeconds > 0) { // a hand-made closing runs on the clock
            open.x = Math.max(0, open.x - Math.min(dt, 0.05f) / closeSeconds); open.v = 0;
            more = true;
        } else more = !dragging && open.step(dt);
        if (!dragging && !closing && open.target == 1 && open.x >= 0.97f) was = true;
        // only once the picture covers everything
        if (!closing && open.target == 1 && open.x >= 0.9f) hideBar();
        if (closing && veil > 0) { // the buttons are leaving already; the blur waits until the app underneath is back in place
            if (SystemClock.uptimeMillis() - barBack >= REFLOW) veil = Math.max(0, veil - dt / 0.13f);
            more = true;
        }
        // a hand-made closing is drawn once at the very end of its path before the panel goes
        boolean timedOut = closing && closeSeconds > 0, arrived = timedOut ? open.x <= 0 && landed : open.x <= 0.01f;
        landed = timedOut && open.x <= 0;
        if (closing && arrived && veil <= 0) {
            open.snap(0); closing = false;
            if (onClosed != null) post(onClosed);
            invalidate();
            return false;
        }
        if (mode != 1) more |= page.step(dt);
        more |= spread.step(dt);
        place();
        more |= blend();
        more |= tilting(dt);
        more |= controls.follow(dt) | notifs.follow(dt);
        more |= controls.animate(dt) | notifs.animate(dt);
        invalidate(); controls.invalidate(); notifs.invalidate();
        if (menu != null) menu.invalidate();
        return more;
    }

    @Override protected void dispatchDraw(Canvas c) {
        content(c);
        if (!demo && !handle.isEmpty()) {
            flat.setShader(null); flat.setStyle(Paint.Style.FILL); flat.setColor(Panel.WHITE);
            flat.setAlpha((int) (200 * Panel.clamp(closing ? Math.max(veil, cover()) : cover())));
            c.drawRoundRect(handle, handle.height() / 2, handle.height() / 2, flat);
        }
        // the real capsule lies right below this window, so an opening of its exact shape puts it in front
        if (cap != null && islandPic == null) c.drawRoundRect(cap.at.left, cap.at.top, cap.at.right, cap.at.bottom, cap.radius, cap.radius, cut);
        if (islandPic == null) return;
        flat.setColor(Panel.WHITE); flat.setAlpha((int) (255 * Panel.clamp(open.x * 4)));
        c.drawBitmap(islandPic, islandAt.left, islandAt.top, flat);
    }
    private void content(Canvas c) {
        if (glass.ready()) glass.backdrop(c, closing ? Math.max(veil, cover()) : cover());
        super.dispatchDraw(c);
        if (marker) { flat.setColor(0xFFFF00FF); c.drawRect(0, getHeight() - 14, 14, getHeight(), flat); }
        float a = Panel.clamp((open.x - 0.3f) / 0.6f) * (1 - controls.editing());
        if (a <= 0.01f || !glass.ready() || demo || Prefs.raw(getContext(), "pill") == 0) return;
        // plain dots; the one for this page is a longer bar that flows into the next while you swipe
        float y = pill.centerY() + (1 - open.x) * 60 * u, at = Math.max(0, Math.min(slots() - 1, page.x + 1));
        flat.setShader(null); flat.setStyle(Paint.Style.FILL); flat.setColor(Panel.WHITE);
        for (int n = 0; n < slots(); n++) {
            float near = Panel.clamp(1 - Math.abs(at - n)), w = (3.5f + 6.5f * near) * u, x = slot(n);
            flat.setAlpha((int) (255 * a * (0.38f + 0.57f * near)));
            c.drawRoundRect(x - w, y - 3.5f * u, x + w, y + 3.5f * u, 3.5f * u, 3.5f * u, flat);
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (demo) return true;
        if (menu != null) return false; // the menu has every touch to itself
        float x = e.getX(), y = e.getY();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            down(e);
            return onPill;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && mode == 0) {
            float dx = Math.abs(x - downX), dy = Math.abs(y - downY);
            // a pull from the top edge brings in the other panel, just like when nothing is open
            if (fromTop && !controls.inEdit() && dy > slop && dy > dx && y > downY) { start(3, e); return true; }
            if (dx > slop && dx > dy * 1.2f && (bottom && !controls.inEdit() && !(current() == controls && controls.grabbed()) || current().canPage(downX, downY))) { start(1, e); return true; }
        }
        return false;
    }
    private void down(MotionEvent e) {
        downX = lastX = e.getX(); downY = lastY = e.getY(); lastT = e.getEventTime(); vx = vy = 0; mode = 0;
        bottom = downY > getHeight() - 110 * u;
        fromTop = downY < Math.max(controls.top, 34 * u) + 14 * u; topX = downX;
        r.set(pill); r.inset(-34 * u, -28 * u);
        onPill = Prefs.raw(getContext(), "pill") == 1 && controls.editing() == 0 && r.contains(downX, downY);
    }
    private void start(int m, MotionEvent e) { if (m == 1) fillNotifs(); mode = m; lastX = e.getX(); lastY = e.getY(); lastT = e.getEventTime(); downY = lastY; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (demo) return false;
        if (menu != null) return true; // what is left of the hold that opened it
        float x = e.getX(), y = e.getY(), h = 0.55f * getHeight();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: return onPill;
            case MotionEvent.ACTION_MOVE:
                if (mode == 0) {
                    float ax = Math.abs(x - downX), ay = Math.abs(y - downY);
                    if (Math.max(ax, ay) > slop) start(ax > ay ? 1 : 2, e);
                    return true;
                }
                float dt = Math.max(1, e.getEventTime() - lastT) / 1000f;
                vx = 0.6f * vx + 0.4f * (x - lastX) / dt; vy = 0.6f * vy + 0.4f * (y - lastY) / dt;
                if (mode == 3) {
                    if (y - downY > 26 * u) {
                        if (otherWanted()) { mode = 4; pullOther(); }
                        else { mode = 5; downY = y; controls.anchor = null; if (onTopPull != null) onTopPull.run(); }
                    }
                    return true;
                }
                if (mode == 5) { spread(y - downY); return true; }
                if (mode == 4) return true;
                if (mode == 1) {
                    float p = page.x + side * (x - lastX) / getWidth() * (page.x < first() || page.x > controls.pages() - 1 ? 0.35f : 1);
                    float keep = page.target; page.snap(p); page.target = keep;
                    kick();
                } else dragTo(Math.min(1.2f, 1 + (y - downY) / h));
                lastX = x; lastY = y; lastT = e.getEventTime();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                int m = mode; mode = 0;
                if (m == 0) { if (onPill && e.getActionMasked() == MotionEvent.ACTION_UP) tapPill(e.getX()); }
                else if (m == 5) { unspread(0); return true; }
                else if (m > 2) return true;
                else if (m == 1) {
                    float v = side * vx / getWidth();
                    page.v = Math.max(-7, Math.min(7, v));
                    int was = Math.round(page.target), to = v > 0.5f ? was + 1 : v < -0.5f ? was - 1 : Math.round(page.x + 0.15f * Math.signum(page.x - was));
                    to = Math.max(Math.max(first(), was - 1), Math.min(Math.min(controls.pages() - 1, was + 1), to));
                    if (to != was) goPage(to); else kick();
                } else if (open.x < 0.92f || vy < -300 * u) release(-1); else release(1);
                return true;
        }
        return true;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (menu != null) closeMenu(); else if (!current().back()) hide();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
