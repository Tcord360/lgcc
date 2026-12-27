package com.glasscenter.app;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;

/** The searchable list of everything that can be in the control center. */
public class AddActivity extends Activity {
    private static final class Row { String title, head; int own = -1; Ext.Item item; Bitmap icon; boolean first, last; String find = ""; }

    private Ui ui; private float d;
    private ControlPanel panel; // never shown; it keeps the layout
    private final List<Row> all = new ArrayList<>(), shown = new ArrayList<>();
    private final List<Row> own = new ArrayList<>(), offers = new ArrayList<>(), apps = new ArrayList<>();
    private final ExecutorService work = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private EditText search; private ListView list; private TextView empty;
    private boolean back, left, loaded; private int page;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this); d = getResources().getDisplayMetrics().density;
        back = getIntent().getBooleanExtra("back", false); page = getIntent().getIntExtra("page", 0);
        panel = new ControlPanel(this, new Sys(this), true);

        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ui.bg); root.setFitsSystemWindows(true);
        if (!ui.night) root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(24), dp(20), dp(16), dp(12));
        TextView title = text("Add a control", 26, ui.text, false); top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView done = text("Done", 16, ui.onStrong, true); done.setGravity(Gravity.CENTER); done.setPadding(dp(20), dp(10), dp(20), dp(10));
        done.setBackground(new RippleDrawable(ColorStateList.valueOf(ui.soft), round(ui.strong, 22), null)); done.setOnClickListener(v -> finish()); top.addView(done);
        root.addView(top);

        search = new EditText(this); search.setHint("Search controls and apps"); search.setHintTextColor(ui.soft); search.setTextColor(ui.text); search.setTextSize(17);
        search.setSingleLine(true); search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(round(ui.group, 28)); search.setPadding(dp(52), 0, dp(20), 0);
        FrameLayout box = new FrameLayout(this); box.addView(search, -1, dp(56));
        Chip glass = new Chip(this); glass.bare = true; glass.icon = Panel.art(this, R.drawable.ic_search); glass.tint = ui.soft; box.addView(glass, new FrameLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2); bp.setMargins(dp(16), 0, dp(16), dp(8)); root.addView(box, bp);

        list = new ListView(this); list.setDivider(null); list.setSelector(new android.graphics.drawable.ColorDrawable(0)); list.setVerticalScrollBarEnabled(false); list.setClipToPadding(false); list.setPadding(dp(16), 0, dp(16), dp(24));
        list.setAdapter(rows);
        empty = text("Nothing found", 16, ui.soft, false); empty.setGravity(Gravity.CENTER); empty.setPadding(0, dp(48), 0, 0);
        FrameLayout body = new FrameLayout(this); body.addView(list); body.addView(empty, -1, -2);
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { filter(); list.setSelection(0); }
            @Override public void afterTextChanged(Editable e) { }
        });
        if (back) { search.requestFocus(); getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); }

        for (ControlPanel.Tile t : panel.tiles()) if (t.id < Ext.BASE) { Row r = new Row(); r.title = t.name; r.own = t.id; r.head = "Phone"; r.icon = Panel.art(this, t.icon); own.add(r); }
        own.sort((x, y) -> x.title.compareToIgnoreCase(y.title));
        filter();
        work.execute(() -> { List<Ext.Item> l = Ext.apps(this); main.post(() -> { for (Ext.Item i : l) apps.add(row(i, "Open an app", null)); loaded = true; filter(); }); });
        work.execute(() -> { List<Ext.Group> l = Ext.offers(this); main.post(() -> { for (Ext.Group g : l) for (Ext.Item i : g.items) offers.add(row(i, g.label, g.icons.get(i))); filter(); }); });
    }
    private Row row(Ext.Item i, String head, Bitmap icon) { Row r = new Row(); r.title = i.name; r.item = i; r.head = head; r.icon = icon; return r; }

    /** Lower case, without accents. */
    static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (char k : Normalizer.normalize(s, Normalizer.Form.NFD).toCharArray()) if (Character.getType(k) != Character.NON_SPACING_MARK) b.append(k);
        return b.toString().toLowerCase(Locale.ROOT);
    }
    /** Every typed word has to be in the name or in the name of its app. */
    static boolean matches(String text, String typed) {
        String t = plain(text), squeezed = t.replace("-", "").replace(" ", "");
        for (String w : plain(typed).trim().split("\\s+")) if (!t.contains(w) && !squeezed.contains(w.replace("-", ""))) return false;
        return true;
    }
    private void filter() {
        String q = search.getText().toString();
        all.clear(); all.addAll(offers); all.addAll(own); all.addAll(apps); // supported apps first
        shown.clear(); String head = null; Row before = null;
        for (Row r : all) {
            if (!matches(r.title + " " + r.head, q)) continue;
            r.first = !r.head.equals(head); r.last = false;
            if (r.first) { if (before != null) before.last = true; Row h = new Row(); h.head = r.head; shown.add(h); head = r.head; }
            shown.add(r); before = r;
        }
        if (before != null) before.last = true;
        empty.setVisibility(shown.isEmpty() && loaded ? View.VISIBLE : View.GONE);
        rows.notifyDataSetChanged();
    }

    private int number(Row r) { if (r.own >= 0) return r.own; Ext.Item i = Ext.added(this, r.item); return i == null ? -1 : i.n; }
    private boolean used(Row r) { int n = number(r); return n >= 0 && panel.uses(n); }
    private void toggle(Row r) {
        if (used(r)) panel.drop(number(r));
        else {
            int n = r.own;
            if (n < 0) {
                if (r.icon == null && r.item.app) r.icon = Ext.appIcon(this, r.item);
                Ext.Item i = Ext.add(this, r.item, r.icon); n = i.n; panel.adopt(i);
            }
            if (!panel.put(n, page)) Toast.makeText(this, "All pages are full", Toast.LENGTH_SHORT).show();
        }
        list.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        rows.notifyDataSetChanged();
    }

    private final BaseAdapter rows = new BaseAdapter() {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int n) { return shown.get(n); }
        @Override public long getItemId(int n) { return n; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int n) { return shown.get(n).title == null ? 0 : 1; }
        @Override public boolean isEnabled(int n) { return false; } // the rows take their own taps
        @Override public View getView(int n, View old, ViewGroup p) {
            Row r = shown.get(n);
            if (r.title == null) {
                TextView h = old != null ? (TextView) old : text("", 14, ui.soft, true);
                h.setPadding(dp(16), dp(18), dp(16), dp(8)); h.setText(r.head); return h;
            }
            Line v = old != null ? (Line) old : new Line();
            v.set(r); return v;
        }
    };
    private final class Line extends LinearLayout {
        final Chip icon = new Chip(getContext()), mark = new Chip(getContext()); final TextView name = text("", 17, ui.text, false);
        Row row;
        Line() {
            super(AddActivity.this); setGravity(Gravity.CENTER_VERTICAL); setPadding(dp(14), dp(8), dp(14), dp(8)); setMinimumHeight(dp(64));
            addView(icon, new LayoutParams(dp(46), dp(46)));
            LayoutParams m = new LayoutParams(0, -2, 1); m.setMargins(dp(16), 0, dp(12), 0); name.setSingleLine(true); name.setEllipsize(TextUtils.TruncateAt.END); addView(name, m);
            addView(mark, new LayoutParams(dp(32), dp(32)));
            setOnClickListener(v -> toggle(row));
        }
        void set(Row r) {
            row = r; name.setText(r.title);
            boolean on = used(r);
            float a = r.first ? dp(24) : dp(4), b = r.last ? dp(24) : dp(4);
            GradientDrawable g = new GradientDrawable(); g.setColor(ui.group); g.setCornerRadii(new float[]{a, a, a, a, b, b, b, b});
            setBackground(new RippleDrawable(ColorStateList.valueOf(ui.track), g, null));
            icon.fill = ui.strong; icon.tint = ui.onStrong; icon.color = r.item != null && r.item.app && !r.item.mono; icon.icon = r.icon; icon.invalidate();
            mark.fill = on ? ui.strong : ui.track; mark.tint = on ? ui.onStrong : ui.text; mark.icon = Panel.art(getContext(), on ? R.drawable.ic_done : R.drawable.ic_add); mark.invalidate();
            setContentDescription(r.title + (on ? ", in use. Tap to remove" : ". Tap to add"));
            if (r.icon == null && r.item != null && r.item.app && !r.find.equals("asked")) {
                r.find = "asked";
                work.execute(() -> { Bitmap i = Ext.appIcon(AddActivity.this, r.item); main.post(() -> { r.icon = i; if (row == r) set(r); }); });
            }
        }
    }
    /** A round icon. */
    private static final class Chip extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG); private final RectF at = new RectF();
        Bitmap icon; int fill, tint; boolean bare, color;
        Chip(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            p.setColorFilter(null);
            if (color && icon != null) { at.set(0, 0, w, h); p.setColor(0xFFFFFFFF); c.drawBitmap(icon, null, at, p); return; }
            if (!bare) { p.setColor(fill); c.drawCircle(w / 2, h / 2, s / 2, p); }
            if (icon == null) return;
            float q = s * (bare ? 0.24f : 0.31f); at.set(w / 2 - q, h / 2 - q, w / 2 + q, h / 2 + q);
            p.setColor(tint); if (icon.getConfig() != Bitmap.Config.ALPHA_8) p.setColorFilter(new PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
            c.drawBitmap(icon, null, at, p);
        }
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", 0)); return t;
    }
    private GradientDrawable round(int color, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }
    private int dp(float v) { return Math.round(v * d); }

    /** Going home means leaving, not returning to the panel. */
    @Override protected void onUserLeaveHint() { left = true; finish(); }
    @Override public void finish() {
        if (!isFinishing()) {
            panel.tidy();
            // back to where the search bar was tapped, once this screen is out of the picture
            if (back && !left) main.postDelayed(() -> { if (CoreService.self != null) CoreService.self.openEditor(); }, 380);
        }
        super.finish();
    }
    @Override protected void onDestroy() { work.shutdownNow(); panel.done(); super.onDestroy(); }
}
