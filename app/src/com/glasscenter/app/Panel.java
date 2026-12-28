package com.glasscenter.app;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** One page inside the Host: shared drawing helpers and the row-by-row spring. */
abstract class Panel extends View {
    static final int WHITE = 0xFFFFFFFF, BLUE = 0xFF0A84FF, RED = 0xFFFF453A;
    final Glass glass = new Glass();
    final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    final int slop;
    final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    /** Later rows trail behind earlier ones, which gives the ripple when the panel opens. */
    final Spring[] lag = new Spring[9];
    private static final SparseArray<Bitmap> ICONS = new SparseArray<>();
    private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF at = new RectF();
    Host host;
    Glass.Shot shot;
    int top;
    /** Where the camera sits in the screen, empty if it has none at the top. Text stays clear of it. */
    static final Rect hole = new Rect();
    /** A floating capsule around the camera; text keeps clear of that too. */
    static final Rect capsule = new Rect();
    static void camera(android.view.WindowInsets i) {
        android.view.DisplayCutout d = i == null ? null : i.getDisplayCutout();
        if (d != null) hole.set(d.getBoundingRectTop()); else hole.setEmpty();
        if (!capsule.isEmpty()) hole.union(capsule);
    }
    @Override public android.view.WindowInsets onApplyWindowInsets(android.view.WindowInsets i) {
        android.view.DisplayCutout d = i.getDisplayCutout();
        if (d != null && !d.getBoundingRectTop().isEmpty()) camera(i);
        return super.onApplyWindowInsets(i);
    }
    /** The first height at which text in the middle is free of the camera. */
    float below() { return hole.isEmpty() ? top : Math.max(top, hole.bottom + 5 * getWidth() / 494f); }
    float u = 1, shift, bounce, speed;
    boolean haptic;

    /** Hand-made animations for this page, null for the built-in ones. */
    Anim openAnim, closeAnim;
    /**
     * Seconds a hand-made opening has been playing. It runs on its own clock, the way the editor shows it: tied to the
     * finger, a quick pull would be most of the way along the path before anything could be seen.
     */
    private float run;
    void loadAnims(int slot) { openAnim = Anim.current(getContext(), slot); closeAnim = Anim.current(getContext(), slot + 1); }
    /** The hand-made animation that is moving things right now, or null. */
    Anim moving() { return host.leaving() ? closeAnim : openAnim; }
    /** Seconds the hand-made closing takes, 0 for the built-in one. */
    float closeSeconds() { return closeAnim == null ? 0 : closeAnim.total(); }
    void ran(float at) { run = at < 1 ? 0 : 99; }
    void seek(float seconds) { run = seconds; }
    void flight(float at) { }
    /** Moves a hand-made opening on; returns true while it is still going. */
    boolean runClock(float dt) {
        if (openAnim == null || host.leaving()) return false; // a closing has its own progress
        boolean springs = openAnim.ease == Anim.SPRING;
        float total = springs ? 1.5f : openAnim.total();
        if (host.closing) { if (!springs) run = clamp(host.open.x) * total; return false; } // taken back before it was open
        if (run >= total || run == 0 && host.dragging && host.open.x < 0.12f) return false; // a touch on the status bar isn't a pull yet
        run += Math.min(dt, 0.05f);
        return true;
    }
    /** For a hand-made opening on springs: where the spring of something that starts d late should head. Otherwise NaN. */
    float handTarget(float d) {
        if (openAnim == null || openAnim.ease != Anim.SPRING || host.closing || host.leaving()) return Float.NaN;
        return run > 0 && run >= 0.015f * d / speed ? 1 : 0;
    }
    /** Where something that starts d late is on a timed animation, or NaN when the springs are in charge. */
    float timed(float d) {
        Anim a = moving();
        if (a == null || a.ease == Anim.SPRING) return Float.NaN;
        return a.at(host.leaving() ? clamp(1 - host.open.x) * a.total() : run, d);
    }
    /** The extra fade on the way out. A hand-made closing does its own. */
    float leaveFade(float a) { return host.closing && !(host.leaving() && closeAnim != null) ? a : 1; }

    Panel(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        bounce = Prefs.damping(c); speed = Prefs.speed(c); haptic = Prefs.raw(c, "haptic") == 1;
        float ripple = Prefs.get(c, "ripple") * 2;
        for (int i = 0; i < lag.length; i++) { lag[i] = new Spring(0, 1, 1); lag[i].tune(620 * speed / (1 + 0.085f * i * ripple), Math.min(1, bounce + 0.08f)); }
    }

    void setShot(Glass.Shot b, int statusBar) { shot = b; top = statusBar; if (getWidth() > 0) layoutAll(); }
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { layoutAll(); }
    void layoutAll() {
        int w = getWidth(), h = getHeight();
        u = unit(w, h);
        glass.setup(getContext(), shot, w, h, u);
        arrange(w, h);
    }
    abstract float unit(int w, int h);
    abstract void arrange(int w, int h);
    abstract void paint(Canvas c, float alpha);
    /** Steps this page's own animations; returns true while any still runs. */
    boolean animate(float dt) { return false; }
    /** Whether a sideways swipe starting here may change page. */
    boolean canPage(float x, float y) { return true; }
    boolean back() { return false; }

    final boolean follow(float dt) {
        boolean more = false;
        for (Spring s : lag) { s.target = host.open.x; more |= s.step(dt); }
        return more;
    }
    float lag(int row) { return lag[Math.max(0, Math.min(lag.length - 1, row))].x; }

    @Override protected void onDraw(Canvas c) {
        if (!glass.ready() || Math.abs(shift) > getWidth() * 1.05f) return;
        paint(c, clamp((host.open.x - 0.1f) / 0.7f));
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        return (host == null || host.current() == this) && super.dispatchTouchEvent(e);
    }
    void kick() { if (host != null) host.kick(); else invalidate(); }
    void hide() { if (host != null) host.hide(); }
    void tick() { buzz(HapticFeedbackConstants.VIRTUAL_KEY); }
    void buzz(int kind) { if (haptic) performHapticFeedback(kind); }
    static float clamp(float f) { return Math.max(0, Math.min(1, f)); }

    /** Prepares one more icon each call, so the first opening has nothing left to load. Returns false when all are done. */
    static boolean warmIcon(Context c, int n) {
        java.lang.reflect.Field[] f = R.drawable.class.getFields();
        if (n >= f.length) return false;
        try { if (f[n].getName().startsWith("ic_")) mask(c, f[n].getInt(null)); } catch (Exception ignored) { }
        return true;
    }
    static Bitmap art(Context c, int id) { return mask(c, id); }
    /** Numbers below zero are icons of other apps. */
    private static Bitmap mask(Context c, int id) {
        if (id < 0) { Bitmap x = Ext.icon(c, -id); return x != null ? x : mask(c, R.drawable.ic_filter_none); }
        // Icons are kept as masks: a shared vector would take on the last tint and alpha used in a frame everywhere.
        Bitmap b = ICONS.get(id);
        if (b == null) {
            Bitmap f = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
            Drawable d = c.getDrawable(id).mutate();
            d.setBounds(0, 0, 192, 192); d.draw(new Canvas(f));
            b = f.extractAlpha(); b.setHasMipMap(true); ICONS.put(id, b);
        }
        return b;
    }
    void icon(Canvas c, int id, float x, float y, float size, int color, float alpha) { icon(c, id, x, y, size, color, alpha, 0); }
    void icon(Canvas c, int id, float x, float y, float size, int color, float alpha, float rot) {
        Bitmap b = mask(getContext(), id);
        mask.setColor(color); mask.setAlpha((int) (Color.alpha(color) * clamp(alpha)));
        at.set(-size / 2, -size / 2, size / 2, size / 2);
        c.save(); c.translate(x, y); if (rot != 0) c.rotate(rot);
        c.drawBitmap(b, null, at, mask); c.restore();
    }
    /** Shortens a line that is too long and puts dots at the end. */
    private CharSequence fit(CharSequence s, float maxW) {
        if (maxW <= 0 || text.measureText(s, 0, s.length()) <= maxW) return s;
        int n = text.breakText(s, 0, s.length(), true, Math.max(0, maxW - text.measureText("\u2026")), null);
        while (n > 0 && s.charAt(n - 1) == ' ') n--;
        return s.subSequence(0, n) + "\u2026";
    }
    void label(Canvas c, CharSequence s, float x, float base, float size, float maxW, int color, float alpha, boolean bold) {
        if (s == null) return;
        text.setTypeface(bold ? medium : Typeface.DEFAULT);
        text.setTextSize(size); text.setColor(color);
        text.setAlpha((int) (Color.alpha(color) * clamp(alpha)));
        CharSequence e = fit(s, maxW);
        c.drawText(e, 0, e.length(), x, base, text);
    }
    void center(Canvas c, CharSequence s, float x, float base, float size, float maxW, int color, float alpha, boolean bold) {
        text.setTextAlign(Paint.Align.CENTER); label(c, s, x, base, size, maxW, color, alpha, bold); text.setTextAlign(Paint.Align.LEFT);
    }
}
