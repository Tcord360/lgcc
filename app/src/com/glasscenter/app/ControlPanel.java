package com.glasscenter.app;

import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.List;

/** The control center: a four-column grid that can be rearranged. Units are 494 to the screen width. */
final class ControlPanel extends Panel {
    static final int MEDIA = 100, BRIGHT = 101, VOLUME = 102, CLOCK = 103, ROWS = 8;
    private static final float PITCH = 120.6f, CELL = 97, TOP = 85;
    /** Order of the tiles; "w" marks a wide one. Anything missing waits in the edit tray. */
    static final String PAGE2 = "31w,41w,26,25,28,29,30,27,32,33,34,35,36,37,38,39,23,22,24,40";
    static final String FIRST = "1w,2,3,100,101,102,4w,5w,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21";
    /** Pages are separated by a bar. */
    static final String DEFAULT = FIRST + "|" + PAGE2;
    static final int MAX_PAGES = 6;

    private static final int[][] TILE_SIZES = {{1, 1}, {2, 1}, {1, 2}, {2, 2}, {4, 1}}, SLIDER_SIZES = {{1, 2}, {1, 3}, {2, 2}, {1, 4}},
        MEDIA_SIZES = {{2, 2}, {3, 2}, {4, 2}}, CLOCK_SIZES = {{2, 1}, {4, 1}, {2, 2}, {4, 2}};
    private static float across(int cells) { return CELL + (cells - 1) * 120.4f; }
    private static float down(int cells) { return CELL + (cells - 1) * PITCH; }

    static final class Tile {
        int id, icon, color, row, col, page; String name; boolean toggle, shown, on, off; int cw = 1, ch = 1;
        final RectF r = new RectF();
        final Spring press = new Spring(1, 1, 1), pop = new Spring(1, 1, 1), stretch = new Spring(0, 1, 1),
            x = new Spring(0, 1, 1), y = new Spring(0, 1, 1), w = new Spring(97, 1, 1), h = new Spring(97, 1, 1),
            // opening: how far it has arrived, and its size, which settles a touch later
            go = new Spring(0, 1, 1), size = new Spring(0, 1, 1),
            // a push from a neighbour
            nx = new Spring(0, 1, 1), ny = new Spring(0, 1, 1),
            // pulled out of shape by a finger
            jx = new Spring(0, 1, 1), jy = new Spring(0, 1, 1);
        int sx = 1, sy = 1; // which way it was pulled; swinging past the middle squeezes it
        float held;
        /** The icon and words of the button, and the edit marks on top. The glass under them is drawn live. Moving, scaling and fading them costs no drawing. */
        final RenderNode face = new RenderNode("tile"), marks = new RenderNode("marks");
        int sig, markSig; float recX, recY, recS = 1;
        long hold; String sub; int liveIcon;
        int cols() { return cw; }
        int rows() { return ch; }
        boolean wide() { return cw > 1; }
        /** Sizes it can take, in cells: across, down. The first is its normal size. */
        int[][] sizes() { return id == CLOCK ? CLOCK_SIZES : id == MEDIA ? MEDIA_SIZES : slider() ? SLIDER_SIZES : TILE_SIZES; }
        void size(int[] c) { cw = c[0]; ch = c[1]; }
        String code() {
            int[] n = sizes()[0];
            return id + (cw == n[0] && ch == n[1] ? "" : cw == 2 && ch == 1 ? "w" : ":" + cw + "x" + ch);
        }
        /** Reads what code() wrote. Returns false if the text is about another tile or an unknown size. */
        boolean read(String p) {
            String[] a = p.split(":");
            boolean w = a[0].endsWith("w");
            if (!(id + (w ? "w" : "")).equals(a[0])) return false;
            for (int[] c : sizes()) if (a.length > 1 ? a[1].equals(c[0] + "x" + c[1]) : w ? c[0] == 2 && c[1] == 1 : c == sizes()[0]) { size(c); return true; }
            return false;
        }
        boolean slider() { return id == BRIGHT || id == VOLUME; }
    }

    final Sys sys;
    private final List<Tile> all = new ArrayList<>(), grid = new ArrayList<>(), tray = new ArrayList<>();
    private final Spring edit = new Spring(0, 1, 1);
    float x0, y0, bright, vol, downX, downY, startVal, lastX, lastY, vel, grabX, grabY, trayX, trayMax, time;
    private long lastT, movedAt;
    private Tile hit, drag;
    private boolean pull, moved, eaten, trayDrag;
    private MediaController media;
    private String title, artist, carrier = "", note;
    private long noteUntil;
    private Bitmap art;
    private boolean playing, charging;
    private int battery;
    private final Path clip = new Path();
    private final Paint flat = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private float ripple = 1;
    private float round, icons; private int style; private boolean status;
    private final RectF t = new RectF(), done = new RectF(), reset = new RectF(), app = new RectF(), other = new RectF();
    private final float[] pose = new float[5];

    ControlPanel(Context c, Sys sys) { this(c, sys, false); }
    /** quiet: only for changing the layout, it is never shown and reads nothing. */
    ControlPanel(Context c, Sys sys, boolean quiet) {
        super(c);
        this.sys = sys;
        sys.say = this::say;
        add(Sys.WIFI, R.drawable.ic_wifi, BLUE, "Wi-Fi", true);
        add(Sys.DATA, R.drawable.ic_cell_tower, 0xFF30D158, "Mobile data", true);
        add(Sys.HOTSPOT, R.drawable.ic_link, 0xFF30D158, "Hotspot", true);
        add(MEDIA, R.drawable.ic_music_note, WHITE, "Music", false);
        add(CLOCK, R.drawable.ic_alarm, WHITE, "Clock", false); // waits in the edit tray until it is added
        add(BRIGHT, R.drawable.ic_light_mode, WHITE, "Brightness", false);
        add(VOLUME, R.drawable.ic_volume_up, WHITE, "Volume", false);
        add(Sys.RINGER, R.drawable.ic_notifications, WHITE, "Ringer", true);
        add(Sys.TORCH, R.drawable.ic_flashlight_on, WHITE, "Flashlight", true);
        add(Sys.DND, R.drawable.ic_bedtime, 0xFFB5A5FF, "Do not disturb", true);
        add(Sys.CAMERA, R.drawable.ic_photo_camera, WHITE, "Camera", false);
        add(Sys.ROTATION, R.drawable.ic_rotation_lock, RED, "Rotation lock", true);
        add(Sys.CALC, R.drawable.ic_calculate, WHITE, "Calculator", false);
        add(Sys.SAVER, R.drawable.ic_saver, 0xFFFFD60A, "Battery saver", true);
        add(Sys.QR, R.drawable.ic_qr_code_scanner, WHITE, "Scan QR", false);
        add(Sys.MIRROR, R.drawable.ic_filter_none, WHITE, "Mirroring", false);
        add(Sys.AIRPLANE, R.drawable.ic_flight, 0xFFFF9F0A, "Airplane", true);
        add(Sys.SYNC, R.drawable.ic_sync, BLUE, "Sync", true);
        add(Sys.TIMER, R.drawable.ic_timer, WHITE, "Timer", false);
        add(Sys.DARK, R.drawable.ic_contrast, BLUE, "Dark mode", true);
        add(Sys.LOCATION, R.drawable.ic_near_me, BLUE, "Location", true);
        add(Sys.BT, R.drawable.ic_bluetooth, BLUE, "Bluetooth", true);
        add(Sys.SHOT, R.drawable.ic_screenshot_region, WHITE, "Screenshot", false);
        add(Sys.LOCK, R.drawable.ic_lock, WHITE, "Lock", false);
        add(Sys.SYSTEM, R.drawable.ic_tune, WHITE, "Samsung panel", false);
        add(Sys.SETTINGS, R.drawable.ic_settings, WHITE, "Settings", false);
        add(Sys.ALARM, R.drawable.ic_alarm, WHITE, "Alarms", false);
        add(Sys.POWER, R.drawable.ic_power, WHITE, "Power menu", false);
        add(Sys.NFC, R.drawable.ic_nfc, BLUE, "NFC", true);
        add(Sys.EYE, R.drawable.ic_eye, 0xFFFF9F0A, "Eye comfort", true);
        add(Sys.AOD, R.drawable.ic_aod, BLUE, "Always on", true);
        add(Sys.AUTOB, R.drawable.ic_autob, 0xFFFFD60A, "Auto brightness", true);
        add(Sys.TIMEOUT, R.drawable.ic_hourglass, WHITE, "Screen timeout", false);
        add(Sys.AWAKE, R.drawable.ic_coffee, 0xFFFF9F0A, "Keep awake", true);
        add(Sys.RECORD, R.drawable.ic_record, 0xFFFF453A, "Record screen", false);
        add(Sys.SHARE, R.drawable.ic_share, WHITE, "Quick Share", false);
        add(Sys.DIM, R.drawable.ic_dim, 0xFFB5A5FF, "Extra dim", true);
        add(Sys.DOLBY, R.drawable.ic_speaker, WHITE, "Dolby Atmos", false);
        add(Sys.MODES, R.drawable.ic_modes, WHITE, "Modes", false);
        add(Sys.VOICE, R.drawable.ic_mic, WHITE, "Recorder", false);
        add(Sys.NOTES, R.drawable.ic_notes, WHITE, "Notes", false);
        add(Sys.WALLET, R.drawable.ic_wallet, WHITE, "Wallet", false);
        add(Sys.CALENDAR, R.drawable.ic_calendar, WHITE, "Calendar", false);
        add(Sys.RECENTS, R.drawable.ic_recents, WHITE, "Recent apps", false);
        add(Sys.SMOOTH, R.drawable.ic_waves, BLUE, "Real-time glass", true);
        for (Ext.Item i : Ext.items(c)) adopt(i);
        edit.tune(260, bounce);
        // a layout saved before there were pages becomes page one
        load(Prefs.of(c).getString("pages", Prefs.of(c).getString("layout", FIRST) + "|" + PAGE2));
        pack(true);
        if (quiet) return;
        if (last != null && SystemClock.uptimeMillis() - lastAt < 60000) apply(last); else refresh();
        others();
    }
    private void add(int id, int icon, int color, String name, boolean toggle) {
        Tile t = new Tile();
        t.id = id; t.icon = t.liveIcon = icon; t.color = color; t.name = name; t.toggle = toggle;
        t.press.tune(520 * speed, Math.min(0.9f, bounce)); t.pop.tune(420, Math.min(0.8f, bounce)); t.stretch.tune(320, bounce);
        t.x.tune(280 * speed, bounce + 0.1f); t.y.tune(280 * speed, bounce + 0.1f); t.w.tune(280 * speed, bounce); t.h.tune(280 * speed, bounce);
        t.size(t.sizes()[0]);
        t.nx.tune(300 * speed, Math.min(0.8f, bounce * 0.8f)); t.ny.tune(270 * speed, Math.min(0.8f, bounce * 0.8f));
        t.jx.tune(300 * speed, Math.max(0.28f, bounce * 0.6f)); t.jy.tune(300 * speed, Math.max(0.28f, bounce * 0.6f));
        all.add(t);
    }

    // ---- controls of other apps ----

    void adopt(Ext.Item i) {
        if (find(i.n) != null) return;
        add(i.n, -i.n, i.color, i.name, false);
        Tile t = find(i.n); tray.add(t);
    }
    List<Tile> tiles() { return new ArrayList<>(all); }
    boolean uses(int id) { Tile t = find(id); return t != null && t.shown; }
    void drop(int id) { Tile t = find(id); if (t != null && t.shown) { grid.remove(t); t.shown = false; t.size(t.sizes()[0]); tray.add(0, t); dropEmptyPages(); save(); } }
    /** Adds it on this page, or on the first one that has room. */
    boolean put(int id, int page) {
        Tile t = find(id);
        if (t == null || t.shown) return t != null;
        int last = Math.min(MAX_PAGES - 1, pages()); // one new page may be started
        grid.add(t);
        for (int k = -1; k <= last; k++) {
            t.page = k < 0 ? Math.min(page, last) : k;
            if (pack(true)) { tray.remove(t); t.shown = true; save(); return true; }
        }
        grid.remove(t); pack(true);
        return false;
    }
    /** Once the layout is final, controls of other apps that were taken out are forgotten. */
    void tidy() {
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (Tile t : grid) if (t.id >= Ext.BASE) used.add(t.id);
        Ext.keep(getContext(), used);
        all.removeIf(t -> t.id >= Ext.BASE && !t.shown); tray.removeIf(t -> t.id >= Ext.BASE);
    }
    void done() { sys.release(); }
    private final java.util.Set<Integer> asked = new java.util.HashSet<>();
    private void askOthers() {
        asked.clear();
        for (Tile t : grid) if (t.id >= Ext.BASE) asked.add(t.id);
        if (!asked.isEmpty()) Ext.refresh(getContext(), new java.util.HashSet<>(asked), () -> { others(); invalidate(); });
    }
    private void others() {
        long now = SystemClock.uptimeMillis();
        for (Tile t : all) if (t.id >= Ext.BASE) {
            Ext.Live l = Ext.live(t.id);
            if (now > t.hold) t.on = l != null && l.on;
            t.sub = l == null ? null : l.status; t.off = l != null && !l.enabled;
        }
    }
    private final android.database.ContentObserver changes = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
        @Override public void onChange(boolean self) { askOthers(); }
    };
    private void tapOther(Tile t) {
        final Context c = getContext(); final Ext.Item i = Ext.of(c, t.id);
        if (i == null) return;
        t.pop.v += 9; push(t);
        if (i.app) { if (sys.start(Ext.launch(i))) hide(); else say(i.name + " can't be opened"); return; }
        final boolean want = !t.on;
        if (UnlockActivity.locked(c) && i.unlock) { UnlockActivity.first(c, () -> askApp(t, i, want)); hide(); return; }
        if (i.toggle()) { t.on = want; t.hold = SystemClock.uptimeMillis() + 2500; }
        askApp(t, i, want);
    }
    private void askApp(Tile t, Ext.Item i, boolean want) {
        final long from = SystemClock.uptimeMillis();
        Ext.send(getContext(), i, want, r -> {
            final boolean here = isAttachedToWindow() && host != null && !host.closing;
            if (!r.ok) {
                t.hold = 0; others(); askOthers();
                if (here) say(r.message); else if (CoreService.self != null) CoreService.self.toast(r.message);
            } else if (r.open != null) {
                if (!here && SystemClock.uptimeMillis() - from > 2500) return; // too late to still be expected
                // while the panel is on screen, Android lets it open another app's screen
                try { r.open.send(); if (here) hide(); } catch (android.app.PendingIntent.CanceledException e) { if (here) say(i.name + " couldn't be opened"); }
            } else if (here) { if (i.closes) hide(); else askOthers(); }
        });
    }
    /** The search bar in edit mode. A real screen, because a keyboard can't be trusted to appear over the panel. */
    private void openSearch() {
        Context c = getContext(); int p = host.at();
        setEdit(false);
        sys.start(new android.content.Intent(c, AddActivity.class).putExtra("back", true).putExtra("page", p));
        hide();
    }
    private final RectF search = new RectF();

    // ---- layout ----

    void load(String s) {
        grid.clear(); tray.clear();
        for (Tile t : all) { t.shown = false; t.size(t.sizes()[0]); }
        int page = 0;
        for (String part : s.split("\\|")) {
            boolean any = false;
            for (String p : part.split(",")) {
                for (Tile t : all) if (!t.shown && t.read(p)) {
                    t.shown = true; t.page = page; grid.add(t);
                    if (pack(false)) any = true; else { grid.remove(t); t.shown = false; }
                }
            }
            if (any && page < MAX_PAGES - 1) page++;
        }
        for (Tile t : all) if (!t.shown) tray.add(t);
    }
    /** Number of pages; while editing there is one empty page at the end to drag things to. */
    int pages() {
        int n = 1;
        for (Tile t : grid) n = Math.max(n, t.page + 1);
        return inEdit() && n < MAX_PAGES ? n + 1 : n;
    }
    private void dropEmptyPages() {
        for (int p = 0; p < MAX_PAGES; p++) {
            boolean later = false, here = false;
            for (Tile t : grid) { here |= t.page == p; later |= t.page > p; }
            if (!here && later) { for (Tile t : grid) if (t.page > p) t.page--; p--; }
        }
        pack(true);
    }
    String save() {
        StringBuilder b = new StringBuilder();
        for (int p = 0; p < MAX_PAGES; p++) {
            StringBuilder q = new StringBuilder();
            for (Tile t : grid) if (t.page == p) q.append(q.length() > 0 ? "," : "").append(t.code());
            if (q.length() > 0) b.append(b.length() > 0 ? "|" : "").append(q);
        }
        Prefs.of(getContext()).edit().putString("pages", b.toString()).apply();
        return b.toString();
    }
    /** First free spot on its page for each tile in order. Returns false, changing nothing, when they don't all fit. */
    boolean pack(boolean snap) {
        boolean[][][] used = new boolean[MAX_PAGES][ROWS][4];
        int[] at = new int[grid.size()];
        for (int i = 0; i < grid.size(); i++) {
            Tile t = grid.get(i);
            boolean[][] u = used[t.page];
            int found = -1;
            for (int n = 0; n < ROWS * 4 && found < 0; n++) {
                int r = n / 4, c = n % 4;
                if (c + t.cols() > 4 || r + t.rows() > ROWS) continue;
                boolean free = true;
                for (int a = 0; a < t.rows(); a++) for (int b = 0; b < t.cols(); b++) free &= !u[r + a][c + b];
                if (free) found = n;
            }
            if (found < 0) return false;
            at[i] = found;
            for (int a = 0; a < t.rows(); a++) for (int b = 0; b < t.cols(); b++) u[found / 4 + a][found % 4 + b] = true;
        }
        for (int i = 0; i < at.length; i++) {
            Tile t = grid.get(i);
            t.row = at[i] / 4; t.col = at[i] % 4;
            t.x.target = 13 + t.col * 120.4f; t.y.target = TOP + t.row * PITCH;
            t.w.target = across(t.cw); t.h.target = down(t.ch);
            if (snap) { t.x.snap(t.x.target); t.y.snap(t.y.target); t.w.snap(t.w.target); t.h.snap(t.h.target); }
        }
        return true;
    }

    @Override float unit(int w, int h) { return scaleFor(getContext(), w, h); }
    @Override void arrange(int w, int h) {
        Context q = getContext();
        round = Prefs.get(q, "round"); ripple = Prefs.get(q, "ripple") * 2; icons = Prefs.get(q, "icons"); style = Prefs.raw(q, "iconstyle"); status = Prefs.raw(q, "status") == 1; give = Prefs.give(q);
        version++;
        loadAnims(0);
        x0 = (w - 484 * u) / 2; // the grid itself is 13..471
        y0 = downFrom(h, top, u);
    }
    /** 0 when not editing. Reported from the target so gestures switch over at once. */
    float editing() { return edit.target == 0 && edit.x < 0.02f ? 0 : clamp(Math.max(edit.x, 0.03f)); }
    boolean inEdit() { return edit.target == 1; }
    void setEdit(boolean on) {
        if (inEdit() == on) return;
        edit.target = on ? 1 : 0; drag = null; sizing = null; trayX = 0; note = null;
        if (host != null) host.notifs.edit(on); // the notification page is edited along with the controls
        if (!on) { dropEmptyPages(); save(); tidy(); if (host != null && host.at() >= pages()) host.goPage(pages() - 1); }
        buzz(on ? HapticFeedbackConstants.LONG_PRESS : HapticFeedbackConstants.VIRTUAL_KEY);
        kick();
    }
    @Override boolean back() { if (inEdit()) { setEdit(false); return true; } return false; }
    @Override boolean canPage(float x, float y) { return inEdit() ? drag == null && sizing == null && !trayDrag && !eaten : hit == null; }
    /** A finger on a control belongs to that control, from the first moment. */
    boolean grabbed() { return !inEdit() && hit != null; }
    private Tile pulled; private long downAt; private boolean aside;
    /** While held it sticks to the finger; let go, it swings back. */
    private void grip(Tile t, boolean held) {
        float sp = Prefs.speed(getContext()), b = Math.max(0.28f, Prefs.damping(getContext()) * 0.6f);
        for (Spring q : new Spring[]{t.jx, t.jy}) { if (held) q.tune(2600, 0.95f); else { q.tune(300 * sp, b); q.target = 0; } }
        if (!held) host.unspread(0);
    }
    private void pullAt(float dx, float dy) {
        if (pulled == null) { pulled = hit; grip(hit, true); }
        if (host.spread.x == 0) anchor = pulled;
        if (anchor == pulled) host.spread(0.45f * Math.max(0, dy - Math.abs(dx)));
        pulled.jx.target = jelly(dx); pulled.jy.target = jelly(dy);
        if (dx != 0) pulled.sx = dx < 0 ? -1 : 1;
        if (dy != 0) pulled.sy = dy < 0 ? -1 : 1;
        kick();
    }
    private float jelly(float d) { return give <= 0 ? 0 : Math.signum(d) * 92 * give * (1 - 1 / (1 + Math.abs(d) / u / (110 * give))); }
    private float give = 1;
    /** The control that is being pulled; the ones below it make room. Null when the whole panel is pulled apart. */
    Tile anchor;
    private float apart(float my) {
        if (host.spread.x == 0) return 0;
        float from = anchor == null ? y0 + 20 * u : anchor.r.top + 1, d = (my - from) / (700 * u);
        return host.spread.x * u * (anchor == null ? 0.05f + d : Math.max(0, d));
    }

    // ---- state ----

    /** Everything the panel shows about the phone. Reading it takes many calls to other processes, so that happens off the main thread. */
    private static final class State {
        final android.util.SparseBooleanArray on = new android.util.SparseBooleanArray();
        String timeout, carrier, title, artist; int ringer, battery; float bright, vol; boolean charging, playing; MediaController media; Bitmap art;
    }
    private static final java.util.concurrent.ExecutorService READER = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile State last; private static volatile long lastAt;

    private static State read(Sys sys) {
        State s = new State();
        for (int id = 1; id <= Sys.LAST; id++) s.on.put(id, sys.isOn(id));
        s.timeout = sys.timeoutText(); s.ringer = sys.audio.getRingerMode();
        s.bright = sys.brightness(); s.vol = sys.volume();
        s.carrier = sys.carrier(); s.battery = Math.max(0, Math.min(100, sys.battery())); s.charging = sys.charging();
        s.media = sys.media(); s.playing = Sys.playing(s.media);
        MediaMetadata m = s.media == null ? null : s.media.getMetadata();
        if (m != null) {
            s.title = m.getString(MediaMetadata.METADATA_KEY_TITLE); s.artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
            s.art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (s.art == null) s.art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
        }
        return s;
    }
    /** Called as soon as a finger lands on the status bar, so the answers are ready when the panel opens. */
    static void prepare(Sys sys) { Ext.refresh(sys.c, null, null); READER.execute(() -> { try { last = read(sys); lastAt = SystemClock.uptimeMillis(); } catch (Exception ignored) { } }); }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            postDelayed(this, 900); askOthers();
            READER.execute(() -> {
                State s;
                try { s = read(sys); } catch (Exception e) { return; }
                last = s; lastAt = SystemClock.uptimeMillis();
                post(() -> { apply(s); invalidate(); });
            });
        }
    };
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); postDelayed(poll, 500);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Tile t : grid) if (t.id >= Ext.BASE) {
            Ext.Item i = Ext.of(getContext(), t.id);
            if (i != null && !i.app && seen.add(i.where)) try { getContext().getContentResolver().registerContentObserver(Ext.uri(i.where), true, changes); } catch (Exception ignored) { }
        }
        if (!seen.isEmpty()) askOthers();
    }
    @Override protected void onDetachedFromWindow() {
        removeCallbacks(poll); removeCallbacks(longPress);
        getContext().getContentResolver().unregisterContentObserver(changes);
        if (inEdit()) save();
        for (Tile t : all) { t.face.discardDisplayList(); t.marks.discardDisplayList(); }
        super.onDetachedFromWindow();
    }
    void refresh() { apply(read(sys)); }
    private void apply(State s) {
        long now = SystemClock.uptimeMillis();
        others();
        for (Tile t : all) if (t.id < Ext.BASE) {
            if (now > t.hold) t.on = s.on.get(t.id);
            t.sub = t.toggle ? t.on ? "On" : "Off" : null;
            if (t.id == Sys.TIMEOUT) t.sub = s.timeout;
            if (t.id == Sys.RINGER) {
                int m = s.ringer;
                t.sub = m == 2 ? "Sound" : m == 1 ? "Vibrate" : "Silent";
                t.liveIcon = m == 2 ? R.drawable.ic_notifications : m == 1 ? R.drawable.ic_vibration : R.drawable.ic_notifications_off;
            }
        }
        if ((hit == null || hit.id != BRIGHT) && now > sliderHold) bright = s.bright;
        if ((hit == null || hit.id != VOLUME) && now > sliderHold) vol = s.vol;
        carrier = s.carrier; battery = s.battery; charging = s.charging; saver = s.on.get(Sys.SAVER);
        media = s.media; playing = s.playing; title = s.title; artist = s.artist; art = s.art;
    }
    private long sliderHold;

    private float trayV; private long trayT;
    /** Glides on after a flick and springs back softly from either end. */
    private void trayStep(float dt) {
        if (trayDrag) return;
        float over = trayX < 0 ? trayX : trayX > trayMax ? trayX - trayMax : 0;
        if (over != 0) {
            float h = Math.min(dt, 0.032f);
            trayV += (-210 * over - 27 * trayV) * h; trayX += trayV * h;
            if (Math.abs(over) < 0.5f && Math.abs(trayV) < 12) { trayX = trayX < trayMax / 2 ? 0 : trayMax; trayV = 0; }
        } else if (trayV != 0) {
            trayX += trayV * dt; trayV *= (float) Math.exp(-2.6f * dt);
            if (Math.abs(trayV) < 8) trayV = 0;
        }
    }

    @Override boolean animate(float dt) {
        boolean more = edit.step(dt) || inEdit();
        trayStep(dt);
        more |= arrive(dt);
        if (drag != null && edgeAt != 0) dragMove(lastX, dragY);
        time += dt;
        for (Tile t : all) {
            more |= t.press.step(dt) | t.pop.step(dt) | t.stretch.step(dt);
            if (t != sizing) more |= t.w.step(dt) | t.h.step(dt);
            if (t != drag && t != sizing) more |= t.x.step(dt) | t.y.step(dt);
        }
        return more;
    }

    // ---- drawing ----

    /** Steps from the corner the controls come out of: 0 is nearest, about 9 is furthest. */
    private float far(Tile t) { return far(t, host.cornerRight()); }
    private static float far(Tile t, boolean right) { return t.row * 0.8f + (right ? 4 - t.col - t.cw : t.col) * 0.9f; }
    /**
     * The controls of the first page for the animation editor, as they are laid out now. Each is its left, top, width
     * and height in the panel's units, then how late it starts, then its row, column, and cells across and down.
     */
    static List<float[]> shapes(Context c) {
        Sys sys = new Sys(c.getApplicationContext());
        ControlPanel p = new ControlPanel(c, sys, true);
        sys.release();
        List<float[]> out = new ArrayList<>();
        for (Tile t : p.grid) if (t.page == 0)
            out.add(new float[]{t.x.x, t.y.x, t.w.x, t.h.x, far(t, !Prefs.swap(c)), t.row, t.col, t.cw, t.ch});
        return out;
    }
    /** Puts every button at the same point of its arrival, without motion. */
    /** The point hand-made paths are measured from (the middle of the grid), and the pixels in one of their units. */
    static void reference(Context c, int w, int h, int top, float[] out) {
        float u = scaleFor(c, w, h);
        out[0] = (w - 484 * u) / 2 + 242 * u; out[1] = downFrom(h, top, u) + (TOP + 3 * PITCH) * u; out[2] = u;
    }
    private static float scaleFor(Context c, int w, int h) { return Math.min(w / 494f, h / 1130f) * Prefs.controlScale(c); }
    private static float downFrom(int h, int top, float u) { return Math.max(0, Math.min(h - 1130 * u, top - 58 * u)); }
    @Override void flight(float at) { for (Tile t : all) { t.go.snap(at); t.size.snap(at); t.held = at; } since = at < 1 ? 0 : 1; ran(at); }
    private float since; private int budget;
    private boolean arrive(float dt) {
        boolean more = false;
        since = host.dragging || host.closing ? 9 : since > 8 ? 0 : since + dt;
        if (!host.dragging && !host.closing && since < 0.9f) more = true;
        float o = host.open.x;
        more |= runClock(dt);
        Anim anim = moving();
        for (Tile t : grid) {
            float d = anim != null ? anim.delay(far(t), t.row, t.col, t.cw, t.ch) : far(t) * ripple, at = timed(d);
            if (!Float.isNaN(at)) { // timed easing decides, the springs just hold the value
                t.go.snap(at); t.size.snap(at); t.held = at;
                more |= t.nx.step(dt) | t.ny.step(dt) | t.jx.step(dt) | t.jy.step(dt);
                continue;
            }
            float late = Math.min(0.35f, 0.028f * d);
            // under the finger every button follows it, the far ones a little behind; pulled too far, the rows spread
            float to = host.closing ? o : !host.dragging ? 1 : o < 1 ? Math.max(0, (o - late) / (1 - late)) : 1 + (o - 1) * (0.6f + 0.12f * t.row);
            if (since < 0.015f * d / speed) to = Math.min(to, t.held); else t.held = to;
            float hand = handTarget(d);
            if (!Float.isNaN(hand)) to = t.held = hand;
            if (host.closing) { t.go.tune(1100 * speed, 1); t.size.tune(1100 * speed, 1); }
            else { t.go.tune((330 - 9 * d) * speed, 0.35f + 0.65f * bounce); t.size.tune((270 - 7 * d) * speed, 0.22f + 0.65f * bounce); }
            t.go.target = t.size.target = to;
            more |= t.go.step(dt) | t.size.step(dt) | t.nx.step(dt) | t.ny.step(dt) | t.jx.step(dt) | t.jy.step(dt);
        }
        return more;
    }
    /** A tapped button pushes the ones around it away for a moment. */
    private void push(Tile from) {
        for (Tile t : grid) if (t != from && t.page == from.page) {
            float dx = t.r.centerX() - from.r.centerX(), dy = t.r.centerY() - from.r.centerY(), d = (float) Math.hypot(dx, dy) / u;
            if (d > 330 || d < 1) continue;
            float v = 150 * (1 - d / 330) * (1.2f - bounce);
            t.nx.v += v * dx / u / d; t.ny.v += v * dy / u / d; t.press.v -= 0.5f * (1 - d / 330);
        }
    }
    private float gridScale() { return 1 - 0.232f * edit.x; }

    @Override void paint(Canvas c, float a) {
        float cx = getWidth() / 2f, e = clamp(edit.x);
        budget = 3;
        boolean msg = e < 0.5f && note != null && SystemClock.uptimeMillis() < noteUntil;
        if (e < 1 && status) header(c, a * (1 - e));
        if (e > 0) editChrome(c, a * e);
        for (Tile t : grid) if (t != drag && t != sizing && t != front) place(c, t, a, cx, e);
        if (front != null && front != drag && front != sizing && grid.contains(front)) place(c, front, a, cx, e);
        if (msg) message(c, a);
        if (drag != null) place(c, drag, a, cx, e);
        if (sizing != null) place(c, sizing, a, cx, e);
    }
    /** Counts drawn faces, so a test can check that motion alone draws nothing. */
    static int drawn;
    private int version;

    private void place(Canvas c, Tile t, float a, float cx, float e) {
        float s = gridScale(), q = t.go.x;
        float l = x0 + t.x.x * u, tt = y0 + t.y.x * u, w = t.w.x * u * s, h = t.h.x * u * s;
        float mx = cx + (l + t.w.x * u / 2 - cx) * s, my = (tt + t.h.x * u / 2) * s + e * 46 * u;

        // 1. draw the button only if it looks different, or once it has come to rest somewhere else
        boolean rest = edit.v == 0 && t.x.v == 0 && t.y.v == 0 && t != drag && t != sizing;
        boolean moved = Math.abs(mx - t.recX) > 0.6f || Math.abs(my - t.recY) > 0.6f || s != t.recS;
        int sig = java.util.Objects.hash(t.on, t.off, t.liveIcon, t.sub, Math.round(t.pop.x * 100), Math.round(t.w.x * 4), Math.round(t.h.x * 4), Math.round(t.stretch.x * 200),
            t == sizing, version, t.ch > 1 ? Math.round(e * 12) : 0,
            t.id == BRIGHT ? Math.round(bright * 600) : t.id == VOLUME ? Math.round(vol * 600) : 0,
            t.id == CLOCK ? (int) (System.currentTimeMillis() / 60000) : 0,
            t.id == MEDIA ? java.util.Objects.hash(title, artist, playing, art, media != null) : 0);
        boolean draw = sig != t.sig || !t.face.hasDisplayList() || (moved && rest);
        float pad = 34 * u;
        if (draw && t != drag && Math.abs(host.offset(t.page)) > getWidth()) {
            // other pages are prepared a few buttons at a time, once this one has finished opening
            if (since < 0.45f || since > 8 || budget-- <= 0) { t.r.set(-9999, -9999, -9998, -9998); return; }
        }
        if (draw) {
            drawn++;
            t.sig = sig; t.recX = mx; t.recY = my; t.recS = s; t.markSig = 0;
            float st = t.stretch.x * 34 * u * s;
            t.r.set(mx - w / 2, my - h / 2, mx + w / 2, my + h / 2);
            if (st > 0) t.r.top -= st; else t.r.bottom -= st;
            t.r.inset(Math.abs(st) * 0.12f, 0);
            apart = true; tile(open(t.face, mx, my, w, h, pad), t, 1, s * u); apart = false;
            t.face.endRecording();
        }
        if (e > 0 && t != drag) {
            int ms = java.util.Objects.hash(t == sizing, t.sig, 1);
            if (ms != t.markSig || !t.marks.hasDisplayList()) {
                t.markSig = ms;
                float rs = t.recS, rw = t.w.x * u * rs, rh = t.h.x * u * rs, k = rs * u;
                t.r.set(t.recX - rw / 2, t.recY - rh / 2, t.recX + rw / 2, t.recY + rh / 2);
                Canvas m = open(t.marks, t.recX, t.recY, rw, rh, pad);
                float bx = t.r.left + 11 * k, by = t.r.top + 11 * k;
                flat.setShader(null); flat.setStyle(Paint.Style.FILL); flat.setColor(0xFFE6E6E8);
                m.drawCircle(bx, by, 17 * k, flat);
                handle(m, t, 1, k);
                // wide toggles already show their name
                float named = t.id >= 100 && t.id < Ext.BASE ? 1 : clamp(1 - (t.w.x - CELL) / 60);
                if (named > 0) center(m, t.name, t.r.centerX(), t.r.bottom + 15.5f * k, 14.5f * k, t.r.width() + 18 * k, 0xE6FFFFFF, named, false);
                icon(m, R.drawable.ic_remove, bx, by, 25 * k, 0xFF1C1C1E, 1);
                t.marks.endRecording();
            }
        }

        // 2. put it where it belongs right now. It starts close to its place, a little up and towards the corner, smaller and see-through
        boolean right = host.cornerRight();
        float kx = right ? getWidth() : 0, away = 1 - q;
        float px = mx + (kx - mx) * 0.13f * away + (t == drag ? 0 : host.offset(t.page) * (1 + 0.02f * t.row)) + t.nx.x * u;
        float py = my - (my * 0.09f + 34 * u) * away + t.ny.x * u + (t == anchor ? 0 : apart(my));
        float g = (t.press.x - 1) * Math.min(w, h) / Math.max(w, h);
        float z = (t.size.x < 1 ? 0.76f + 0.24f * Math.max(0, t.size.x) : 1 + (t.size.x - 1) * 0.5f) * (1 + g), show = clamp(q * 1.7f - 0.12f) * leaveFade(a);
        float spin = 0;
        Anim anim = moving();
        if (anim != null) {
            // a hand-made appearance takes over the way in and out; everything else stays
            anim.pose(q, t.size.x, t.x.x + t.w.x / 2, t.y.x + t.h.x / 2, 242, TOP + 3 * PITCH, pose);
            px = mx + pose[0] * u * s + (t == drag ? 0 : host.offset(t.page) * (1 + 0.02f * t.row)) + t.nx.x * u;
            py = my + pose[1] * u * s + t.ny.x * u + (t == anchor ? 0 : apart(my));
            z = pose[2] * (1 + g); spin = pose[3];
            show = pose[4] * leaveFade(a);
        }
        px += host.leanX(); py += host.leanY();
        float st = t.stretch.x * 34 * u * z;
        // like jelly: the near side follows the finger, the far side stays behind, and it gets thinner across
        float ex = t.jx.x * t.sx * u, ey = t.jy.x * t.sy * u;
        float fw = Math.max(w * z * 0.6f, w * z + ex * 0.9f - ey * 0.42f), fh = Math.max(h * z * 0.6f, h * z + ey * 0.9f - ex * 0.42f);
        px += t.jx.x * u * 0.5f; py += t.jy.x * u * 0.5f;
        t.r.set(px - fw / 2, py - fh / 2, px + fw / 2, py + fh / 2);
        if (st > 0) t.r.top -= st; else t.r.bottom -= st;
        t.r.inset(Math.abs(st) * 0.12f, 0);
        if (t.r.right < -pad || t.r.left > getWidth() + pad || show <= 0.004f) return;
        float turn = spin + (e > 0 && t != drag && t != sizing ? (float) Math.sin(time * 15 + t.id * 1.7f) * 1.1f * e : 0);
        // the glass is worked out again every frame for the exact spot it is at, so it bends whatever passes behind it
        c.save();
        if (turn != 0) c.rotate(turn, px, py);
        glass.shape(c, t.r, corner(t, s * u * z), WHITE, solid(t) ? 0.86f : t == drag ? 0.22f : lit(t) ? 0.26f : 0.05f, show);
        if (t.slider()) level(c, t, corner(t, s * u * z), show);
        c.restore();
        move(t.face, px - t.recX, py - t.recY, z * s / t.recS, turn, show);
        if (Math.abs(ex) + Math.abs(ey) > 0.5f) { // icon and words give a little too
            t.face.setScaleX(z * s / t.recS * (1 + (fw / (w * z) - 1) * 0.35f)); t.face.setScaleY(z * s / t.recS * (1 + (fh / (h * z) - 1) * 0.35f));
            if (t.slider()) t.face.setTranslationY(py - t.recY + (fh - h * z) * 0.325f); // its icon stays by the lower edge
        }
        c.drawRenderNode(t.face);
        if (e > 0 && t != drag) { move(t.marks, px - t.recX, py - t.recY, z * s / t.recS, turn, show * e); c.drawRenderNode(t.marks); }
    }
    /** Starts recording a button around the given centre; what is drawn keeps using screen positions. */
    private static Canvas open(RenderNode n, float mx, float my, float w, float h, float pad) {
        int l = (int) Math.floor(mx - w / 2 - pad), tp = (int) Math.floor(my - h / 2 - pad);
        n.setPosition(l, tp, (int) Math.ceil(mx + w / 2 + pad), (int) Math.ceil(my + h / 2 + pad));
        n.setPivotX(mx - l); n.setPivotY(my - tp);
        Canvas c = n.beginRecording();
        c.translate(-l, -tp);
        return c;
    }
    private static void move(RenderNode n, float x, float y, float s, float turn, float a) {
        n.setTranslationX(x); n.setTranslationY(y); n.setScaleX(s); n.setScaleY(s); n.setRotationZ(turn); n.setAlpha(a);
    }

    private float corner(Tile t, float k) { return Math.min(t.id == MEDIA ? 46 * k : 48.5f * k, Math.min(t.r.width(), t.r.height()) / 2) * (0.25f + 0.75f * round); }
    /** A short thick arc that hugs the bottom right corner. */
    private void handle(Canvas c, Tile t, float a, float k) {
        float q = Math.max(corner(t, k), 14 * k), w = (t == sizing ? 9 : 7) * k;
        this.t.set(t.r.right - 2 * q, t.r.bottom - 2 * q, t.r.right, t.r.bottom);
        flat.setShader(null); flat.setStyle(Paint.Style.STROKE); flat.setStrokeCap(Paint.Cap.ROUND);
        flat.setColor(0xFF000000); flat.setAlpha((int) (70 * a)); flat.setStrokeWidth(w + 3 * k); c.drawArc(this.t, 20, 50, false, flat);
        flat.setColor(WHITE); flat.setAlpha((int) (255 * a)); flat.setStrokeWidth(w); c.drawArc(this.t, 20, 50, false, flat);
        flat.setStyle(Paint.Style.FILL); flat.setStrokeCap(Paint.Cap.BUTT);
    }
    private boolean onHandle(Tile t, float x, float y) {
        float k = gridScale() * u, q = Math.max(corner(t, k), 14 * k) * 0.29f;
        return Math.hypot(x - (t.r.right - q), y - (t.r.bottom - q)) < 30 * k;
    }

    private void editChrome(Canvas c, float a) {
        float w = getWidth(), y = Math.max(top, 30 * u) + 22 * u, k = Math.min(w / 494f, getHeight() / 1130f);
        done.set(w - 112 * k, y - 21 * k, w - 20 * k, y + 21 * k);
        reset.set(20 * k, y - 21 * k, 112 * k, y + 21 * k);
        glass.shape(c, done, 21 * k, WHITE, 0.88f, a); glass.shape(c, reset, 21 * k, WHITE, 0.08f, a);
        center(c, "Done", done.centerX(), y + 6.5f * k, 18 * k, 0, 0xFF1C1C1E, a, true);
        center(c, "Reset", reset.centerX(), y + 6.5f * k, 18 * k, 0, WHITE, a, true);
        other.set(w / 2 - 100 * k, y - 21 * k, w / 2 + 100 * k, y + 21 * k); // to the notification page
        glass.shape(c, other, 21 * k, WHITE, 0.14f, a);
        center(c, "Notifications", w / 2, y + 6 * k, 17 * k, 0, WHITE, a, true);
        boolean msg = note != null && SystemClock.uptimeMillis() < noteUntil;
        float ty = trayTop(k);
        center(c, msg ? note : "Drag to move, pull the corner to resize", w / 2, ty - 16 * k, 17 * k, w - 40 * k, 0xCCFFFFFF, a, false);
        search.set(13 * k, ty + 134 * k, w - 73 * k, ty + 184 * k);
        app.set(w - 63 * k, ty + 134 * k, w - 13 * k, ty + 184 * k); // to the app
        glass.shape(c, app, 25 * k, WHITE, 0.10f, a);
        icon(c, R.drawable.ic_settings, app.centerX(), app.centerY(), 27 * k, 0xE6FFFFFF, a);
        glass.shape(c, search, 25 * k, WHITE, 0.10f, a);
        icon(c, R.drawable.ic_search, search.left + 29 * k, search.centerY(), 25 * k, 0xCCFFFFFF, a);
        label(c, "Search controls and apps", search.left + 52 * k, search.centerY() + 6 * k, 17.5f * k, search.width() - 70 * k, 0xCCFFFFFF, a, false);
        t.set(13 * k, ty, w - 13 * k, ty + 124 * k);
        glass.shape(c, t, 34 * k, WHITE, 0.06f, a);
        if (tray.isEmpty()) { center(c, "All controls are in use", w / 2, ty + 68 * k, 18 * k, 0, 0xB3FFFFFF, a, false); return; }
        c.save(); clip.rewind(); clip.addRoundRect(t, 34 * k, 34 * k, Path.Direction.CW); c.clipPath(clip);
        trayMax = Math.max(0, tray.size() * 92 * k + 20 * k - t.width());
        float x = t.left + 56 * k - trayX;
        for (Tile q : tray) {
            q.r.set(x - 42 * k, ty + 10 * k, x + 42 * k, ty + 116 * k); // its name can be tapped too
            if (x < t.left - 50 * k || x > t.right + 50 * k) { x += 92 * k; continue; }
            flat.setShader(null); flat.setStyle(Paint.Style.FILL); flat.setColor(WHITE); flat.setAlpha((int) (40 * a));
            c.drawCircle(x, ty + 48 * k, 34 * k, flat);
            icon(c, q.icon, x, ty + 48 * k, 36 * k, WHITE, a, q.id == Sys.AIRPLANE || q.id == Sys.LOCATION ? 90 : 0);
            flat.setColor(0xFFE6E6E8); flat.setAlpha((int) (255 * a)); c.drawCircle(x + 25 * k, ty + 24 * k, 12 * k, flat);
            icon(c, R.drawable.ic_add, x + 25 * k, ty + 24 * k, 19 * k, 0xFF1C1C1E, a);
            center(c, q.name, x, ty + 106 * k, 14 * k, 86 * k, 0xE0FFFFFF, a, false);
            x += 92 * k;
        }
        c.restore();
    }
    private float trayTop(float k) { return getHeight() - 228 * k; }

    /** A short message in a small capsule, below the camera and on top of the buttons. */
    private void message(Canvas c, float a) {
        text.setTypeface(medium); text.setTextSize(18 * u);
        float w = Math.min(getWidth() - 32 * u, text.measureText(note) + 44 * u), x = getWidth() / 2f + shift, y = Math.max(below() + 8 * u, y0 + 62 * u);
        t.set(x - w / 2, y, x + w / 2, y + 44 * u);
        flat.setShader(null); flat.setStyle(Paint.Style.FILL); flat.setColor(0xFF1C1C1E); flat.setAlpha((int) (242 * a));
        c.drawRoundRect(t, 22 * u, 22 * u, flat);
        center(c, note, x, y + 28.5f * u, 18 * u, w - 32 * u, WHITE, a, true);
    }
    private void header(Canvas c, float a) {
        float y = y0 + 51 * u + (lag(0) - 1) * 50 * u, x = x0 + 20 * u + shift;
        icon(c, R.drawable.ic_signal_cellular_alt, x + 12 * u, y - 8 * u, 28 * u, WHITE, a);
        float room = 190 * u;
        if (!hole.isEmpty() && hole.left > x - shift + 34 * u) room = Math.max(40 * u, Math.min(room, hole.left - 12 * u - (x - shift + 34 * u)));
        label(c, carrier, x + 34 * u, y, 22 * u, room, WHITE, a, true);
        String b = battery + "%";
        float right = x0 + 463 * u + shift;
        t.set(right - 36 * u, y - 17 * u, right - 3 * u, y + 1 * u);
        flat.setShader(null); flat.setStyle(Paint.Style.STROKE); flat.setStrokeWidth(1.6f * u);
        flat.setColor(WHITE); flat.setAlpha((int) (150 * a));
        c.drawRoundRect(t, 6 * u, 6 * u, flat);
        flat.setStyle(Paint.Style.FILL);
        c.drawRoundRect(right - 1.5f * u, y - 11 * u, right + 0.8f * u, y - 5 * u, u, u, flat);
        flat.setColor(saver ? 0xFFFFCC00 : charging ? 0xFF30D158 : battery <= 20 ? RED : WHITE); flat.setAlpha((int) (255 * a));
        t.inset(2.6f * u, 2.6f * u); t.right = t.left + t.width() * Math.max(0.08f, battery / 100f);
        c.drawRoundRect(t, 3.6f * u, 3.6f * u, flat);
        float gx = right - 19.5f * u, gy = y - 8 * u, side = charging && saver ? 7 * u : 0;
        if (charging) glyph(c, BOLT, gx - side, gy, side > 0 ? 15 * u : 18 * u, a);
        if (saver) glyph(c, LEAF, gx + side, gy, side > 0 ? 11 * u : 12.5f * u, a);
        text.setTypeface(medium); text.setTextSize(22 * u);
        label(c, b, right - 44 * u - text.measureText(b), y, 22 * u, 0, WHITE, a, true);
    }

    private boolean saver;
    /** Drawn in a box from -0.5 to 0.5. */
    private static final Path BOLT = new Path(), LEAF = new Path();
    static {
        BOLT.moveTo(0.10f, -0.50f); BOLT.lineTo(-0.30f, 0.08f); BOLT.lineTo(-0.04f, 0.08f); BOLT.lineTo(-0.10f, 0.50f); BOLT.lineTo(0.30f, -0.10f); BOLT.lineTo(0.04f, -0.10f); BOLT.close();
        LEAF.moveTo(0.46f, -0.42f); LEAF.cubicTo(-0.06f, -0.46f, -0.42f, -0.30f, -0.40f, 0.06f); LEAF.cubicTo(-0.39f, 0.13f, -0.37f, 0.18f, -0.33f, 0.23f); LEAF.lineTo(-0.48f, 0.38f); LEAF.lineTo(-0.38f, 0.48f); LEAF.lineTo(-0.23f, 0.33f);
        LEAF.cubicTo(-0.17f, 0.38f, -0.10f, 0.40f, -0.02f, 0.39f); LEAF.cubicTo(0.32f, 0.36f, 0.48f, 0.04f, 0.46f, -0.42f); LEAF.close();
    }
    /** A small white sign with a dark edge, readable on an empty and on a full battery. */
    private void glyph(Canvas c, Path p, float x, float y, float size, float a) {
        c.save(); c.translate(x, y); c.scale(size, size);
        flat.setShader(null); flat.setStrokeJoin(Paint.Join.ROUND); flat.setStyle(Paint.Style.STROKE); flat.setStrokeWidth(3.4f * u / size);
        flat.setColor(0xFF1C1C1E); flat.setAlpha((int) (255 * a)); c.drawPath(p, flat);
        flat.setStyle(Paint.Style.FILL_AND_STROKE); flat.setStrokeWidth(0.5f * u / size); flat.setColor(WHITE); flat.setAlpha((int) (255 * a)); c.drawPath(p, flat);
        flat.setStyle(Paint.Style.FILL); c.restore();
    }

    private static boolean lit(Tile t) { return t.on && !(t.wide() && t.id == Sys.WIFI) && t.id != Sys.RINGER && t.id != Sys.DATA; }
    private boolean solid(Tile t) { return lit(t) && style == 1; }
    /** The white part of a slider, always exactly as wide and round as its glass. */
    private void level(Canvas c, Tile t, float rad, float a) {
        RectF r = t.r;
        clip.rewind(); clip.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.save(); c.clipPath(clip);
        flat.setShader(null); flat.setStyle(Paint.Style.FILL); flat.setColor(WHITE); flat.setAlpha((int) (240 * a));
        c.drawRect(r.left, r.bottom - r.height() * (t.id == BRIGHT ? bright : vol), r.right, r.bottom, flat);
        c.restore();
    }
    /** True while recording a face whose slider level is drawn separately, together with the glass. */
    private boolean apart;
    /** The control touched last; it is drawn on top, so it stretches over its neighbours and not under them. */
    private Tile front;
    /** Everything on a button except its glass. */
    private void tile(Canvas c, Tile t, float a, float k) {
        RectF r = t.r;
        float rad = corner(t, k);
        boolean solid = solid(t);
        if (t.id == MEDIA) { mediaTile(c, r, a, k); return; }
        if (t.id == CLOCK) { clockTile(c, t, a, k); return; }
        if (t.slider()) {
            float v = t.id == BRIGHT ? bright : vol, yy = r.bottom - r.height() * v;
            if (!apart) level(c, t, rad, a);
            float iy = r.bottom - 48 * k;
            int ic = t.id == VOLUME && v == 0 ? R.drawable.ic_volume_off : t.icon;
            icon(c, ic, r.centerX(), iy, 48 * k * icons * (0.9f + 0.15f * v), yy >= iy ? WHITE : style > 0 ? 0xFF1C1C1E : t.id == BRIGHT ? 0xFFFF9F0A : BLUE, a);
            return;
        }
        float pop = Math.max(0.3f, t.pop.x), rot = t.id == Sys.AIRPLANE || t.id == Sys.LOCATION ? 90 : 0;
        // 0 = round tile, 1 = wide tile; in between while it is being resized
        float wide = clamp((t.w.x - CELL) / 120.4f), tall = clamp((t.h.x - CELL) / PITCH);
        // tall tiles move the icon to the top and the words to the bottom
        float cy = r.centerY() + (r.top + 48.5f * k - r.centerY()) * tall, ix = r.left + 48.5f * k;
        float narrow = tall * clamp(1 - wide * 4) * (1 - clamp(edit.x));
        if (narrow > 0) {
            // two short lines when the name is wider than one column
            text.setTypeface(medium); text.setTextSize(14.5f * k);
            int cut = text.measureText(t.name) > r.width() - 18 * k ? t.name.lastIndexOf(' ') : -1, tc = solid ? 0xFF1C1C1E : WHITE;
            if (cut > 0) center(c, t.name.substring(0, cut), r.centerX(), r.bottom - 42 * k, 14.5f * k, r.width() - 10 * k, tc, a * narrow, true);
            center(c, t.name.substring(cut + 1), r.centerX(), r.bottom - 24 * k, 14.5f * k, r.width() - 22 * k, tc, a * narrow, true);
        }
        boolean fill = t.on && t.id != Sys.RINGER;
        if (wide > 0) {
            flat.setShader(null); flat.setStyle(Paint.Style.FILL);
            flat.setColor(solid ? 0xFF1C1C1E : fill && t.color != WHITE && style == 0 ? t.color : WHITE);
            flat.setAlpha((int) ((fill ? 255 : 38) * a * wide));
            float d = 31 * k * pop, dr = d * (0.25f + 0.75f * round);
            c.drawRoundRect(ix - d, cy - d, ix + d, cy + d, dr, dr, flat);
            float tx = r.left + (92 - 70 * tall) * k, mw = r.right - tx - 14 * k;
            float b = t.sub == null ? cy + 7 * k : cy - 3 * k, sb = cy + 21 * k;
            b += (r.bottom - (t.sub == null ? 24 : 48) * k - b) * tall; sb += (r.bottom - 23 * k - sb) * tall;
            label(c, t.name, tx, b, fit(t.name, 21 * k, mw), mw, solid ? 0xFF1C1C1E : WHITE, a * wide, true);
            label(c, t.sub, tx, sb, 17.5f * k, mw, solid ? 0xB01C1C1E : 0xB0FFFFFF, a * wide, false);
        }
        int dark = 0xFF1C1C1E, col;
        if (!t.on || t.id == Sys.RINGER) col = WHITE;
        else if (wide > 0.5f) col = solid ? WHITE : style > 0 || t.color == WHITE ? dark : WHITE;
        else col = solid ? dark : style > 0 ? WHITE : t.color;
        icon(c, t.liveIcon, ix, cy, (50 - 12 * wide) * k * pop * icons, col, t.off ? a * 0.4f : a, rot);
    }

    /** Shrinks a name a little before it has to be cut short. */
    private float fit(String s, float size, float max) {
        text.setTypeface(medium); text.setTextSize(size);
        float w = text.measureText(s);
        return w <= max ? size : size * Math.max(0.72f, max / w * 0.985f);
    }

    private void clockTile(Canvas c, Tile t, float a, float k) {
        RectF r = t.r;
        java.util.Date now = new java.util.Date();
        int hours = Prefs.raw(getContext(), "clockhours");
        boolean full = hours == 2 || (hours == 0 && android.text.format.DateFormat.is24HourFormat(getContext()));
        String time = android.text.format.DateFormat.format(full ? "HH:mm" : "h:mm", now).toString();
        boolean date = t.ch > 1 || t.cw > 2;
        text.setTypeface(Clock.face(getContext())); text.setTextAlign(Paint.Align.CENTER); text.setColor(WHITE); text.setAlpha((int) (255 * a));
        float size = r.height() * (date ? 0.46f : 0.52f);
        text.setTextSize(size);
        float wide = text.measureText(time), room = r.width() - 26 * k;
        if (wide > room) text.setTextSize(size *= room / wide);
        float digit = -text.ascent() * 0.78f, under = date ? 24 * k : 0, base = r.centerY() + (digit - under) / 2;
        c.drawText(time, r.centerX(), base, text);
        text.setTextAlign(Paint.Align.LEFT);
        if (date) center(c, android.text.format.DateFormat.format(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEdMMM"), now),
            r.centerX(), base + 26 * k, 17 * k, r.width() - 16 * k, 0xCCFFFFFF, a, false);
    }

    private void mediaTile(Canvas c, RectF r, float a, float k) {
        t.set(r.left + 19 * k, r.top + 19 * k, r.left + 93 * k, r.top + 93 * k);
        flat.setStyle(Paint.Style.FILL);
        if (art != null && !art.isRecycled()) {
            BitmapShader bs = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            float s = Math.max(t.width() / art.getWidth(), t.height() / art.getHeight());
            m.setScale(s, s);
            m.postTranslate(t.centerX() - art.getWidth() * s / 2, t.centerY() - art.getHeight() * s / 2);
            bs.setLocalMatrix(m);
            flat.setColor(WHITE); flat.setShader(bs); flat.setAlpha((int) (255 * a));
            c.drawRoundRect(t, 16 * k, 16 * k, flat); flat.setShader(null);
        } else {
            flat.setShader(null); flat.setColor(WHITE); flat.setAlpha((int) (46 * a));
            c.drawRoundRect(t, 16 * k, 16 * k, flat);
            icon(c, R.drawable.ic_music_note, t.centerX(), t.centerY(), 46 * k, WHITE, a);
        }
        icon(c, R.drawable.ic_cast, r.right - 42 * k, r.top + 42 * k, 36 * k, WHITE, a);
        float mw = r.width() - 42 * k;
        if (media != null && title != null) {
            label(c, title, r.left + 22 * k, r.top + 122 * k, 20 * k, mw, WHITE, a, true);
            label(c, artist, r.left + 22 * k, r.top + 145 * k, 17 * k, mw, 0xB0FFFFFF, a, false);
        } else label(c, "Not playing", r.left + 22 * k, r.top + 136 * k, 21 * k, mw, WHITE, a, true);
        float y = r.top + 183 * k, dim = media != null ? 1 : 0.5f, pop = 1;
        for (Tile q : grid) if (q.id == MEDIA) pop = Math.max(0.3f, q.pop.x);
        icon(c, R.drawable.ic_fast_rewind, r.left + 47 * k, y, 40 * k, WHITE, a * dim);
        icon(c, playing ? R.drawable.ic_pause : R.drawable.ic_play_arrow, r.centerX(), y, 48 * k * pop, WHITE, a);
        icon(c, R.drawable.ic_fast_forward, r.right - 47 * k, y, 40 * k, WHITE, a * dim);
    }

    // ---- touch ----

    private final Runnable longPress = this::held;
    private void held() {
        if (inEdit() || UnlockActivity.locked(getContext())) return; // the layout is not for whoever finds the phone
        Tile h = hit;
        eaten = true;
        if (h != null && (h.id == Sys.WIFI || h.id == Sys.BT || h.id == Sys.SHARE)) { // these have a menu of their own
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            h.press.target = 1; h.stretch.target = 0;
            hit = null;
            if (h.id == Sys.SHARE) { sys.screen(h.id); hide(); } else host.menu(h.id == Sys.BT);
            return;
        }
        if (h != null) { h.press.target = 1; h.stretch.target = 0; }
        setEdit(true);
        if (h != null) grab(h, downX, downY);
    }
    private Tile sizing; private float w0, h0; private boolean refused;
    /** The tile follows the finger; whenever another size is nearer, the grid makes room for it. */
    private void sizeMove(float x, float y) {
        float s = gridScale() * u, w = w0 + (x - downX) / s, h = h0 + (y - downY) / s;
        float maxW = 0, maxH = 0; int[] best = null; float near = Float.MAX_VALUE;
        for (int[] c : sizing.sizes()) {
            maxW = Math.max(maxW, across(c[0])); maxH = Math.max(maxH, down(c[1]));
            float d = (float) Math.hypot(across(c[0]) - w, down(c[1]) - h);
            if (d < near) { near = d; best = c; }
        }
        sizing.w.snap(Math.max(CELL * 0.88f, Math.min(maxW + 16, w))); sizing.h.snap(Math.max(CELL * 0.88f, Math.min(maxH + 16, h)));
        if (best[0] == sizing.cw && best[1] == sizing.ch) refused = false;
        else {
            int cw = sizing.cw, ch = sizing.ch;
            sizing.size(best);
            if (pack(false)) buzz(HapticFeedbackConstants.CLOCK_TICK);
            else { sizing.cw = cw; sizing.ch = ch; if (!refused) say("No room on this page"); refused = true; }
        }
        pack(false); // the size it will settle into
        float tw = sizing.w.target, th = sizing.h.target;
        sizing.w.snap(Math.max(CELL * 0.88f, Math.min(maxW + 16, w))); sizing.h.snap(Math.max(CELL * 0.88f, Math.min(maxH + 16, h)));
        sizing.w.target = tw; sizing.h.target = th;
    }
    private void grab(Tile h, float x, float y) {
        drag = h; h.press.target = 1.12f; hit = null;
        grabX = x - h.r.left; grabY = y - h.r.top; moved = false;
    }
    private Tile at(List<Tile> l, float x, float y) { for (Tile t : l) if (t.r.contains(x, y)) return t; return null; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (inEdit() || drag != null) return editTouch(e);
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x; downY = lastY = y; lastT = e.getEventTime(); vel = 0;
                pull = moved = eaten = aside = false; if (pulled != null) grip(pulled, false); pulled = null; downAt = SystemClock.uptimeMillis();
                hit = at(grid, x, y);
                if (hit != null) {
                    front = hit;
                    hit.press.target = hit.slider() || hit.id == MEDIA ? 1.04f : 1.13f;
                    startVal = hit.id == BRIGHT ? bright : vol;
                }
                postDelayed(longPress, 480);
                kick();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (eaten) return true;
                float dy = y - downY;
                if (!moved && Math.hypot(x - downX, dy) > slop) {
                    // sliders keep their up and down; any other direction pulls at them too
                    aside = hit != null && hit.slider() && Math.abs(x - downX) > Math.abs(dy);
                    moved = true; removeCallbacks(longPress);
                }
                if (hit != null && (!hit.slider() || aside)) { pullAt(x - downX, dy); return true; }
                if (!moved) return true;
                if (hit != null && hit.slider()) {
                    if (hit.id == BRIGHT && !sys.canBright()) { eaten = true; sys.askBrightness(); hide(); return true; }
                    float raw = startVal - dy / (hit.h.x * u), v = clamp(raw), over = raw - v;
                    if (v != (hit.id == BRIGHT ? bright : vol) && (v == 0 || v == 1)) tick();
                    hit.stretch.target = give * Math.signum(over) * (1 - 1 / (1 + Math.abs(over) * 1.6f));
                    if (hit.id == BRIGHT) { bright = v; sys.brightness(v); } else { vol = v; sys.volume(v); }
                    kick();
                    return true;
                }
                if (!pull && Math.abs(dy) > slop) { pull = true; anchor = null; downY = y; dy = 0; }
                if (pull) {
                    float dt = Math.max(1, e.getEventTime() - lastT) / 1000f;
                    vel = 0.6f * vel + 0.4f * (y - lastY) / (0.55f * getHeight()) / dt;
                    host.dragTo(1 + dy / (0.55f * getHeight()));
                }
                lastY = y; lastT = e.getEventTime();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                boolean up = e.getActionMasked() == MotionEvent.ACTION_UP;
                Tile h = hit; hit = null;
                if (pulled != null) {
                    // letting go close to where it started still counts as a tap
                    if (up && Math.hypot(x - downX, y - downY) < 34 * u) moved = false;
                    grip(pulled, false); pulled = null;
                    // a quick flick sideways still turns the page; closing only works from an empty spot or the bottom edge
                    float fx = x - downX, fy = y - downY;
                    if (up && moved && !h.slider() && SystemClock.uptimeMillis() - downAt < 240 && Math.hypot(fx, fy) > 70 * u) {
                        if (Math.abs(fx) > Math.abs(fy) * 1.2f) host.flick(fx);
                    }
                }
                if (h != null && h.slider()) sliderHold = SystemClock.uptimeMillis() + 1200;
                if (h != null) { h.press.target = 1; h.stretch.target = 0; }
                if (pull) {
                    // a clear upward pull closes, anything else springs back open
                    if (host.open.x < 0.92f || vel < -0.5f) host.release(Math.min(vel, -1)); else host.release(1);
                } else if (!moved && !eaten && up) {
                    if (h == null) hide(); else tapped(h, x, y);
                }
                kick();
                return true;
        }
        return true;
    }

    private boolean editTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY(), k = Math.min(getWidth() / 494f, getHeight() / 1130f);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x; downY = y; moved = false; eaten = false;
                onApp = app.contains(x, y);
                if (onApp) return true;
                if (search.contains(x, y)) { onSearch = true; return true; }
                onSearch = false; trayDrag = y > trayTop(k) && y < search.top; trayT = e.getEventTime();
                if (trayDrag) { eaten = Math.abs(trayV) > 60 * k; trayV = 0; } // a touch stops the glide without adding anything
                if (trayDrag || done.contains(x, y) || reset.contains(x, y) || other.contains(x, y)) return true;
                Tile g = at(grid, x, y);
                if (g != null) {
                    float b = 40 * k * gridScale();
                    if (x < g.r.left + b && y < g.r.top + b && x + y < g.r.left + g.r.top + b * 1.5f) { remove(g); eaten = true; }
                    else if (onHandle(g, x, y)) { sizing = g; w0 = g.w.x; h0 = g.h.x; refused = false; eaten = true; tick(); }
                    else grab(g, x, y);
                }
                kick();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (onApp) { if (!app.contains(x, y)) onApp = false; moved = true; return true; }
                if (onSearch) { if (!search.contains(x, y)) onSearch = false; moved = true; return true; }
                if (!moved && Math.hypot(x - downX, y - downY) > slop) { moved = true; if (trayDrag) lastX = x; } // no jump when it lets go
                if (trayDrag) {
                    if (!moved) return true;
                    float step = lastX - x, sec = Math.max(1, e.getEventTime() - trayT) / 1000f;
                    trayV = 0.55f * trayV + 0.45f * step / sec; trayT = e.getEventTime();
                    trayX += trayX < 0 || trayX > trayMax ? step * 0.4f : step;
                    lastX = x; kick(); return true;
                }
                if (sizing != null) { sizeMove(x, y); kick(); return true; }
                lastX = x; dragY = y;
                if (drag != null && moved) dragMove(x, y);
                kick();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (onApp) { onApp = false; if (e.getActionMasked() == MotionEvent.ACTION_UP) { tick(); openApp(); } return true; }
                if (onSearch) { onSearch = false; if (e.getActionMasked() == MotionEvent.ACTION_UP) { tick(); openSearch(); } return true; }
                boolean tap = !moved && !eaten && e.getActionMasked() == MotionEvent.ACTION_UP;
                Tile d = drag; drag = null; edgeAt = 0;
                if (sizing != null) { sizing.pop.v += 4; sizing = null; tick(); save(); }
                if (d != null) { d.press.target = 1; if (tap) resize(d); }
                else if (tap && trayDrag) { Tile q = at(tray, x, y); if (q != null) insert(q); }
                else if (tap && other.contains(x, y)) { tick(); host.goPage(-1); }
                else if (tap && reset.contains(x, y)) { load(DEFAULT); pack(false); tick(); save(); host.goPage(0); }
                else if (tap) setEdit(false);
                if (trayDrag && (!moved || e.getEventTime() - trayT > 90)) trayV = 0; // held still before letting go
                trayDrag = eaten = false;
                kick();
                return true;
        }
        return true;
    }
    private void dragMove(float x, float y) {
        // screen position back to grid units
        float s = gridScale(), cx = getWidth() / 2f;
        drag.x.snap(((x - grabX - cx) / s + cx - x0) / u);
        drag.y.snap(((y - grabY - 46 * u) / s - y0) / u);
        pack(false); // restores this tile's home as its spring target
        long now = SystemClock.uptimeMillis();
        // holding a tile at the side carries it to the next page
        int dir = x > getWidth() - 34 * u ? 1 : x < 34 * u ? -1 : 0;
        if (dir == 0) edgeAt = 0;
        else {
            if (edgeAt == 0) edgeAt = now;
            if (now - edgeAt > 420) { edgeAt = now + 350; carry(host.right() ? dir : -dir); }
            return;
        }
        if (now - movedAt < 140) return;
        float gx = ((x - cx) / s + cx - x0) / u, gy = ((y - 46 * u) / s - y0) / u;
        int col = Math.max(0, Math.min(3, (int) ((gx - 1) / 120.4f))), row = Math.max(0, Math.min(ROWS - 1, (int) ((gy - TOP + 12) / PITCH)));
        Tile over = null;
        for (Tile t : grid) if (t.page == drag.page && row >= t.row && row < t.row + t.rows() && col >= t.col && col < t.col + t.cols()) over = t;
        if (over == drag) return;
        int from = grid.indexOf(drag), to = over == null ? grid.size() - 1 : grid.indexOf(over);
        if (from == to) return;
        grid.remove(from); grid.add(to, drag);
        if (pack(false)) { movedAt = now; buzz(HapticFeedbackConstants.CLOCK_TICK); }
        else { grid.remove(drag); grid.add(from, drag); pack(false); }
    }
    private long edgeAt; private float dragY; private boolean onSearch, onApp;
    private void openApp() {
        setEdit(false);
        sys.start(new android.content.Intent(getContext(), MainActivity.class));
        hide();
    }
    void carry(int dir) {
        int from = drag.page, to = from + dir;
        if (to < 0 || to >= pages()) return;
        int i = grid.indexOf(drag);
        grid.remove(drag); grid.add(drag); drag.page = to;
        if (pack(false)) host.goPage(to);
        else { grid.remove(drag); grid.add(i, drag); drag.page = from; pack(false); say("That page is full"); }
    }
    /** A tap steps to the next size that fits. */
    void resize(Tile t) {
        int[][] all = t.sizes(); int cw = t.cw, ch = t.ch, now = 0;
        for (int i = 0; i < all.length; i++) if (all[i][0] == cw && all[i][1] == ch) now = i;
        for (int n = 1; n < all.length; n++) {
            t.size(all[(now + n) % all.length]);
            if (pack(false)) { t.pop.v += 5; tick(); save(); return; }
        }
        t.cw = cw; t.ch = ch; pack(false); say("No room on this page");
    }
    void remove(Tile t) {
        grid.remove(t); t.shown = false; t.size(t.sizes()[0]); tray.add(0, t); pack(false); tick(); save();
    }
    void insert(Tile t) {
        grid.add(t);
        int p = host.at(), last = pages();
        t.page = p;
        while (!pack(false)) if (++p < last) t.page = p; else { grid.remove(t); say("All pages are full"); return; }
        if (p != host.at()) host.goPage(p);
        tray.remove(t); t.shown = true;
        t.x.snap(t.x.target); t.y.snap(t.y.target); t.w.snap(t.w.target); t.h.snap(t.h.target);
        t.press.snap(0.2f); t.press.target = 1;
        tick(); save();
    }
    private void say(String s) {
        note = s; noteUntil = SystemClock.uptimeMillis() + 2200;
        buzz(HapticFeedbackConstants.REJECT);
        kick();
    }
    Tile find(int id) { for (Tile t : all) if (t.id == id) return t; return null; }
    int count() { return grid.size(); }
    Tile dragged() { return drag; }

    private void tapped(Tile t, float x, float y) {
        tick();
        if (t.slider()) return;
        if (t.id == MEDIA) { mediaTap(t, x, y); return; }
        if (t.id == CLOCK) { if (!sys.tap(Sys.ALARM)) hide(); return; }
        if (t.id >= Ext.BASE) { tapOther(t); return; }
        // on a wide tile the text opens the menu, the icon switches
        if (t.wide() && (t.id == Sys.WIFI || t.id == Sys.BT) && (t.ch > 1 ? y > t.r.centerY() : x > t.r.left + 92 * u) && !UnlockActivity.locked(getContext())) {
            host.menu(t.id == Sys.BT); return;
        }
        boolean want = !t.on;
        t.pop.v += 9; push(t);
        if (sys.tap(t.id)) {
            t.on = want; t.hold = SystemClock.uptimeMillis() + (t.id == Sys.RINGER || t.id == Sys.TIMEOUT ? 0 : 2500);
            refresh();
        } else hide();
    }

    private void mediaTap(Tile t, float x, float y) {
        RectF r = t.r;
        try {
            if (y > r.top + r.height() * 0.70f) {
                if (media == null) return;
                float f = (x - r.left) / r.width();
                MediaController.TransportControls k = media.getTransportControls();
                if (f < 0.36f) k.skipToPrevious();
                else if (f > 0.64f) k.skipToNext();
                else { if (playing) k.pause(); else k.play(); playing = !playing; t.pop.v += 9; }
            } else if (y < r.top + r.height() * 0.38f && x > r.right - r.width() * 0.4f) {
                sys.screen(Sys.MIRROR); hide();
            } else if (media != null) {
                final MediaController m = media;
                UnlockActivity.first(getContext(), () -> {
                    try {
                        if (m.getSessionActivity() != null) m.getSessionActivity().send();
                        else sys.start(getContext().getPackageManager().getLaunchIntentForPackage(m.getPackageName()));
                    } catch (Exception ignored) { }
                });
                hide();
            }
        } catch (Exception ignored) { }
    }
}
