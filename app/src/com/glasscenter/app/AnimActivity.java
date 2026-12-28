package com.glasscenter.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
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
        draft = null; stage = null; playing = false;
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

    private Timeline timeline;
    private Curve curve;
    private View sheet;
    private float scale = 1, rate = 1;
    private ScrollView options;
    private TextView keyLabel, how;
    private int scene;
    private float time;
    private boolean playing;
    private long last, holdUntil;

    /** Every frame moves on by one screen refresh at most, so a slow phone plays slower and skips nothing. */
    private final Runnable step = new Runnable() {
        @Override public void run() {
            if (!playing || stage == null) return;
            long now = SystemClock.uptimeMillis();
            if (now >= holdUntil) {
                if (time >= length()) { play(); return; } // round and round, until something is touched
                time = Math.min(length(), time + Math.min(1 / 60f, (now - last) / 1000f) * rate);
                show();
                if (time >= length()) holdUntil = now + 700;
            }
            last = now;
            stage.postOnAnimation(this);
        }
    };
    /** Seconds the whole animation takes. */
    private float length() { return draft.ease == Anim.SPRING ? 1.2f : draft.total(); }
    private void play() {
        if (stage == null) return;
        time = 0; playing = true; last = SystemClock.uptimeMillis();
        holdUntil = last + (draft.closing ? 500 : 300); // a closing is seen at rest first
        show();
        stage.removeCallbacks(step); stage.postOnAnimation(step);
    }
    /** Draws everything as it is at this moment. */
    private void show() {
        if (stage == null) return;
        stage.invalidate(); timeline.invalidate(); label();
    }
    private void seek(float t) { playing = false; time = Math.max(0, Math.min(length(), t)); show(); }

    private void showEditor(Anim from, int index) {
        draft = from; at = index; // list is read afresh after leaving, so changing this one in place is safe
        time = 0; selected = -1; playing = false;
        WindowMetrics m = getSystemService(WindowManager.class).getMaximumWindowMetrics();
        int w = m.getBounds().width(), h = m.getBounds().height();
        Panel.capsule.setEmpty(); Panel.camera(m.getWindowInsets());

        LinearLayout r = root();
        r.setPadding(dp(8), dp(4), dp(8), dp(4));
        FrameLayout area = new FrameLayout(this);
        phone = new FrameLayout(this);
        phone.setBackground(round(0xFF15161A, 32)); // plain: only the movement is looked at here
        stage = new Stage(this, m);
        phone.addView(stage, new FrameLayout.LayoutParams(w, h));
        phone.setPivotX(0); phone.setPivotY(0);
        area.addView(phone, new FrameLayout.LayoutParams(w, h));
        area.addOnLayoutChangeListener((v, a, b, c, d2, e, f, g, i) -> {
            if (c - a == g - e && d2 - b == i - f) return;
            scale = Math.min((c - a) / (float) w, (d2 - b) / (float) h);
            v.post(() -> {
                phone.setScaleX(scale); phone.setScaleY(scale);
                phone.setTranslationX((v.getWidth() - w * scale) / 2); phone.setTranslationY((v.getHeight() - h * scale) / 2);
                stage.invalidate();
            });
        });
        r.addView(area, new LinearLayout.LayoutParams(-1, 0, 1));

        name = new EditText(this); name.setText(draft.name); name.setSingleLine(); name.setTextColor(ui.text); name.setTextSize(17);
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        sheet = panel;
        TextView tweak = small("Tweak", null), times = small("Timeline", null);
        panel.addView(row(tweak, times), space(6));
        options = new ScrollView(this);
        options.addView(options());
        panel.addView(options, new LinearLayout.LayoutParams(-1, (int) (h * 0.30f)));
        LinearLayout keysPage = new LinearLayout(this); keysPage.setOrientation(LinearLayout.VERTICAL);
        panel.addView(keysPage, new LinearLayout.LayoutParams(-1, (int) (h * 0.30f)));
        java.util.function.Consumer<Boolean> tab = timed -> {
            options.setVisibility(timed ? View.GONE : View.VISIBLE); keysPage.setVisibility(timed ? View.VISIBLE : View.GONE);
            tweak.setBackground(round(timed ? ui.track : ui.strong, 14)); tweak.setTextColor(timed ? ui.text : ui.onStrong);
            times.setBackground(round(timed ? ui.strong : ui.track, 14)); times.setTextColor(timed ? ui.onStrong : ui.text);
        };
        tweak.setOnClickListener(v -> tab.accept(false)); times.setOnClickListener(v -> tab.accept(true));
        tab.accept(false);

        keyLabel = text("", 13, ui.soft); keyLabel.setGravity(Gravity.CENTER); keyLabel.setPadding(0, dp(4), 0, dp(4));
        keysPage.addView(keyLabel);
        timeline = new Timeline(this);
        keysPage.addView(timeline, new LinearLayout.LayoutParams(-1, 0, 1));
        keysPage.addView(row(small("+ Key", v -> addKey()), small("Delete", v -> deleteKey()), small("\u2039 10 ms", v -> nudge(-10, 0)), small("10 ms \u203a", v -> nudge(10, 0))), space(6));
        TextView glide = small(draft.smooth ? "Smooth" : "Sharp", null);
        glide.setOnClickListener(v -> { draft.smooth = !draft.smooth; glide.setText(draft.smooth ? "Smooth" : "Sharp"); show(); });
        keysPage.addView(row(small("\u2212 1%", v -> nudge(0, -0.01f)), small("+ 1%", v -> nudge(0, 0.01f)), glide), space(6));

        TextView slow = small(speedName(), null);
        slow.setOnClickListener(v -> { rate = rate == 1 ? 0.5f : rate == 0.5f ? 0.25f : 1; slow.setText(speedName()); play(); });
        TextView big = small("Bigger", null);
        big.setOnClickListener(v -> {
            boolean hide = options.getVisibility() == View.VISIBLE || keysPage.getVisibility() == View.VISIBLE;
            if (hide) { options.setVisibility(View.GONE); keysPage.setVisibility(View.GONE); } else tab.accept(false);
            big.setText(hide ? "Options" : "Bigger");
        });
        TextView save = small("Save", v -> {
            String n = name.getText().toString().trim();
            if (!n.isEmpty()) draft.name = n;
            if (at < 0) { list.add(draft); at = list.size() - 1; } else list.set(at, draft);
            Anim.save(this, list);
            Anim.choose(this, (asCards ? 2 : 0) + (draft.closing ? 1 : 0), at + 1); // used at once, where it was previewed
            showList();
        });
        save.setTextColor(ui.onStrong); save.setBackground(round(ui.strong, 14));
        panel.addView(row(small("Cancel", v -> showList()), big, slow, small("Play", v -> play()), save), space(6));
        r.addView(panel);
        setContentView(r);
        stage.post(this::play);
        Toast.makeText(this, draft.closing ? "Draw on the phone to where it should go" : "Draw on the phone from where it should come", Toast.LENGTH_LONG).show();
    }
    private String speedName() { return rate == 1 ? "1\u00d7" : rate == 0.5f ? "\u00bd\u00d7" : "\u00bc\u00d7"; }
    private FrameLayout phone;
    private EditText name;

    private View options() {
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        col.addView(name);
        col.addView(cycle(() -> asCards ? "Preview: notifications" : "Preview: controls", () -> asCards = !asCards), space(4));
        how = button("Easing: " + Anim.EASES[draft.ease], false, null);
        col.addView(how, space(8));
        LinearLayout timing = new LinearLayout(this); timing.setOrientation(LinearLayout.VERTICAL);
        col.addView(timing);
        curve = new Curve(this, how);
        timing.addView(curve, -1, dp(170));
        slider(timing, "Time", 100, 2000, draft.ms, " ms", v -> draft.ms = v);
        Runnable fit = () -> {
            how.setText("Easing: " + Anim.EASES[draft.ease]);
            timing.setVisibility(draft.ease == Anim.SPRING ? View.GONE : View.VISIBLE);
            curve.setVisibility(draft.ease == Anim.KEYS ? View.GONE : View.VISIBLE);
        };
        easingChanged = fit; fit.run();
        how.setOnClickListener(v -> {
            draft.ease = draft.ease + 1 < Anim.EASES.length ? draft.ease + 1 : draft.closing ? 1 : Anim.SPRING;
            selected = -1; fit.run(); play();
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
        return col;
    }
    private Runnable easingChanged;

    // ---- keyframes ----

    private int selected = -1;
    private int keys() { return draft.keys.length / 2; }
    /** Turns whatever easing there is into keyframes that move the same way, so they can be edited. */
    private void useKeys() {
        if (draft.ease == Anim.KEYS) return;
        float[] k = new float[6];
        for (int i = 0; i < 3; i++) { float t = 0.25f * (i + 1); k[2 * i] = t; k[2 * i + 1] = draft.ease == Anim.SPRING ? 1 - (1 - t) * (1 - t) : draft.ease(t); }
        draft.keys = k; draft.ease = Anim.KEYS; selected = -1;
        easingChanged.run();
    }
    private void addKey() {
        useKeys();
        float t = Math.max(0.02f, Math.min(0.98f, time / draft.seconds()));
        if (time <= 0 || time >= draft.seconds()) t = 0.5f;
        float[] k = draft.keys;
        int i = 0;
        while (i < keys() && k[2 * i] < t) i++;
        if (i < keys() && k[2 * i] - t < 0.01f || i > 0 && t - k[2 * i - 2] < 0.01f) { selected = i < keys() && k[2 * i] - t < 0.01f ? i : i - 1; show(); return; }
        float p = draft.ease(t);
        float[] n = new float[k.length + 2];
        System.arraycopy(k, 0, n, 0, 2 * i); n[2 * i] = t; n[2 * i + 1] = p; System.arraycopy(k, 2 * i, n, 2 * i + 2, k.length - 2 * i);
        draft.keys = n; selected = i;
        seek(t * draft.seconds());
    }
    private void deleteKey() {
        if (draft.ease != Anim.KEYS || selected < 0 || selected >= keys()) return;
        float[] k = draft.keys, n = new float[k.length - 2];
        System.arraycopy(k, 0, n, 0, 2 * selected); System.arraycopy(k, 2 * selected + 2, n, 2 * selected, n.length - 2 * selected);
        draft.keys = n; selected = -1; show();
    }
    /** Moves the chosen keyframe, staying between its neighbours. */
    private void place(float t, float p) {
        float[] k = draft.keys;
        float low = selected == 0 ? 0.005f : k[2 * selected - 2] + 0.005f, high = selected == keys() - 1 ? 0.995f : k[2 * selected + 2] - 0.005f;
        k[2 * selected] = Math.max(low, Math.min(high, t));
        k[2 * selected + 1] = Math.max(-0.25f, Math.min(1.25f, p));
        seek(k[2 * selected] * draft.seconds());
    }
    private void nudge(int ms, float progress) {
        if (draft.ease != Anim.KEYS || selected < 0 || selected >= keys()) { if (ms != 0) seek(time + ms / 1000f); return; }
        place(draft.keys[2 * selected] + ms / (float) draft.ms, draft.keys[2 * selected + 1] + progress);
    }
    private void label() {
        String at = Math.round(time * 1000) + " of " + Math.round(length() * 1000) + " ms";
        if (draft.ease == Anim.KEYS && selected >= 0 && selected < keys())
            at = "Keyframe " + (selected + 1) + ": " + Math.round(draft.keys[2 * selected] * draft.ms) + " ms, " + Math.round(draft.keys[2 * selected + 1] * 100) + "% of the way";
        if (!at.contentEquals(keyLabel.getText())) keyLabel.setText(at);
    }

    /** Time runs right, progress up. Drag a diamond to retime it, or drag anywhere else to scrub. */
    private final class Timeline extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private boolean onKey;

        Timeline(Context c) { super(c); setContentDescription("Timeline"); }
        private float left() { return dp(14); }
        private float wide() { return getWidth() - dp(28); }
        private float x(float seconds) { return left() + wide() * seconds / length(); }
        private float y(float progress) { return getHeight() * (1.25f - progress) / 1.5f; }

        @Override protected void onDraw(Canvas c) {
            p.setStyle(Paint.Style.FILL); p.setColor(ui.group); c.drawRoundRect(0, 0, getWidth(), getHeight(), dp(16), dp(16), p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1)); p.setColor(ui.track);
            c.drawLine(left(), y(0), left() + wide(), y(0), p); c.drawLine(left(), y(1), left() + wide(), y(1), p);
            for (float t = 0.1f; t < length(); t += 0.1f) c.drawLine(x(t), getHeight() - dp(8), x(t), getHeight(), p);
            if (draft.ease != Anim.SPRING) {
                path.rewind();
                for (int i = 0; i <= 120; i++) {
                    float t = i / 120f, px = x(t * draft.seconds()), py = y(draft.ease(t));
                    if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
                }
                p.setStrokeWidth(dp(3)); p.setColor(0xFF0A84FF); c.drawPath(path, p);
            }
            p.setStyle(Paint.Style.FILL);
            if (draft.ease == Anim.KEYS) for (int i = 0; i < keys(); i++) {
                float px = x(draft.keys[2 * i] * draft.seconds()), py = y(draft.keys[2 * i + 1]), z = dp(i == selected ? 9 : 7);
                path.rewind(); path.moveTo(px, py - z); path.lineTo(px + z, py); path.lineTo(px, py + z); path.lineTo(px - z, py); path.close();
                p.setColor(i == selected ? 0xFFFF9F0A : ui.strong); c.drawPath(path, p);
            }
            p.setColor(0xFFFF453A); c.drawRect(x(time) - dp(1), 0, x(time) + dp(1), getHeight(), p);
            c.drawCircle(x(time), dp(6), dp(5), p);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float ex = e.getX(), ey = e.getY();
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                onKey = false;
                if (draft.ease == Anim.KEYS) {
                    double best = dp(24);
                    for (int i = 0; i < keys(); i++) {
                        double d2 = Math.hypot(ex - x(draft.keys[2 * i] * draft.seconds()), ey - y(draft.keys[2 * i + 1]));
                        if (d2 < best) { best = d2; selected = i; onKey = true; }
                    }
                }
                if (onKey) { seek(draft.keys[2 * selected] * draft.seconds()); return true; }
                selected = -1;
            }
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                if (onKey) place((ex - left()) / wide() * length() / draft.seconds(), 1.25f - ey / getHeight() * 1.5f);
                else seek((ex - left()) / wide() * length());
            }
            return true;
        }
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
            @Override public void onStopTrackingTouch(SeekBar b) { play(); }
        });
        col.addView(s, -1, dp(40));
    }
    private View cycle(Words words, Runnable next) {
        TextView b = button(words.get(), false, null);
        b.setOnClickListener(v -> { next.run(); b.setText(words.get()); play(); });
        return b;
    }

    /**
     * The whole screen, shrunk: plain shapes where your controls or the cards will be, the camera cutout where it
     * really is, the path, and the finger drawing a new one. No glass, so it is light enough to run smoothly.
     */
    private final class Stage extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path(), cutout = new Path();
        private final RectF hole = new RectF();
        private final List<float[]> drawn = new ArrayList<>();
        private final float[] ref = new float[3], pose = new float[5];
        private final List<float[]> shapes;
        private final Spring[] go, grow;
        private float sprungTo;
        private final int top;
        private boolean drawing;
        /** Sizes on screen, undone for the shrunk phone. */
        private float px(float v) { return dp(v) / scale; }

        Stage(Context c, WindowMetrics m) {
            super(c);
            shapes = ControlPanel.shapes(c);
            go = new Spring[Math.max(4, shapes.size())]; grow = new Spring[go.length];
            for (int i = 0; i < go.length; i++) { go[i] = new Spring(0, 1, 1); grow[i] = new Spring(0, 1, 1); }
            top = m.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
            DisplayCutout d = m.getWindowInsets().getDisplayCutout();
            if (d != null) {
                Path exact = Build.VERSION.SDK_INT >= 31 ? d.getCutoutPath() : null;
                if (exact != null) cutout.set(exact);
                else for (Rect r : d.getBoundingRects()) cutout.addRoundRect(new RectF(r), r.width() / 2f, r.width() / 2f, Path.Direction.CW);
                hole.set(d.getBoundingRectTop());
            }
        }
        /** Where paths are measured from, and the pixels in one of their units. */
        private void reference() {
            if (asCards) { ref[0] = getWidth() / 2f; ref[1] = getHeight() / 2f; ref[2] = getWidth() / 494f; }
            else ControlPanel.reference(getContext(), getWidth(), getHeight(), top, ref);
        }
        @Override protected void onDraw(Canvas c) {
            reference();
            tiles(c);
            p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            line.rewind();
            if (drawing) for (int i = 0; i < drawn.size(); i++) { float[] q = drawn.get(i); if (i == 0) line.moveTo(q[0], q[1]); else line.lineTo(q[0], q[1]); }
            else for (int i = 0; i < draft.path.length; i += 2) {
                float x = ref[0] + draft.path[i] * ref[2], y = ref[1] + draft.path[i + 1] * ref[2];
                if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
            }
            p.setStrokeWidth(px(3)); p.setColor(0xFF0A84FF); c.drawPath(line, p);
            p.setStrokeWidth(px(2)); p.setColor(0xFFFFFFFF); c.drawCircle(ref[0], ref[1], px(10), p);
            if (!drawing) { p.setStyle(Paint.Style.FILL); p.setColor(0xFF0A84FF); c.drawCircle(ref[0] + draft.path[0] * ref[2], ref[1] + draft.path[1] * ref[2], px(8), p); }
            p.setStyle(Paint.Style.FILL); p.setColor(0xFF000000); c.drawPath(cutout, p);
        }
        /** Four cards or your first page of controls, as they are at this moment of the animation. */
        private void tiles(Canvas c) {
            // in the panel's own units: where its corner is on screen, and the point things are turned and gathered about
            float k = ref[2], ox = asCards ? 0 : ref[0] - 242 * k, oy = asCards ? 0 : ref[1] - 446.8f * k;
            float midX = asCards ? 247 : 242, midY = asCards ? getHeight() / k / 2 : 446.8f;
            float speed = Prefs.speed(getContext()), bounce = Prefs.damping(getContext());
            boolean timed = draft.ease != Anim.SPRING;
            int count = asCards ? 4 : shapes.size();
            if (draft.closing && playing && time >= length()) return; // the real panel is gone by now
            if (!timed) { // springs can't be jumped to: they are run on from where they are, or again from the start
                if (time <= 0 || time < sprungTo) { sprungTo = 0; for (int i = 0; i < count; i++) { go[i].snap(0); grow[i].snap(0); } }
                for (; sprungTo + 1 / 120f <= time; sprungTo += 1 / 120f) for (int i = 0; i < count; i++) {
                    float far = far(i);
                    go[i].tune(Math.max(60, 330 - 9 * far) * speed, 0.35f + 0.65f * bounce);
                    grow[i].tune(Math.max(50, 270 - 7 * far) * speed, 0.22f + 0.65f * bounce);
                    go[i].target = grow[i].target = sprungTo * 1000 >= 15 * far / speed ? 1 : 0;
                    go[i].step(1 / 120f); grow[i].step(1 / 120f);
                }
            }
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i < count; i++) {
                float q = timed ? draft.at(time, far(i)) : go[i].x, big = timed ? q : grow[i].x;
                float[] s = asCards ? null : shapes.get(i);
                float wide = asCards ? 440 : s[2], tall = asCards ? 97 : s[3];
                float hx = asCards ? 247 : s[0] + wide / 2, hy = asCards ? midY - 165 + i * 110 : s[1] + tall / 2;
                if (drawing) { pose[0] = pose[1] = pose[3] = 0; pose[2] = 1; pose[4] = 0.25f; }
                else draft.pose(q, big, hx, hy, midX, midY, pose);
                float x = ox + (hx + pose[0]) * k, y = oy + (hy + pose[1]) * k;
                float halfW = wide / 2 * pose[2] * k, halfH = tall / 2 * pose[2] * k, corner = Math.min(48.5f * pose[2] * k, Math.min(halfW, halfH));
                c.save(); c.rotate(pose[3], x, y);
                p.setColor(0xFF8E9399); p.setAlpha((int) (200 * Math.max(0, Math.min(1, pose[4]))));
                c.drawRoundRect(x - halfW, y - halfH, x + halfW, y + halfH, corner, corner, p);
                c.restore();
            }
            p.setAlpha(255);
        }
        /** How late this one starts, from where it sits. */
        private float far(int i) {
            if (asCards) return draft.delay(i * 1.1f + 1, i, 0, 4, 1);
            float[] s = shapes.get(i);
            return draft.delay(s[4], (int) s[5], (int) s[6], (int) s[7], (int) s[8]);
        }
        /** Close to the top edge or the camera means exactly there. */
        private float[] snapped(float x, float y) {
            if (!hole.isEmpty() && Math.hypot(x - hole.centerX(), y - hole.centerY()) < px(20)) return new float[]{hole.centerX(), hole.centerY()};
            return new float[]{x, y < px(12) ? 0 : y};
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true); playing = false; drawing = true; drawn.clear(); drawn.add(snapped(e.getX(), e.getY()));
                    time = draft.closing ? 0 : length(); show(); // everything at rest while drawing
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!drawing) return true;
                    float[] q = drawn.get(drawn.size() - 1);
                    if (Math.hypot(e.getX() - q[0], e.getY() - q[1]) > px(4)) drawn.add(new float[]{e.getX(), e.getY()});
                    break;
                case MotionEvent.ACTION_UP:
                    if (!drawing) return true;
                    drawing = false;
                    finishPath(snapped(e.getX(), e.getY()));
                    break;
                case MotionEvent.ACTION_CANCEL:
                    drawing = false; play();
                    break;
            }
            invalidate();
            return true;
        }
        /** The far end is where the finger started (opening) or lifted (closing); the other end is where things belong. */
        private void finishPath(float[] up) {
            drawn.add(up);
            float length = 0;
            for (int i = 1; i < drawn.size(); i++) length += (float) Math.hypot(drawn.get(i)[0] - drawn.get(i - 1)[0], drawn.get(i)[1] - drawn.get(i - 1)[1]);
            if (length < px(12)) { play(); return; } // a tap keeps the path there was
            reference();
            // a closing is drawn outwards; turned round, it is stored like an opening
            if (draft.closing) java.util.Collections.reverse(drawn);
            int n = Math.min(120, drawn.size());
            float[] path = new float[n * 2 + 2];
            for (int i = 0; i < n; i++) {
                float[] q = drawn.get(Math.round(i * (drawn.size() - 1) / (float) (n - 1)));
                path[2 * i] = (q[0] - ref[0]) / ref[2]; path[2 * i + 1] = (q[1] - ref[1]) / ref[2];
            }
            draft.path = path; // the last pair stays 0, 0
            play();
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
            } else { held = -1; play(); }
            return true;
        }
    }

    private TextView small(String s, View.OnClickListener l) {
        TextView t = button(s, false, l); t.setTextSize(13); t.setMinHeight(dp(40)); t.setPadding(0, 0, 0, 0); t.setBackground(round(ui.track, 14));
        return t;
    }
    private LinearLayout row(View... v) {
        LinearLayout r = new LinearLayout(this);
        for (int i = 0; i < v.length; i++) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1); if (i > 0) p.leftMargin = dp(6); r.addView(v[i], p); }
        return r;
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
