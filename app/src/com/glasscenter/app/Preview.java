package com.glasscenter.app;

import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;

/** Live sample of the glass on the Look tab. It uses the same drawing code as the real panels. */
final class Preview extends Panel {
    private Bitmap base;
    private int scene;
    private float bx = -1, by, ox;
    private boolean held;
    private final RectF r = new RectF();
    private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG);

    Preview(Context c) { super(c); setContentDescription("Live glass preview. Tap to change the sample behind it."); }

    private Tilt tilt;
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Tilt.on(getContext())) { tilt = new Tilt(getContext(), this::lean); tilt.start(); }
    }
    @Override protected void onDetachedFromWindow() { if (tilt != null) tilt.stop(); tilt = null; super.onDetachedFromWindow(); }
    private float tx, ty;
    private void lean() {
        float a = tilt == null ? 0 : Prefs.get(getContext(), "parallaxamt"), far = 22 * u * a;
        if (tilt != null) { tx += (tilt.x - tx) * 0.3f; ty += (tilt.y - ty) * 0.3f; }
        glass.camera(-tx * far, ty * far, 1, tx * 0.9f * a, -ty * 0.9f * a);
        invalidate();
    }

    void scene(int s) { scene = s; base = null; }
    @Override float unit(int w, int h) { return w / 494f; }
    @Override void arrange(int w, int h) {
        if (base == null || base.getWidth() != w || base.getHeight() != h) {
            base = sample(scene, w, h, u);
            if (bx < 0) { bx = 400 * u; by = 270 * u; }
            refresh(true);
        }
    }
    void refresh(boolean blur) {
        if (base == null) return;
        if (blur || shot == null) shot = Glass.shot(getContext(), base);
        glass.setup(getContext(), shot, base.getWidth(), base.getHeight(), u);
        lean();
    }
    @Override protected void onDraw(Canvas c) { if (glass.ready()) { glass.backdrop(c, 1); paint(c, 1); } }

    @Override void paint(Canvas c, float a) {
        float s = Prefs.controlScale(getContext()), n = Prefs.notifScale(getContext()), k = u * s, m = u * n;
        ox = (getWidth() - 484 * k) / 2;
        float y = 16 * u, h = 97 * k;
        wide(c, 13, y, k, R.drawable.ic_wifi, "Wi-Fi", "On", BLUE);
        r.set(ox + 254 * k, y, ox + 351 * k, y + h); glass.shape(c, r, h, WHITE, 0.05f, 1);
        icon(c, R.drawable.ic_photo_camera, r.centerX(), r.centerY(), 50 * k, WHITE, 1);
        r.set(ox + 374 * k, y, ox + 471 * k, y + h); glass.shape(c, r, h, WHITE, 0.26f, 1);
        icon(c, R.drawable.ic_bluetooth, r.centerX(), r.centerY(), 50 * k, BLUE, 1);
        y += h + 14 * u;
        r.set(13 * u, y, 481 * u, y + 92 * m); glass.shape(c, r, 34 * m, WHITE, 0.10f, 1);
        flat.setColor(0xFFE6E6E8); c.drawRoundRect(31 * u, y + 20 * m, 31 * u + 52 * m, y + 72 * m, 15 * m, 15 * m, flat);
        icon(c, R.drawable.ic_notifications, 31 * u + 26 * m, y + 46 * m, 32 * m, 0xFF2B2C2F, 1);
        label(c, "Notification", 49 * u + 52 * m, y + 40 * m, 20 * m, 0, WHITE, 1, true);
        label(c, "Messages will look like this", 49 * u + 52 * m, y + 66 * m, 18.5f * m, 470 * u - 49 * u - 52 * m, 0xE1FFFFFF, 1, false);
        y += 92 * m + 14 * u;
        wide(c, 13, y, k, R.drawable.ic_flashlight_on, "Flashlight", "Off", 0);
        float d = (held ? 56 : 48) * u;
        r.set(bx - d, by - d, bx + d, by + d);
        glass.shape(c, r, d, WHITE, 0.02f, 1);
    }
    private void wide(Canvas c, float x, float y, float k, int ic, String name, String sub, int fill) {
        r.set(ox + x * k, y, ox + (x + 217.4f) * k, y + 97 * k); glass.shape(c, r, 60 * k, WHITE, 0.05f, 1);
        flat.setColor(fill == 0 ? 0x26FFFFFF : fill); c.drawCircle(r.left + 48.5f * k, r.centerY(), 31 * k, flat);
        icon(c, ic, r.left + 48.5f * k, r.centerY(), 38 * k, WHITE, 1);
        label(c, name, r.left + 92 * k, r.centerY() - 3 * k, 21 * k, 0, WHITE, 1, true);
        label(c, sub, r.left + 92 * k, r.centerY() + 21 * k, 17.5f * k, 0, 0xB0FFFFFF, 1, false);
    }

    Runnable onTap;
    private float dx, dy; private boolean grab;
    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) { dx = e.getX(); dy = e.getY(); grab = Math.hypot(dx - bx, dy - by) < 75 * u; }
        held = grab && a != MotionEvent.ACTION_UP && a != MotionEvent.ACTION_CANCEL;
        if (grab) { bx = Math.max(0, Math.min(getWidth(), e.getX())); by = Math.max(0, Math.min(getHeight(), e.getY())); }
        else if (a == MotionEvent.ACTION_UP && Math.hypot(e.getX() - dx, e.getY() - dy) < slop && onTap != null) onTap.run();
        invalidate();
        return true;
    }

    /** Invented sample screens: a home screen, a white page and a black page. */
    static Bitmap sample(int scene, int w, int h, float u) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b); Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (scene == 0) {
            p.setShader(new LinearGradient(0, 0, w * 0.4f, h, new int[]{0xFF8A9299, 0xFF5D666E, 0xFF2E3338}, null, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p); p.setShader(null);
            int[] k = {0xFFD9A441, 0xFF4E8F6A, 0xFFE9E9EA, 0xFFC4604F, 0xFF4778A8, 0xFF1D1F22};
            for (int y = 0; y * 116 * u < h; y++) for (int x = 0; x < 4; x++) {
                p.setColor(k[(x * 5 + y * 3) % 6]);
                float l = (38 + x * 116) * u, t = (28 + y * 116) * u;
                c.drawRoundRect(l, t, l + 72 * u, t + 72 * u, 20 * u, 20 * u, p);
            }
            return b;
        }
        boolean light = scene == 1;
        c.drawColor(light ? 0xFFFFFFFF : 0xFF0C0D0F);
        p.setColor(light ? 0xFFE3E4E6 : 0xFF26282B); c.drawRect(0, 0, w, 96 * u, p);
        p.setColor(light ? 0xFF4778A8 : 0xFF35506B); c.drawRoundRect(300 * u, 226 * u, 480 * u, 350 * u, 14 * u, 14 * u, p);
        p.setColor(light ? 0xFF33363D : 0xFFC9CCD4);
        for (int i = 0; (122 + i * 26) * u < h; i++) c.drawRect(20 * u, (122 + i * 26) * u, (i < 4 || i > 9 ? 440 - i % 4 * 37 : 270 - i % 3 * 40) * u, (132 + i * 26) * u, p);
        return b;
    }
}
