package com.glasscenter.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.SeekBar;

/** Greys from the phone's own Material You palette, plus the few custom views the app screen uses. */
final class Ui {
    final int bg, group, text, soft, strong, onStrong, track;
    final boolean night;
    Ui(Context c) {
        night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean dyn = android.os.Build.VERSION.SDK_INT >= 31;
        bg = dyn ? c.getColor(night ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_100) : night ? 0xFF1B1B1D : 0xFFF0F0F2;
        group = dyn ? c.getColor(night ? android.R.color.system_neutral1_800 : android.R.color.system_neutral1_10) : night ? 0xFF303032 : 0xFFFCFCFE;
        text = dyn ? c.getColor(night ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900) : night ? 0xFFF2F2F4 : 0xFF1B1B1D;
        soft = dyn ? c.getColor(night ? android.R.color.system_neutral2_300 : android.R.color.system_neutral2_600) : night ? 0xFFABABAF : 0xFF5E5E62;
        track = dyn ? c.getColor(night ? android.R.color.system_neutral2_700 : android.R.color.system_neutral2_200) : night ? 0xFF46464A : 0xFFD8D8DC;
        strong = dyn ? c.getColor(night ? android.R.color.system_neutral1_100 : android.R.color.system_neutral1_800) : night ? 0xFFE2E2E5 : 0xFF303032;
        onStrong = night ? 0xFF1B1B1D : 0xFFFFFFFF;
    }

    /** Material 3 style slider: thick track, thin upright handle. Touch and TalkBack come from SeekBar. */
    static final class Slider extends SeekBar {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Ui ui; private final float d;
        private final Path clip = new Path();
        Slider(Context c, Ui ui) {
            super(c); this.ui = ui; d = getResources().getDisplayMetrics().density;
            setBackground(null); setPadding((int) (4 * d), 0, (int) (4 * d), 0);
        }
        @Override protected void onDraw(Canvas c) {
            float l = getPaddingLeft(), r = getWidth() - getPaddingRight(), cy = getHeight() / 2f, h = 8 * d;
            float x = l + (r - l) * (getProgress() - getMin()) / (float) (getMax() - getMin());
            clip.rewind(); clip.addRoundRect(l, cy - h, r, cy + h, h, h, Path.Direction.CW);
            c.save(); c.clipPath(clip);
            p.setColor(ui.strong); c.drawRect(l, cy - h, x - 6 * d, cy + h, p);
            p.setColor(ui.track); c.drawRect(x + 6 * d, cy - h, r, cy + h, p);
            c.restore();
            float w = (isPressed() ? 1.2f : 2) * d;
            p.setColor(ui.strong); c.drawRoundRect(x - w, cy - 17 * d, x + w, cy + 17 * d, w, w, p);
        }
    }

    /** On/off mark; the whole row takes the tap. */
    static final class Mark extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final Ui ui; private final boolean on;
        Mark(Context c, Ui ui, boolean on) { super(c); this.ui = ui; this.on = on; setContentDescription(on ? "On" : "Off"); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            p.setColor(on ? ui.strong : ui.track); c.drawRoundRect(0, 0, w, h, r, r, p);
            p.setColor(on ? ui.onStrong : ui.soft); c.drawCircle(on ? w - r : r, r, r * (on ? 0.76f : 0.58f), p);
        }
    }

    /** Bottom bar. Tap a name, or swipe along the bar, to change tab. */
    static final class Nav extends View {
        interface Pick { void tab(int n); }
        private final String[] names; private final Ui ui; private final Pick pick; private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring pos;
        private long last; private float downX, lastX; private boolean moved, held; int sel;
        Nav(Context c, Ui ui, String[] names, int sel, Pick pick) {
            super(c); this.ui = ui; this.names = names; this.sel = sel; this.pick = pick;
            d = getResources().getDisplayMetrics().density;
            pos = new Spring(sel, 1, 1); pos.tune(320, Prefs.damping(c));
            p.setTextAlign(Paint.Align.CENTER); p.setTextSize(15 * getResources().getDisplayMetrics().scaledDensity);
            p.setTypeface(Typeface.create("sans-serif-medium", 0));
            setContentDescription("Tabs: " + String.join(", ", names));
        }
        private void go(int n) {
            pos.target = n; last = 0; invalidate();
            if (n != sel) { sel = n; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); pick.tab(n); }
        }
        @Override protected void onDraw(Canvas c) {
            long now = android.os.SystemClock.uptimeMillis();
            boolean more = !held && pos.step(last == 0 ? 0.008f : (now - last) / 1000f); last = now;
            float w = getWidth() / (float) names.length, cy = getHeight() / 2f, h = 20 * d;
            float cx = w * (pos.x + 0.5f), half = Math.min(48 * d, w / 2 - 6 * d) + Math.min(16, Math.abs(pos.v) * 2) * d;
            p.setColor(ui.track); c.drawRoundRect(cx - half, cy - h, cx + half, cy + h, h, h, p);
            for (int i = 0; i < names.length; i++) {
                p.setColor(i == sel ? ui.text : ui.soft);
                c.drawText(names[i], w * (i + 0.5f), cy - (p.ascent() + p.descent()) / 2, p);
            }
            if (more) postInvalidateOnAnimation(); else last = 0;
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float w = getWidth() / (float) names.length;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: downX = lastX = e.getX(); moved = false; return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getX() - downX) > 10 * d) moved = held = true;
                    if (held) { pos.x = Math.max(-0.2f, Math.min(names.length - 0.8f, pos.x + (e.getX() - lastX) / w)); pos.v = 0; }
                    lastX = e.getX(); invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    held = false;
                    int n = moved ? sel + (Math.abs(e.getX() - downX) > 40 * d ? e.getX() > downX ? 1 : -1 : 0) : (int) (e.getX() / w);
                    go(Math.max(0, Math.min(names.length - 1, n))); return true;
                case MotionEvent.ACTION_CANCEL: held = false; go(sel); return true;
            }
            return true;
        }
    }
}
