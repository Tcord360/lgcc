package com.glasscenter.app;

import android.os.SystemClock;
import android.app.Notification;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.service.notification.StatusBarNotification;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import java.util.*;

/** Clock, date and a list of glass notification cards. */
final class NotifPanel extends Panel {
    static final class Card { float out; int soft; boolean again, veiled; 
        StatusBarNotification s;
        String app, key; CharSequence title, body; Bitmap icon;
        List<Notification.Action> actions = new ArrayList<>();
        boolean expanded, gone, past; long when; boolean fixed;
        final Spring act = new Spring(0, 500, 18);
        final Spring x = new Spring(0, 380, 32), h = new Spring(0, 320, 30), y = new Spring(-9999, 320, 30);
        StaticLayout shortL, longL;
        final Arrival in = new Arrival();
        /** Icon, words and buttons, drawn once. The glass under them is worked out live. */
        final RenderNode face = new RenderNode("card"); int sig;
        final RectF r = new RectF(); final List<RectF> buttons = new ArrayList<>();
        /** Set on the card that stands for a run of notifications from one app. */
        List<StatusBarNotification> group; boolean open;
    }
    /** A run longer than this from one app is put together. */
    static final int RUN = 3;
    /** The notifications of the groups that were tapped open. */
    private final Set<String> opened = new HashSet<>();
    /** While a group folds up, the cards below travel far; on the app's own bounce they would overshoot by as much. */
    private long calmUntil;
    /** Cleared or snoozed with their group. The system takes them one at a time, so they are kept from showing again meanwhile. */
    private final Set<String> cleared = new HashSet<>();
    private static String mark(StatusBarNotification s) { return s.getKey() + "@" + s.getPostTime(); }

    /** How one thing comes in: where it is on its way, and its size, which settles a touch later. Same feel as the buttons. */
    static final class Arrival {
        final Spring go = new Spring(0, 1, 1), size = new Spring(0, 1, 1); float held;
        void snap(float at) { go.snap(at); size.snap(at); held = at; }
        float fade() { return clamp(go.x * 1.7f - 0.12f); }
    }
    private final Arrival clockIn = new Arrival(), clearIn = new Arrival();
    private float since, ripple = 1;
    static int drawn;
    /** Puts everything at the same point of its arrival, without motion. */
    @Override void flight(float at) { for (Card c : cards) c.in.snap(at); clockIn.snap(at); clearIn.snap(at); since = at < 1 ? 0 : 1; ran(at); }
    private boolean arrive(Arrival a, float place, float dt) {
        Anim anim = moving();
        float d = anim != null ? anim.delay(place, (int) place, 0, 4, 1) : place * ripple, o = host.open.x, at = timed(d);
        if (!Float.isNaN(at)) { a.go.snap(at); a.size.snap(at); a.held = at; return false; }
        float late = Math.min(0.35f, 0.028f * d);
        float to = host.closing ? o : !host.dragging ? 1 : o < 1 ? Math.max(0, (o - late) / (1 - late)) : 1 + (o - 1) * (0.6f + 0.14f * place);
        if (since < 0.017f * d / speed) to = Math.min(to, a.held); else a.held = to;
        float hand = handTarget(d);
        if (!Float.isNaN(hand)) to = a.held = hand;
        if (host.closing) { a.go.tune(1100 * speed, 1); a.size.tune(1100 * speed, 1); }
        else { a.go.tune((330 - 9 * d) * speed, 0.35f + 0.65f * bounce); a.size.tune((270 - 7 * d) * speed, 0.22f + 0.65f * bounce); }
        a.go.target = a.size.target = to;
        return a.go.step(dt) | a.size.step(dt);
    }

    private final List<Card> cards = new ArrayList<>();
    private final TextPaint bodyPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF clear = new RectF(), t = new RectF();
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private float scroll, fling, max, listTop, downX, downY, lastX, lastY, vx, vy;
    private long lastT;
    static final String[] SWIPES = {"Nothing", "Clear", "Open", "Expand", "Snooze 1 h", "Mark read"};
    private static final int[] SWIPE_ICONS = {0, R.drawable.ic_close, R.drawable.ic_open, R.drawable.ic_expand, R.drawable.ic_snooze, R.drawable.ic_done};
    private final Clock clock = new Clock();
    private float rad, gap, fill; private int lines, right, left;
    private float over; // how far the finger is past the top of the list
    private int mode; // 0 none, 1 scroll, 2 swipe card, 3 pull panel
    private boolean longDone;
    private Card hit;

    NotifPanel(Context c) { super(c); }

    // ---- the notification page in edit mode: place or remove the clock, and set where notifications appear ----
    private boolean editing, shown;
    private float clockX, clockY, clockH, startX, startY, startTop, startBottom;
    /** Where notifications may appear, in thousandths of the height. top 0 means: right below the clock. */
    private int areaTop, areaBottom = 1000;
    private static final int NONE = 0, CLOCK_DRAG = 1, TOP_DRAG = 2, BOTTOM_DRAG = 3, AREA_DRAG = 4, BUTTON = 5;
    private int grabbed;
    private final RectF bHide = new RectF(), bDone = new RectF(), bReset = new RectF(), bOther = new RectF(), area = new RectF();
    private float clockUnit() { return getWidth() / 494f; }
    private float clockBase() { return Math.max(below(), 34 * clockUnit()); }
    private void placeList() {
        float k = clockUnit();
        listTop = areaTop > 0 ? areaTop * getHeight() / 1000f : shown ? clockBase() + clockY * k + clockH + 26 * k : clockBase() + 8 * k;
    }
    private float listBottom() { return areaBottom * getHeight() / 1000f; }
    private void readClock() {
        Context q = getContext();
        shown = Prefs.raw(q, "clockshow") == 1; clockX = Prefs.raw(q, "clockx"); clockY = Prefs.raw(q, "clocky");
        areaTop = Prefs.raw(q, "listtop"); areaBottom = Prefs.raw(q, "listbottom");
        clockH = clock.setup(q, getWidth());
        placeList();
    }
    private void saveClock() {
        Prefs.of(getContext()).edit().putInt("clockshow", shown ? 1 : 0).putInt("clockx", Math.round(clockX)).putInt("clocky", Math.round(clockY))
            .putInt("listtop", areaTop).putInt("listbottom", areaBottom).apply();
    }
    void edit(boolean on) {
        if (editing == on) return;
        editing = on; grabbed = NONE; removeCallbacks(longPress); hit = null; mode = 0;
        if (on) { scroll = 0; fling = 0; } else { saveClock(); placeList(); }
        kick();
    }
    /** The area gets its own place the first time anything is moved, so the clock and the list no longer drag each other. */
    private void fixArea() { if (areaTop == 0) areaTop = Math.max(1, Math.round(listTop * 1000 / getHeight())); }
    private void drag(float dx, float dy) {
        float k = clockUnit(), h = getHeight();
        int by = Math.round(dy * 1000 / h), least = 150, highest = Math.round(clockBase() * 1000 / h);
        if (grabbed == CLOCK_DRAG) {
            float half = clock.width(true) / k / 2;
            int align = Prefs.raw(getContext(), "clockalign");
            float mid = align == 0 ? 26 + half : align == 1 ? 247 : 468 - half;
            clockX = Math.max(half + 8 - mid, Math.min(486 - half - mid, startX + dx / k));
            clockY = Math.max(0, Math.min((h - clockBase() - clockH - 20 * k) / k, startY + dy / k));
        } else if (grabbed == TOP_DRAG) areaTop = Math.max(highest, Math.min(areaBottom - least, (int) startTop + by));
        else if (grabbed == BOTTOM_DRAG) areaBottom = Math.max(areaTop + least, Math.min(1000, (int) startBottom + by));
        else if (grabbed == AREA_DRAG) {
            int move = Math.max(highest - (int) startTop, Math.min(1000 - (int) startBottom, by));
            areaTop = (int) startTop + move; areaBottom = (int) startBottom + move;
        }
        placeList();
        kick();
    }
    /** The area's handles as shown: clear of the screen edge, where a swipe belongs to the phone. */
    private float shownBottom() { return Math.min(listBottom(), getHeight() - 70 * clockUnit()); }
    private void paintEditor(Canvas c, float a) {
        float k = clockUnit(), w = getWidth(), y = Math.max(top, 30 * k) + 22 * k, x = shift;
        area.set(12 * k + x, listTop, w - 12 * k + x, shownBottom());
        glass.shape(c, area, 30 * k, WHITE, 0.08f, a);
        center(c, "Notifications appear here", w / 2 + x, area.centerY(), 19 * k, w - 60 * k, 0xE6FFFFFF, a, true);
        center(c, "Drag the edges to size it", w / 2 + x, area.centerY() + 28 * k, 16 * k, w - 60 * k, 0xB3FFFFFF, a, false);
        t.set(w / 2 - 40 * k + x, area.top - 5 * k, w / 2 + 40 * k + x, area.top + 5 * k);
        glass.shape(c, t, 5 * k, WHITE, 0.95f, a);
        t.offset(0, area.bottom - area.top);
        glass.shape(c, t, 5 * k, WHITE, 0.95f, a);
        bReset.set(20 * k + x, y - 21 * k, 112 * k + x, y + 21 * k); bDone.set(w - 112 * k + x, y - 21 * k, w - 20 * k + x, y + 21 * k);
        bHide.set(w / 2 - 100 * k + x, y - 21 * k, w / 2 + 100 * k + x, y + 21 * k);
        bOther.set(w / 2 - 80 * k + x, getHeight() - 60 * k, w / 2 + 80 * k + x, getHeight() - 20 * k);
        glass.shape(c, bReset, 21 * k, WHITE, 0.10f, a); glass.shape(c, bHide, 21 * k, WHITE, 0.14f, a);
        glass.shape(c, bDone, 21 * k, WHITE, 0.88f, a); glass.shape(c, bOther, 20 * k, WHITE, 0.14f, a);
        center(c, "Reset", bReset.centerX(), y + 6.5f * k, 18 * k, 0, WHITE, a, true);
        center(c, shown ? "Remove clock" : "Add clock", bHide.centerX(), y + 6.5f * k, 18 * k, 0, WHITE, a, true);
        center(c, "Done", bDone.centerX(), y + 6.5f * k, 18 * k, 0, 0xFF1C1C1E, a, true);
        center(c, "Controls", bOther.centerX(), bOther.centerY() + 6 * k, 17 * k, 0, WHITE, a, true);
    }
    private boolean editTouch(MotionEvent e) {
        float x = e.getX(), y = e.getY(), k = clockUnit();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x; downY = y; startX = clockX; startY = clockY;
                startTop = areaTop > 0 ? areaTop : listTop * 1000 / getHeight(); startBottom = areaBottom;
                float ct = clockBase() + clockY * k;
                grabbed = bReset.contains(x, y) || bHide.contains(x, y) || bDone.contains(x, y) || bOther.contains(x, y) ? BUTTON
                    : Math.abs(y - listTop) < 34 * k ? TOP_DRAG : Math.abs(y - shownBottom()) < 34 * k ? BOTTOM_DRAG
                    : shown && y > ct - 12 * k && y < ct + clockH + 12 * k ? CLOCK_DRAG : y > listTop && y < shownBottom() ? AREA_DRAG : NONE;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (grabbed != NONE && grabbed != BUTTON && Math.hypot(x - downX, y - downY) > slop) { fixArea(); drag(x - downX, y - downY); }
                return true;
            case MotionEvent.ACTION_UP:
                if (grabbed == BUTTON) {
                    if (bHide.contains(x, y)) { tick(); fixArea(); shown = !shown; placeList(); saveClock(); }
                    else if (bReset.contains(x, y)) { tick(); shown = true; clockX = clockY = 0; areaTop = 0; areaBottom = 1000; placeList(); saveClock(); }
                    else if (bDone.contains(x, y)) { tick(); host.controls.setEdit(false); }
                    else if (bOther.contains(x, y)) { tick(); host.goPage(0); }
                } else if (grabbed != NONE) saveClock();
                grabbed = NONE; kick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                grabbed = NONE; saveClock();
                return true;
        }
        return true;
    }
    @Override boolean back() { if (editing) { host.controls.setEdit(false); return true; } return false; }

    private Card card() {
        Card k = new Card();
        k.x.tune(300, Math.min(0.95f, bounce + 0.15f)); k.h.tune(260, bounce); k.y.tune(260, bounce);
        return k;
    }

    @Override float unit(int w, int h) { return w / 494f * Prefs.notifScale(getContext()); }
    @Override boolean canPage(float x, float y) { return editing ? grabbed == NONE || grabbed == AREA_DRAG : hit == null; }

    @Override void arrange(int w, int h) {
        Context q = getContext();
        loadAnims(2);
        rad = 57 * Prefs.get(q, "nround"); gap = 30 * Prefs.get(q, "ngap"); fill = 0.4f * Prefs.get(q, "nfill"); lines = Prefs.raw(q, "nlines");
        ripple = Prefs.get(q, "ripple") * 2;
        right = Prefs.raw(q, "swiperight"); left = Prefs.raw(q, "swipeleft");
        readClock();
        if (cards.isEmpty() && !host.demo && !host.lazy) load(NotifService.list());
        float y = 0;
        for (Card c : cards) {
            c.shortL = c.longL = null;
            float ch = measure(c); c.y.snap(y); c.h.snap(ch);
            if (!c.gone) y += ch + gap * u;
        }
    }
    /** Invented messages for the preview in the app. */
    void demo() {
        cards.clear();
        String[][] m = {{"Messages", "Alex", "Lunch at one? I can move it if that is too late for you, just let me know before eleven so I can call the place."}, {"Calendar", "Dentist", "Tomorrow at 10:30"}, {"Parcels", "Out for delivery", "Arrives between 14:00 and 16:00"}};
        for (int i = 0; i < 3; i++) {
            Card c = card(); c.app = m[i][0]; c.title = m[i][1]; c.body = m[i][2]; c.key = "demo" + i; c.fixed = true;
            c.when = System.currentTimeMillis() - (i * 47 + 2) * 60000L; cards.add(c);
        }
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!host.demo) NotifService.changed = () -> post(() -> { load(NotifService.list()); kick(); });
    }
    @Override protected void onDetachedFromWindow() {
        if (!host.demo) NotifService.changed = null;
        removeCallbacks(longPress);
        for (Card k : cards) k.face.discardDisplayList();
        super.onDetachedFromWindow();
    }

    /** Names and icons of apps, kept between openings. */
    private static final Map<String, Object[]> APPS = new HashMap<>();
    /** The app's name and icon, or nulls if the phone won't say. */
    private Object[] app(String pkg) {
        Object[] known = APPS.get(pkg);
        if (known != null) return known;
        try {
            PackageManager pm = getContext().getPackageManager();
            String name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
            Drawable d = pm.getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 144, 144); d.draw(new Canvas(b)); b.setHasMipMap(true);
            known = new Object[]{name, b};
            APPS.put(pkg, known);
            return known;
        } catch (Exception e) { return new Object[]{pkg, null}; }
    }

    void load(List<StatusBarNotification> all) {
        Map<String, Card> old = new HashMap<>();
        for (Card c : cards) old.put(c.key, c);
        List<Card> next = new ArrayList<>();
        List<StatusBarNotification> l = new ArrayList<>();
        for (StatusBarNotification s : all) if (!cleared.contains(mark(s))) l.add(s);
        Map<String, Integer> groups = new HashMap<>();
        for (int from = 0, to; from < l.size(); from = to) {
            String pkg = l.get(from).getPackageName();
            for (to = from + 1; to < l.size() && l.get(to).getPackageName().equals(pkg); ) to++;
            List<StatusBarNotification> run = l.subList(from, to);
            if (run.size() > RUN) {
                String key = "group:" + pkg + ":" + groups.merge(pkg, 1, Integer::sum);
                boolean open = false;
                for (StatusBarNotification s : run) open |= opened.contains(s.getKey());
                if (open) for (StatusBarNotification s : run) opened.add(s.getKey()); // new ones join an open group
                Card g = old.get(key);
                if (g == null) { g = card(); g.key = key; }
                if (!g.gone) {
                    Object[] known = app(pkg);
                    g.group = new ArrayList<>(run); g.open = open; g.when = run.get(0).getPostTime();
                    g.app = known[0] + (open ? " \u00b7 tap to close" : ""); g.icon = (Bitmap) known[1];
                    g.title = run.size() + " notifications"; g.body = ""; g.shortL = g.longL = null;
                    next.add(g);
                } else g.again = true; // still on its way out: made again once it has gone
                if (!open) continue;
            }
            for (StatusBarNotification s : run) {
                Card c = old.get(s.getKey());
                if (c != null && c.gone) { c.again |= c.s != s; continue; }
                if (c == null) { c = card(); c.key = s.getKey(); }
                boolean veil = UnlockActivity.veiled(getContext(), s);
                if (c.s != s || c.veiled != veil) {
                    c.veiled = veil;
                    Notification n = s.getNotification();
                    c.s = s; c.when = s.getPostTime(); c.fixed = !s.isClearable(); c.shortL = c.longL = null;
                    Object[] known = app(s.getPackageName());
                    c.app = (String) known[0]; c.icon = (Bitmap) known[1];
                    c.title = str(n.extras.getCharSequence(Notification.EXTRA_TITLE));
                    CharSequence big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
                    c.body = str(big != null ? big : n.extras.getCharSequence(Notification.EXTRA_TEXT));
                    c.actions.clear();
                    if (veil) { c.title = "Content hidden"; c.body = ""; }
                    else if (n.actions != null) for (Notification.Action a : n.actions)
                        if (a.title != null && a.actionIntent != null && c.actions.size() < 3) c.actions.add(a);
                }
                next.add(c);
            }
        }
        // a card that just left the list still finishes its way out; one its app took back fades where it is
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i);
            if (next.contains(c) || c.out >= 1 || c.key.startsWith("demo")) continue;
            if (!c.gone) { c.gone = true; c.x.target = 0; if (hit == c) { hit = null; mode = 0; } }
            next.add(Math.min(i, next.size()), c);
        }
        cards.clear(); cards.addAll(next);
    }
    private static String str(CharSequence s) { return s == null ? "" : s.toString().trim(); }

    private float width() { return Math.min(getWidth() * 0.947f, 760 * u); }

    private float measure(Card c) {
        float tw = width() - 104 * u;
        if (c.shortL == null) {
            bodyPaint.setTextSize(18.5f * u);
            c.shortL = layout(c.body, tw, Math.max(1, lines)); c.longL = layout(c.body, tw, 14);
        }
        float h = 73 * u;
        StaticLayout l = c.expanded ? c.longL : c.shortL;
        if (c.body.length() > 0 && (c.expanded || lines > 0)) h += l.getHeight() + 6 * u;
        if (c.expanded && !c.actions.isEmpty()) h += 62 * u;
        return Math.max(h, 92 * u);
    }
    private StaticLayout layout(CharSequence s, float w, int lines) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), bodyPaint, Math.max(1, (int) w)).setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2 * u, 1).setIncludePad(false).build();
    }

    @Override boolean animate(float dt) {
        since = host.dragging || host.closing ? 9 : since > 8 ? 0 : since + dt;
        boolean more = !host.dragging && !host.closing && since < 0.35f;
        more |= runClock(dt);
        more |= arrive(clockIn, 0, dt);
        int n = 0;
        for (Card c : cards) more |= arrive(c.in, Math.min(9, 1.1f * ++n), dt); // top to bottom, one after another
        more |= arrive(clearIn, Math.min(9, 1.1f * n + 1), dt);
        if (mode != 1 && fling != 0) {
            scroll += fling * dt; fling *= (float) Math.exp(-3.5f * dt);
            if (Math.abs(fling) < 20) fling = 0;
            more = true;
        }
        if (mode != 1 && scroll < 0) { if (fling < 0) host.unspread(Math.min(1400 * u, -fling * 0.5f)); scroll = 0; fling = 0; } // a flick into the top bounces
        if (mode != 1 && scroll > max) {
            float to = scroll < 0 ? 0 : max;
            scroll += (to - scroll) * (1 - (float) Math.exp(-14 * dt)); fling *= 0.6f;
            if (Math.abs(to - scroll) < 0.5f) scroll = to;
            more = true;
        }
        float y = 0; int after = 0; boolean seen = false, reload = false; // cards below a leaving one close the gap one after another
        float springy = SystemClock.uptimeMillis() < calmUntil ? Math.max(0.9f, bounce) : bounce;
        for (Iterator<Card> i = cards.iterator(); i.hasNext(); ) {
            Card c = i.next();
            float h = measure(c);
            if (c.y.x == -9999) { c.y.snap(y); c.h.snap(h); }
            c.y.target = y; c.h.target = h;
            if (c.gone) { c.out = Math.min(1, c.out + dt / 0.30f); more = true; if (springy > bounce) c.y.tune(260, springy); }
            else { after = seen ? after + 1 : 0; c.y.tune(Math.max(130, 260 - 16 * after) * Prefs.speed(getContext()), springy); }
            seen |= c.gone;
            more |= c.y.step(dt) | c.h.step(dt) | c.act.step(dt);
            if (hit != c || mode != 2) more |= c.x.step(dt);
            if (c.gone && (c.out >= 1 || Math.abs(c.x.x) > getWidth() * 1.05f)) { i.remove(); if (c.again) reload = true; more = true; continue; }
            if (!c.gone) y += h + gap * u;
        }
        if (reload && !host.demo) load(NotifService.list()); // it was posted anew while the old one was leaving
        max = Math.max(0, listTop + y + (areaBottom < 1000 ? 0 : 110 * u) - listBottom());
        return more;
    }

    @Override void paint(Canvas c, float a) {
        float shift = this.shift + host.leanX(), scroll = this.scroll - host.leanY();
        float cx = getWidth() / 2f;
        float out = leaveFade(a);
        Anim anim = moving();
        // with an area of its own the clock stays put, and cards are only seen inside the area
        float still = areaTop > 0 || editing ? 0 : scroll, from = areaTop > 0 ? listTop : 0, to = listBottom();
        if (shown) {
            float y = clockBase() + clockY * clockUnit() - still, x = shift + clockX * clockUnit(), seen = out * (1 - clamp(still / (80 * u)));
            if (anim == null) clock.draw(c, this, y + (clockIn.go.x - 1) * 44 * u, x, clockIn.fade() * seen);
            else {
                c.save();
                float fade = carry(c, anim, clockIn, cx, y + clockH / 2);
                clock.draw(c, this, y, x, fade * seen);
                c.restore();
            }
        }
        if (editing) { paintEditor(c, a); return; }
        boolean boxed = areaTop > 0 || areaBottom < 1000;
        if (boxed) { c.save(); c.clipRect(0, from, getWidth(), areaBottom < 1000 ? to : getHeight()); }

        float w = width(), kx = host.cornerRight() ? 0 : getWidth(); // the corner across from the controls
        int i = 0;
        for (Card k : cards) {
            float q = k.in.go.x, away = 1 - q, h = k.h.x;
            float mx = cx + k.x.x + shift * (1 + 0.02f * Math.min(++i, 8)), my = listTop + k.y.x - scroll + h / 2 + host.spread.x * u * (0.10f + 0.17f * Math.min(i - 1, 9));
            float px = mx + (kx - cx) * 0.13f * away, py = my - (Math.max(0, my) * 0.07f + 34 * u) * away;
            float z = k.in.size.x < 1 ? 0.80f + 0.20f * Math.max(0, k.in.size.x) : 1 + (k.in.size.x - 1) * 0.45f;
            // on its way out a card shrinks, blurs and fades while it glides on
            float spin = 0, made = -1;
            if (anim != null) {
                float n = clockUnit();
                anim.pose(q, k.in.size.x, mx / n, my / n, 247, getHeight() / n / 2, pose);
                px = mx + pose[0] * n; py = my + pose[1] * n; z = pose[2]; spin = pose[3]; made = pose[4];
            }
            float gone = k.out * k.out * (3 - 2 * k.out);
            z *= 1 - 0.16f * gone;
            k.r.set(px - w * z / 2, py - h * z / 2, px + w * z / 2, py + h * z / 2);
            if (k.r.bottom < 0 || k.r.top > getHeight() || k.r.right < 0 || k.r.left > getWidth()) continue;
            // cards fade as they slide under the top edge
            float show = (made < 0 ? k.in.fade() : made) * out * clamp(((made < 0 ? k.r.bottom : my + h / 2) - Math.max(top, from)) / (70 * u))
                * (areaBottom < 1000 ? clamp((to - (made < 0 ? k.r.top : my - h / 2)) / (70 * u)) : 1);
            if (show <= 0.004f) continue;
            behind(c, k, show, cx - w / 2 + shift, w);
            show *= Math.max(0, 1 - 0.8f * Math.abs(k.x.x) / getWidth()) * (1 - gone);
            if (show <= 0.004f) continue;
            c.save();
            if (spin != 0) c.rotate(spin, px, py);
            glass.shape(c, k.r, rad * u * z, WHITE, fill, show);
            c.restore();
            record(k, w, h);
            k.face.setRotationZ(spin);
            k.face.setTranslationX(px - w / 2); k.face.setTranslationY(py - h / 2);
            k.face.setScaleX(z); k.face.setScaleY(z); k.face.setAlpha(show);
            int soft = Math.round(gone * 9);
            if (soft != k.soft) { k.soft = soft; float b = soft * 1.6f * u; k.face.setRenderEffect(soft == 0 ? null : RenderEffect.createBlurEffect(b, b, Shader.TileMode.DECAL)); }
            c.drawRenderNode(k.face);
        }
        if (boxed) c.restore();
        if (cards.isEmpty()) {
            center(c, NotifService.self == null ? "Turn on notification access in Glass Center" : "No notifications",
                cx + shift, listTop + 60 * u + (clearIn.go.x - 1) * 44 * u, 21 * u, getWidth() - 40 * u, 0xB3FFFFFF, clearIn.fade() * out, false);
            clear.setEmpty();
        } else {
            float b = Math.min(getWidth() / 494f, getHeight() / 1130f), by = getHeight() - 58 * b, bx = getWidth() - 48 * b + shift;
            float z = 25 * b * (clearIn.size.x < 1 ? 0.6f + 0.4f * Math.max(0, clearIn.size.x) : 1 + (clearIn.size.x - 1) * 0.6f), ca = clearIn.fade() * out;
            c.save();
            if (anim != null) { z = 25 * b; ca = carry(c, anim, clearIn, bx, by) * out; }
            clear.set(bx - z, by - z, bx + z, by + z);
            glass.shape(c, clear, z, WHITE, 0.10f, ca);
            icon(c, R.drawable.ic_close, bx, by, 1.08f * z, WHITE, ca);
            c.restore();
        }
    }
    private final float[] pose = new float[5];
    /** Moves the canvas the way a hand-made animation has this thing, centred at x, y; returns its opacity. */
    private float carry(Canvas c, Anim anim, Arrival in, float x, float y) {
        float n = clockUnit();
        anim.pose(in.go.x, in.size.x, x / n, y / n, 247, getHeight() / n / 2, pose);
        c.translate(pose[0] * n, pose[1] * n);
        c.rotate(pose[3], x, y);
        c.scale(pose[2], pose[2], x, y);
        return pose[4];
    }
    /** Draws a card's contents again only when they changed. Positions inside are counted from the card's own corner. */
    private void record(Card k, float w, float h) {
        String when = ago(System.currentTimeMillis() - k.when);
        int sig = Objects.hash(k.title, k.body, k.app, k.icon, k.expanded, k.actions.size(), Math.round(w), Math.round(h * 2), u, lines, rad, when);
        if (sig == k.sig && k.face.hasDisplayList()) return;
        k.sig = sig; drawn++;
        k.face.setPosition(0, 0, (int) Math.ceil(w), (int) Math.ceil(h));
        k.face.setPivotX(w / 2); k.face.setPivotY(h / 2);
        local.set(0, 0, w, h);
        contents(k.face.beginRecording(), k, local, when);
        k.face.endRecording();
    }
    private final RectF local = new RectF();
    /** Where a card's button is on screen right now. */
    private static boolean onButton(Card k, RectF q, float x, float y) { return q.contains(x - k.r.left, y - k.r.top); }

    private int action(Card k) { return k.x.x > 0 ? right : left; }
    /** The action's icon in the space the card leaves behind; it grows once letting go would trigger it. */
    private void behind(Canvas c, Card k, float a, float x0, float w) {
        int act = action(k); float d = Math.abs(k.x.x);
        if (act == 0 || d < 8 * u || k.gone) return;
        float s = clamp(d / (70 * u)) * (0.8f + 0.35f * k.act.x), z = 27 * u * s;
        float cx = k.x.x > 0 ? x0 + Math.min(d / 2, 48 * u) : x0 + w - Math.min(d / 2, 48 * u), cy = k.r.centerY();
        t.set(cx - z, cy - z, cx + z, cy + z);
        glass.shape(c, t, z, WHITE, 0.08f + 0.78f * clamp(k.act.x), a);
        icon(c, SWIPE_ICONS[act], cx, cy, 30 * u * s, k.act.x > 0.5f ? 0xFF1C1C1E : WHITE, a);
    }
    private void contents(Canvas c, Card k, RectF r, String when) {
        final float a = 1;
        clip.rewind(); clip.addRoundRect(r, rad * u, rad * u, Path.Direction.CW);
        c.save(); c.clipPath(clip);
        float ix = r.left + 18 * u, iy = r.top + 20 * u, is = 52 * u;
        if (k.icon != null) {
            t.set(ix, iy, ix + is, iy + is);
            pic.setAlpha((int) (255 * a)); c.drawBitmap(k.icon, null, t, pic);
        } else {
            bodyPaint.setColor(0xFFE6E6E8); bodyPaint.setAlpha((int) (255 * a));
            c.drawRoundRect(ix, iy, ix + is, iy + is, 15 * u, 15 * u, bodyPaint);
            icon(c, R.drawable.ic_notifications, ix + is / 2, iy + is / 2, 32 * u, 0xFF2B2C2F, a);
        }
        float tx = r.left + 84 * u, tw = r.right - tx - 20 * u;
        text.setTypeface(Typeface.DEFAULT); text.setTextSize(16 * u);
        float ww = text.measureText(when);
        label(c, when, r.right - 20 * u - ww, r.top + 34 * u, 16 * u, 0, 0xA6FFFFFF, a, false);
        label(c, k.app, tx, r.top + 34 * u, 16 * u, tw - ww - 12 * u, 0xB3FFFFFF, a, false);
        label(c, k.title.length() > 0 ? k.title : k.app, tx, r.top + 59 * u, 20 * u, tw, WHITE, a, true);
        StaticLayout l = k.expanded ? k.longL : k.shortL;
        if (l != null && k.body.length() > 0 && (k.expanded || lines > 0)) {
            bodyPaint.setColor(WHITE); bodyPaint.setAlpha((int) (225 * a));
            c.save(); c.translate(tx, r.top + 69 * u); l.draw(c); c.restore();
        }
        k.buttons.clear();
        if (k.expanded && !k.actions.isEmpty()) {
            int n = k.actions.size(); float gap = 10 * u, full = r.width() - 36 * u, bw = (full - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                float bx = r.left + 18 * u + i * (bw + gap), b = r.bottom - 16 * u;
                RectF q = new RectF(bx, b - 44 * u, bx + bw, b);
                k.buttons.add(q);
                bodyPaint.setColor(WHITE); bodyPaint.setAlpha((int) (46 * a));
                c.drawRoundRect(q, 22 * u, 22 * u, bodyPaint);
                text.setTextAlign(Paint.Align.CENTER);
                label(c, k.actions.get(i).title.toString(), q.centerX(), q.centerY() + 6 * u, 17 * u, bw - 14 * u, WHITE, a, true);
                text.setTextAlign(Paint.Align.LEFT);
            }
        }
        c.restore();
    }
    static String ago(long ms) {
        long m = ms / 60000;
        return m < 1 ? "now" : m < 60 ? m + "m" : m < 1440 ? m / 60 + "h" : m / 1440 + "d";
    }

    private final Runnable longPress = this::held;
    private void held() {
        if (mode != 0) return;
        if (hit == null) { // an empty spot or the clock: edit mode, the same one as on the controls
            if (host.demo || UnlockActivity.locked(getContext())) return;
            longDone = true; host.controls.setEdit(true);
            return;
        }
        longDone = true;
        if (hit.group != null) toggle(hit); else hit.expanded = !hit.expanded;
        hit.x.v += 60 * u;
        buzz(HapticFeedbackConstants.LONG_PRESS);
        kick();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (editing) return editTouch(e);
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = x; downY = lastY = y; vx = vy = 0; lastT = e.getEventTime();
                mode = 0; longDone = false; fling = 0; hit = null; over = 0;
                if (!clear.contains(x, y) && y < listBottom() && (areaTop == 0 || y > listTop)) for (Card c : cards) if (!c.gone && c.r.contains(x, y)) { hit = c; break; }
                if (!clear.contains(x, y)) postDelayed(longPress, hit != null ? 480 : 600);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (longDone) return true;
                float dx = x - lastX, dy = y - lastY, dt = Math.max(1, e.getEventTime() - lastT) / 1000f;
                if (mode == 0 && Math.hypot(x - downX, y - downY) > slop) {
                    removeCallbacks(longPress);
                    boolean side = Math.abs(x - downX) > Math.abs(y - downY) * (hit != null ? 0.65f : 1);
                    boolean up = y < downY;
                    // pulling up from the bottom edge, or with nothing left to scroll, closes the panel
                    if (side && hit != null) mode = 2;
                    else if (!side && up && (downY > getHeight() * 0.88f || scroll >= max - 1)) mode = 3;
                    else if (!side) mode = 1;
                    else mode = 4;
                    downY = y;
                }
                vx = 0.6f * vx + 0.4f * dx / dt; vy = 0.6f * vy + 0.4f * dy / dt;
                if (mode == 1) {
                    // at the top the cards are pulled apart instead of just moving down
                    if (over > 0 || (scroll <= 0 && dy > 0)) {
                        over += dy;
                        if (over < 0) { scroll -= over; over = 0; }
                        host.spread(over);
                    } else { scroll -= scroll > max ? dy * 0.4f : dy; if (scroll < 0) { over = -scroll; scroll = 0; host.spread(over); } }
                }
                if (mode == 2) {
                    int act = hit.x.x + dx > 0 ? right : left;
                    hit.x.snap(hit.x.x + dx * (act == 0 ? 0.25f : 1));
                    boolean past = act != 0 && Math.abs(hit.x.x) > getWidth() * 0.2f;
                    if (past != hit.past) { hit.past = past; hit.act.target = past ? 1 : 0; buzz(HapticFeedbackConstants.CLOCK_TICK); }
                }
                if (mode == 3) host.dragTo(Math.min(1.2f, 1 + (y - downY) / (0.55f * getHeight())));
                lastX = x; lastY = y; lastT = e.getEventTime();
                if (mode != 0) kick();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                boolean up2 = e.getActionMasked() == MotionEvent.ACTION_UP;
                int m = mode; mode = 0;
                if (over > 0) { over = 0; host.unspread(0); }
                else if (m == 1) fling = -vy;
                else if (m == 2) {
                    int act = action(hit), dir = hit.x.x < 0 ? -1 : 1;
                    boolean flick = Math.abs(vx) > 420 * u && Math.abs(hit.x.x) > 24 * u && vx * dir > 0;
                    hit.x.target = 0; hit.x.v = vx * 0.5f; hit.act.target = 0;
                    if (up2 && act != 0 && (hit.past || flick)) swiped(hit, act, dir);
                    hit.past = false;
                } else if (m == 3) {
                    if (host.open.x < 0.92f || vy < -300 * u) host.release(-1); else host.release(1);
                } else if (m == 0 && up2 && !longDone) tapped(x, y);
                hit = null; kick();
                return true;
        }
        return true;
    }
    private void toggle(Card g) {
        calmUntil = g.open ? SystemClock.uptimeMillis() + 1200 : 0;
        for (StatusBarNotification s : g.group) if (g.open) opened.remove(s.getKey()); else opened.add(s.getKey());
        if (!host.demo) load(NotifService.list());
        kick();
    }
    /** A swipe on a group does to all of it what it does to one. Opening or expanding it shows what is inside. */
    private void swipedGroup(Card g, int act, int dir) {
        if (act == 2 || act == 3) { toggle(g); return; }
        leave(g, dir);
        for (StatusBarNotification s : g.group) {
            cleared.add(mark(s));
            if (act == 5 && s.getNotification().actions != null) for (Notification.Action a : s.getNotification().actions)
                if (a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) try { a.actionIntent.send(); } catch (Exception ignored) { }
            if (act == 4) NotifService.snooze(s.getKey());
            else if (!s.isClearable()) NotifService.hide(getContext(), s);
            else NotifService.dismiss(s.getKey());
        }
    }
    private void swiped(Card c, int act, int dir) {
        if (c.group != null) { swipedGroup(c, act, dir); return; }
        switch (act) {
            case 1: remove(c, dir); break;
            case 2: openCard(c); break;
            case 3: c.expanded = !c.expanded; break;
            case 4: leave(c, dir); NotifService.snooze(c.key); break;
            case 5:
                for (Notification.Action a : c.actions) if (a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ)
                    try { a.actionIntent.send(); } catch (Exception ignored) { }
                remove(c, dir);
        }
    }
    private void openCard(Card c) {
        if (c.s == null) return;
        Notification n = c.s.getNotification();
        UnlockActivity.first(getContext(), () -> {
            try { if (n.contentIntent != null) n.contentIntent.send(); } catch (Exception ignored) { }
            if ((n.flags & Notification.FLAG_AUTO_CANCEL) != 0) NotifService.dismiss(c.key);
        });
        hide();
    }
    private void leave(Card c, int dir) {
        c.gone = true; c.x.tune(70, 1); c.x.target = dir * getWidth() * 0.8f;
        c.x.v = dir * Math.max(500 * u, Math.min(2600 * u, Math.abs(c.x.v)));
    }
    private void remove(Card c, int dir) {
        if (c.group != null) { swipedGroup(c, 1, dir); return; }
        leave(c, dir);
        if (c.s == null) return;
        if (c.fixed) NotifService.hide(getContext(), c.s); else NotifService.dismiss(c.key);
    }
    private void tapped(float x, float y) {
        if (clear.contains(x, y)) {
            tick();
            // one after another, like a deck being swept off
            int n = 0;
            for (Card c : cards) if (!c.gone) postDelayed(() -> { remove(c, 1); kick(); }, 45L * Math.min(n++, 10));
            return;
        }
        if (hit == null) { hide(); return; }
        tick();
        if (hit.group != null) { toggle(hit); return; }
        for (int i = 0; i < hit.buttons.size(); i++) if (onButton(hit, hit.buttons.get(i), x, y)) {
            Notification.Action a = hit.actions.get(i);
            // a reply needs a keyboard, so those open the app instead
            boolean reply = a.getRemoteInputs() != null && a.getRemoteInputs().length > 0;
            if (!reply && UnlockActivity.locked(getContext())) { UnlockActivity.first(getContext(), () -> { try { a.actionIntent.send(); } catch (Exception ignored) { } }); hide(); return; }
            try { if (!reply) { a.actionIntent.send(); return; } } catch (Exception ignored) { return; }
        }
        openCard(hit);
    }
}
