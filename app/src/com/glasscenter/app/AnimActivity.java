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

/** The appearance animations: the built-in one, which stays, and the ones made here by hand. */
public class AnimActivity extends Activity {
    private Ui ui;
    private float d;
    private List<Anim> list;
    private int chosen;
    /** The one being made, or null while the list shows. at is its place in the list, -1 for a new one. */
    private Anim draft;
    private int at;
    private Stage stage;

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
        list = Anim.all(this); chosen = Anim.chosen(this);
        LinearLayout r = root();
        TextView h = text("Appearance animations", 24, ui.text); h.setPadding(dp(4), dp(20), 0, dp(16)); r.addView(h);
        ScrollView s = new ScrollView(this);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        s.addView(col);
        r.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        slot(col, 0, "Default");
        for (int i = 0; i < list.size(); i++) slot(col, i + 1, list.get(i).name);
        col.addView(button("New animation", true, v -> {
            Anim n = new Anim("My animation " + (list.size() + 1));
            showEditor(n, -1);
        }), space(12));
        col.addView(button("Try it in the control center", false, v -> {
            if (CoreService.self != null) CoreService.self.open(true);
            else Toast.makeText(this, "Turn on Accessibility in Setup first", Toast.LENGTH_SHORT).show();
        }), space(8));
        setContentView(r);
    }
    private void slot(LinearLayout col, int n, String name) {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(ui.group, 20)); box.setPadding(dp(20), dp(14), dp(12), dp(10));
        box.addView(text(name, 17, ui.text));
        box.addView(text(n == chosen ? "In use" : "Tap to use", 14, ui.soft));
        box.setOnClickListener(v -> { Anim.save(this, list, n); showList(); });
        if (n > 0) {
            LinearLayout row = new LinearLayout(this); row.setPadding(0, dp(8), 0, 0);
            row.addView(button("Edit", false, v -> showEditor(list.get(n - 1), n - 1)), new LinearLayout.LayoutParams(0, dp(42), 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1); p.leftMargin = dp(8);
            row.addView(button("Delete", false, v -> new AlertDialog.Builder(this).setMessage("Delete " + name + "?")
                .setNegativeButton("Keep", null)
                .setPositiveButton("Delete", (q, w) -> {
                    list.remove(n - 1);
                    Anim.save(this, list, chosen == n ? 0 : chosen > n ? chosen - 1 : chosen);
                    showList();
                }).show()), p);
            box.addView(row);
        } else box.addView(text("Built in. It can't be deleted.", 13, ui.soft));
        col.addView(box, space(8));
    }

    // ---- the editor ----

    private void showEditor(Anim from, int index) {
        draft = from; at = index; // list is read afresh after leaving, so changing this one in place is safe
        LinearLayout r = root();
        EditText name = new EditText(this); name.setText(draft.name); name.setSingleLine(); name.setTextColor(ui.text); name.setTextSize(19);
        r.addView(name);
        r.addView(text("Draw with your finger: start where a control should come from, and finish on the white square.", 14, ui.soft));
        stage = new Stage(this);
        r.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1.2f));

        ScrollView s = new ScrollView(this);
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        s.addView(col);
        r.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        slider(col, "Start size", 5, 200, Math.round(draft.size * 100), "%", v -> draft.size = v / 100f);
        slider(col, "Start turn", -360, 360, Math.round(draft.turn), "\u00b0", v -> draft.turn = v);
        slider(col, "Start opacity", 0, 100, Math.round(draft.fade * 100), "%", v -> draft.fade = v / 100f);
        slider(col, "One after another", 0, 200, Math.round(draft.stagger * 100), "%", v -> draft.stagger = v / 100f);
        col.addView(cycle(() -> "Order: " + Anim.ORDERS[Math.max(0, Math.min(Anim.ORDERS.length - 1, draft.order))],
            () -> draft.order = (draft.order + 1) % Anim.ORDERS.length), space(4));
        col.addView(cycle(() -> draft.oneSpot ? "All controls start at one spot" : "Each control moves the same way",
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
            Anim.save(this, list, at + 1); // what was just made is used at once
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
            boolean more = false;
            for (int i = 0; i < go.length; i++) {
                int row = i / 4, col = i % 4;
                float far = draft.delay(row * 0.8f + (3 - col) * 0.9f, row, col, 1, 1);
                go[i].tune(Math.max(60, 330 - 9 * far) * speed, 0.35f + 0.65f * bounce);
                grow[i].tune(Math.max(50, 270 - 7 * far) * speed, 0.22f + 0.65f * bounce);
                boolean due = now - started >= 15 * far / speed;
                go[i].target = grow[i].target = due ? 1 : 0;
                more |= go[i].step(dt) | grow[i].step(dt) | !due;
                if (drawing) { pose[0] = pose[1] = pose[3] = 0; pose[2] = 1; pose[4] = 0.25f; }
                else draft.pose(go[i].x, grow[i].x, homeX(col), homeY(row), 242, 290, pose);
                float x = ox + (homeX(col) + pose[0]) * k, y = oy + (homeY(row) + pose[1]) * k, half = CELL / 2 * pose[2] * k;
                c.save(); c.rotate(pose[3], x, y);
                p.setColor(0xFF8E9399); p.setAlpha((int) (200 * Math.max(0, Math.min(1, pose[4]))));
                c.drawRoundRect(x - half, y - half, x + half, y + half, half * 0.7f, half * 0.7f, p);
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
