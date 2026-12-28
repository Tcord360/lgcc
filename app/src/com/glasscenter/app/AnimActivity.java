package com.glasscenter.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** Which animation is used where, and the ones made here by hand. The built-in ones stay. */
public class AnimActivity extends Activity {
    private Ui ui;
    private float d;
    private List<Anim> list;
    /** The one being made, or null while the list shows. at is its place in the list, -1 for a new one. */
    private Anim draft;
    private int at;
    private Stage stage;
    private boolean asCards;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        ui = new Ui(this);
        showList();
    }
    @Override public void onBackPressed() { if (draft != null) showList(); else super.onBackPressed(); }

    private LinearLayout root() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL); r.setBackgroundColor(ui.bg); r.setFitsSystemWindows(true);
        if (!ui.night) r.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        return r;
    }

    // ---- the list ----

    private void showList() {
        draft = null; stage = null;
        list = Anim.all(this);
        LinearLayout r = root();
        TextView h = text("Animations", 24, ui.text); h.setPadding(dp(4), dp(20), 0, dp(16)); r.addView(h);
        ScrollView s = new ScrollView(this);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        s.addView(col);
        r.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        for (int i = 0; i < Anim.SLOTS.length; i++) slot(col, i);
        TextView mine = text("Your animations", 14, ui.soft); mine.setPadding(dp(4), dp(20), 0, 0); col.addView(mine);
        for (int i = 0; i < list.size(); i++) made(col, i);
        col.addView(button("New opening animation", true, v -> fresh(false)), space(12));
        col.addView(button("New closing animation", true, v -> fresh(true)), space(8));
        col.addView(button("Try the controls", false, v -> tryIt(true)), space(16));
        col.addView(button("Try the notifications", false, v -> tryIt(false)), space(8));
        setContentView(r);
    }
    private void tryIt(boolean controls) {
        if (CoreService.self != null) CoreService.self.open(controls);
        else Toast.makeText(this, "Turn on Accessibility in Setup first", Toast.LENGTH_SHORT).show();
    }
    private void fresh(boolean closing) {
        Anim n = new Anim("My animation " + (list.size() + 1));
        n.closing = closing;
        if (closing) n.ease = 2;
        showEditor(n, -1);
    }
    /** One place an animation is used; tapping it picks another. */
    private void slot(LinearLayout col, int slot) {
        List<Integer> can = new ArrayList<>();
        List<String> names = new ArrayList<>();
        can.add(0); names.add("Default");
        for (int i = 0; i < list.size(); i++) if (list.get(i).closing == (slot % 2 == 1)) { can.add(i + 1); names.add(list.get(i).name); }
        int now = Math.max(0, can.indexOf(Anim.chosen(this, slot)));
        LinearLayout box = card();
        box.addView(text(Anim.SLOT_NAMES[slot], 17, ui.text));
        box.addView(text(names.get(now), 14, ui.soft));
        box.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(Anim.SLOT_NAMES[slot])
            .setSingleChoiceItems(names.toArray(new String[0]), now, (q, w) -> { Anim.choose(this, slot, can.get(w)); q.dismiss(); showList(); }).show());
        col.addView(box, space(8));
    }
    private void made(LinearLayout col, int i) {
        Anim a = list.get(i);
        LinearLayout box = card();
        box.addView(text(a.name, 17, ui.text));
        box.addView(text(a.closing ? "Closing" : "Opening", 14, ui.soft));
        LinearLayout row = new LinearLayout(this); row.setPadding(0, dp(8), 0, 0);
        row.addView(button("Edit", false, v -> showEditor(a, i)), new LinearLayout.LayoutParams(0, dp(42), 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1); p.leftMargin = dp(8);
        row.addView(button("Delete", false, v -> new AlertDialog.Builder(this).setMessage("Delete " + a.name + "?")
            .setNegativeButton("Keep", null)
            .setPositiveButton("Delete", (q, w) -> { Anim.delete(this, list, i); showList(); }).show()), p);
        box.addView(row);
        col.addView(box, space(8));
    }
    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(ui.group, 20)); box.setPadding(dp(20), dp(14), dp(12), dp(12));
        return box;
    }

    // ---- the editor ----

    private void showEditor(Anim from, int index) {
        draft = from; at = index; // list is read afresh after leaving, so changing this one in place is safe
        LinearLayout r = root();
        EditText name = new EditText(this); name.setText(draft.name); name.setSingleLine(); name.setTextColor(ui.text); name.setTextSize(19);
        r.addView(name);
        r.addView(text(draft.closing ? "Draw with your finger: start on the white square, and finish where it should go."
            : "Draw with your finger: start where it should come from, and finish on the white square.", 14, ui.soft));
        stage = new Stage(this);
        r.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1.2f));

        ScrollView s = new ScrollView(this);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        s.addView(col);
        r.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        col.addView(cycle(() -> asCards ? "Preview: notifications" : "Preview: controls", () -> asCards = !asCards), space(4));
        TextView how = button("Easing: " + Anim.EASES[draft.ease], false, null);
        col.addView(how, space(8));
        LinearLayout timing = new LinearLayout(this); timing.setOrientation(LinearLayout.VERTICAL);
        col.addView(timing);
        Curve curve = new Curve(this, how);
        timing.addView(curve, -1, dp(190));
        slider(timing, "Time", 100, 1200, draft.ms, " ms", v -> draft.ms = v);
        timing.setVisibility(draft.ease == Anim.SPRING ? View.GONE : View.VISIBLE);
        how.setOnClickListener(v -> {
            draft.ease = draft.ease + 1 < Anim.EASES.length ? draft.ease + 1 : draft.closing ? 1 : Anim.SPRING;
            how.setText("Easing: " + Anim.EASES[draft.ease]);
            timing.setVisibility(draft.ease == Anim.SPRING ? View.GONE : View.VISIBLE);
            curve.invalidate(); stage.play();
        });
        String far = draft.closing ? "End " : "Start ";
        slider(col, far + "size", 5, 200, Math.round(draft.size * 100), "%", v -> draft.size = v / 100f);
        slider(col, far + "turn", -360, 360, Math.round(draft.turn), "\u00b0", v -> draft.turn = v);
        slider(col, far + "opacity", 0, 100, Math.round(draft.fade * 100), "%", v -> draft.fade = v / 100f);
        slider(col, "One after another", 0, 200, Math.round(draft.stagger * 100), "%", v -> draft.stagger = v / 100f);
        col.addView(cycle(() -> "Order: " + Anim.ORDERS[Math.max(0, Math.min(Anim.ORDERS.length - 1, draft.order))],
            () -> draft.order = (draft.order + 1) % Anim.ORDERS.length), space(4));
        col.addView(cycle(() -> draft.oneSpot ? draft.closing ? "Everything ends at one spot" : "Everything starts at one spot" : "Everything moves the same way",
            () -> draft.oneSpot = !draft.oneSpot), space(8));
        // the app's own feel, shared with everything else that moves
        slider(col, "Bounce", 0, 100, Prefs.raw(this, "bounce"), "%", v -> Prefs.of(this).edit().putInt("bounce", v).apply());
        slider(col, "Speed", 0, 100, Prefs.raw(this, "speed"), "%", v -> Prefs.of(this).edit().putInt("speed", v).apply());

        LinearLayout row = new LinearLayout(this); row.setPadding(0, dp(8), 0, 0);
        row.addView(button("Cancel", false, v -> showList()), new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1); p.leftMargin = dp(8);
        row.addView(button("Play", false, v -> stage.play()), p);
        LinearLayout.LayoutParams q = new LinearLayout.LayoutParams(0, dp(48), 1); q.leftMargin = dp(8);
        row.addView(button("Save", true, v -> {
            String n = name.getText().toString().trim();
            if (!n.isEmpty()) draft.name = n;
            if (at < 0) { list.add(draft); at = list.size() - 1; } else list.set(at, draft);
            Anim.save(this, list);
            Anim.choose(this, (asCards ? 2 : 0) + (draft.closing ? 1 : 0), at + 1); // used at once, where it was previewed
            showList();
        }), q);
        r.addView(row);
        setContentView(r);
        stage.play();
    }

    private interface Set { void set(int v); }
    private interface Words { String get(); }
    private void slider(LinearLayout col, String name, int min, int max, int now, String unit, Set set) {
        TextView t = text(name + "  " + now + unit, 14, ui.text); t.setPadding(dp(4), dp(8), 0, 0);
        col.addView(t);
        Ui.Slider s = new Ui.Slider(this, ui); s.setMax(max); s.setMin(min); s.setProgress(now); s.setContentDescription(name);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) { if (user) { set.set(v); t.setText(name + "  " + v + unit); } }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { stage.play(); }
        });
        col.addView(s, -1, dp(40));
    }
    private View cycle(Words words, Runnable next) {
        TextView b = button(words.get(), false, null);
        b.setOnClickListener(v -> { next.run(); b.setText(words.get()); stage.play(); });
        return b;
    }

    /** A small control center to draw on and to watch. */
    private final class Stage extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Spring[] go = new Spring[20], grow = new Spring[20];
        private final float[] pose = new float[5];
        private final List<float[]> drawn = new ArrayList<>();
        private final Path line = new Path();
        private long started, last;
        private boolean drawing;

        Stage(Context c) {
            super(c);
            for (int i = 0; i < go.length; i++) { go[i] = new Spring(0, 1, 1); grow[i] = new Spring(0, 1, 1); }
        }
        void play() {
            for (int i = 0; i < go.length; i++) { go[i].snap(0); grow[i].snap(0); }
            started = SystemClock.uptimeMillis() + 250; last = 0;
            invalidate();
        }
        /** Cards or the grid of controls. */
        private int count() { return asCards ? 4 : 20; }
        /** Layout units to pixels; the grid is shrunk so there is room around it to draw in. */
        private float unit() { return Math.min(getWidth() / 620f, getHeight() / 700f); }
        private static final float PITCH = 120, CELL = 97;
        private float homeX(int col) { return 242 + (col - 1.5f) * PITCH; }
        private float homeY(int row) { return 290 + (row - 2) * PITCH; }

        @Override protected void onDraw(Canvas c) {
            float k = unit(), ox = getWidth() / 2f - 242 * k, oy = getHeight() / 2f - 290 * k;
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF15161A);
            c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(24), dp(24), p);
            c.save(); c.clipRect(0, 0, getWidth(), getHeight());
            long now = SystemClock.uptimeMillis();
            float dt = last == 0 ? 0.008f : (now - last) / 1000f;
            last = now;
            float speed = Prefs.speed(getContext()), bounce = Prefs.damping(getContext());
            boolean more = false, timed = draft.ease != Anim.SPRING;
            // a closing is shown from rest: first everything where it belongs, then it leaves
            float time = (now - started - (draft.closing ? 350 : 0)) / 1000f;
            for (int i = 0; i < count(); i++) {
                int row = asCards ? i : i / 4, col = asCards ? 0 : i % 4;
                float far = asCards ? draft.delay(i * 1.1f + 1, i, 0, 4, 1) : draft.delay(row * 0.8f + (3 - col) * 0.9f, row, col, 1, 1);
                float q, big;
                if (timed) {
                    q = big = draft.at(time, far);
                    more |= time < draft.total();
                } else {
                    go[i].tune(Math.max(60, 330 - 9 * far) * speed, 0.35f + 0.65f * bounce);
                    grow[i].tune(Math.max(50, 270 - 7 * far) * speed, 0.22f + 0.65f * bounce);
                    boolean due = now - started >= 15 * far / speed;
                    go[i].target = grow[i].target = due ? 1 : 0;
                    more |= go[i].step(dt) | grow[i].step(dt) | !due;
                    q = go[i].x; big = grow[i].x;
                }
                float hx = asCards ? 242 : homeX(col), hy = asCards ? 130 + i * 110 : homeY(row);
                if (drawing) { pose[0] = pose[1] = pose[3] = 0; pose[2] = 1; pose[4] = 0.25f; }
                else draft.pose(q, big, hx, hy, 242, 290, pose);
                float x = ox + (hx + pose[0]) * k, y = oy + (hy + pose[1]) * k;
                float halfW = (asCards ? 440 : CELL) / 2 * pose[2] * k, halfH = CELL / 2 * pose[2] * k, corner = halfH * 0.7f;
                c.save(); c.rotate(pose[3], x, y);
                p.setColor(0xFF8E9399); p.setAlpha((int) (200 * Math.max(0, Math.min(1, pose[4]))));
                c.drawRoundRect(x - halfW, y - halfH, x + halfW, y + halfH, corner, corner, p);
                c.restore();
            }
            // the square to finish on
            float hx = ox + homeX(1) * k, hy = oy + homeY(2) * k, h = CELL / 2 * k;
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(0xFFFFFFFF);
            c.drawRoundRect(hx - h, hy - h, hx + h, hy + h, h * 0.7f, h * 0.7f, p);
            // the path, shown as it lies on that square
            line.rewind();
            if (drawing) for (int i = 0; i < drawn.size(); i++) { float[] q = drawn.get(i); if (i == 0) line.moveTo(q[0], q[1]); else line.lineTo(q[0], q[1]); }
            else for (int i = 0; i < draft.path.length; i += 2) {
                float x = hx + draft.path[i] * k, y = hy + draft.path[i + 1] * k;
                if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
            }
            p.setStrokeWidth(dp(3)); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(0xFF0A84FF);
            c.drawPath(line, p);
            p.setStyle(Paint.Style.FILL);
            if (!drawing) c.drawCircle(hx + draft.path[0] * k, hy + draft.path[1] * k, dp(6), p);
            c.restore();
            if (more && !drawing) postInvalidateOnAnimation();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    drawing = true; drawn.clear(); drawn.add(new float[]{e.getX(), e.getY()});
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!drawing) return true;
                    float[] was = drawn.get(drawn.size() - 1);
                    if (Math.hypot(e.getX() - was[0], e.getY() - was[1]) > dp(4)) drawn.add(new float[]{e.getX(), e.getY()});
                    break;
                case MotionEvent.ACTION_UP:
                    if (!drawing) return true;
                    drawing = false;
                    // a closing is drawn outwards; turned round, it is stored like an opening
                    if (draft.closing) java.util.Collections.reverse(drawn);
                    float[] end = drawn.get(drawn.size() - 1), first = drawn.get(0);
                    float k = unit(), length = 0;
                    for (int i = 1; i < drawn.size(); i++) length += (float) Math.hypot(drawn.get(i)[0] - drawn.get(i - 1)[0], drawn.get(i)[1] - drawn.get(i - 1)[1]);
                    // a tap draws nothing: it keeps the path there was
                    if (length > dp(12) && (Math.hypot(first[0] - end[0], first[1] - end[1]) > dp(4) || length > dp(60))) {
                        int n = Math.min(120, drawn.size());
                        float[] path = new float[n * 2];
                        for (int i = 0; i < n; i++) {
                            float[] q = drawn.get(Math.round(i * (drawn.size() - 1) / (float) (n - 1)));
                            path[2 * i] = (q[0] - end[0]) / k; path[2 * i + 1] = (q[1] - end[1]) / k;
                        }
                        draft.path = path;
                    }
                    play();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    drawing = false; play();
                    break;
            }
            invalidate();
            return true;
        }
    }

    /** The easing as a curve: time runs right, progress up. Dragging a dot makes it your own. */
    private final class Curve extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final TextView how;
        private int held = -1;

        Curve(Context c, TextView how) { super(c); this.how = how; setContentDescription("Easing curve"); }
        private float px(float x) { return dp(16) + x * (getWidth() - dp(32)); }
        /** Room above and below for curves that overshoot. */
        private float py(float y) { return getHeight() / 2f + (0.5f - y) * getHeight() * 0.45f; }

        @Override protected void onDraw(Canvas c) {
            float[] k = draft.shape();
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1)); p.setColor(ui.track);
            c.drawLine(px(0), py(0), px(1), py(0), p); c.drawLine(px(0), py(1), px(1), py(1), p);
            c.drawLine(px(0), py(0), px(k[0]), py(k[1]), p); c.drawLine(px(1), py(1), px(k[2]), py(k[3]), p);
            path.rewind(); path.moveTo(px(0), py(0)); path.cubicTo(px(k[0]), py(k[1]), px(k[2]), py(k[3]), px(1), py(1));
            p.setStrokeWidth(dp(3)); p.setColor(0xFF0A84FF); c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL); p.setColor(ui.strong);
            c.drawCircle(px(k[0]), py(k[1]), dp(9), p); c.drawCircle(px(k[2]), py(k[3]), dp(9), p);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                float[] k = draft.shape();
                double a = Math.hypot(x - px(k[0]), y - py(k[1])), b = Math.hypot(x - px(k[2]), y - py(k[3]));
                held = Math.min(a, b) > dp(36) ? -1 : a <= b ? 0 : 2;
                if (held >= 0) getParent().requestDisallowInterceptTouchEvent(true);
                return held >= 0;
            }
            if (held < 0) return false;
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (draft.ease != Anim.CUSTOM) { draft.curve = draft.shape().clone(); draft.ease = Anim.CUSTOM; how.setText("Easing: " + Anim.EASES[draft.ease]); }
                draft.curve[held] = Math.max(0, Math.min(1, (x - dp(16)) / (getWidth() - dp(32))));
                draft.curve[held + 1] = Math.max(-0.6f, Math.min(1.6f, 0.5f - (y - getHeight() / 2f) / (getHeight() * 0.45f)));
                invalidate();
            } else { held = -1; stage.play(); }
            return true;
        }
    }

    private TextView button(String s, boolean strong, View.OnClickListener l) {
        TextView t = text(s, 15, strong ? ui.onStrong : ui.text);
        t.setGravity(Gravity.CENTER); t.setMinHeight(dp(48)); t.setPadding(dp(12), 0, dp(12), 0);
        t.setBackground(round(strong ? ui.strong : ui.track, 16));
        if (l != null) t.setOnClickListener(l);
        return t;
    }
    private LinearLayout.LayoutParams space(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(top); return p; }
    private GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(r)); return g; }
    private TextView text(String s, int sp, int color) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color); return t; }
    private int dp(float v) { return Math.round(v * d); }
}
