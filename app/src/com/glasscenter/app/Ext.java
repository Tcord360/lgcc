package com.glasscenter.app;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

/**
 * Controls that belong to other apps. An app offers them through a content provider that answers "list", "tap" and
 * "set"; any other app can at least be opened. Only what the owner added is ever asked or tapped.
 */
final class Ext {
    static final int BASE = 1000;
    static final String ACTION = "com.glasscenter.controls.PROVIDER", MARK = "com.glasscenter.controls";
    private static final int ICON = 192;

    static final class Item {
        int n; boolean app, mono = true, unlock = true, closes; int color = Panel.WHITE;
        /** The provider's authority and the control's id, or for an app its package and activity. */
        String where, id, name, kind = "open";
        boolean toggle() { return kind.equals("toggle"); }
        boolean same(Item o) { return app == o.app && where.equals(o.where) && id.equals(o.id); }
    }
    static final class Live { boolean on, enabled; String status; }
    static final class Answer { boolean ok; String message = ""; PendingIntent open; }
    /** An app in the list of things that can be added. */
    static final class Group { String label; final List<Item> items = new ArrayList<>(); final Map<Item, Bitmap> icons = new HashMap<>(); }

    // ---- what the owner added ----

    private static List<Item> items;
    static synchronized List<Item> items(Context c) {
        if (items == null) {
            items = new ArrayList<>();
            try {
                JSONArray a = new JSONArray(Prefs.of(c).getString("ext", "[]"));
                for (int k = 0; k < a.length(); k++) {
                    JSONObject o = a.getJSONObject(k); Item i = new Item();
                    i.n = o.getInt("n"); i.app = o.getBoolean("app"); i.mono = o.getBoolean("mono"); i.unlock = o.getBoolean("unlock"); i.closes = o.getBoolean("closes");
                    i.color = o.getInt("color"); i.where = o.getString("where"); i.id = o.getString("id"); i.name = o.getString("name"); i.kind = o.getString("kind");
                    items.add(i);
                }
            } catch (JSONException ignored) { }
        }
        return new ArrayList<>(items);
    }
    /** Tests start from the stored text again. */
    static synchronized void reload() { items = null; LIVE.clear(); ICONS.clear(); BUSY.clear(); }
    private static void store(Context c) {
        JSONArray a = new JSONArray();
        try {
            for (Item i : items) a.put(new JSONObject().put("n", i.n).put("app", i.app).put("mono", i.mono).put("unlock", i.unlock).put("closes", i.closes)
                .put("color", i.color).put("where", i.where).put("id", i.id).put("name", i.name).put("kind", i.kind));
        } catch (JSONException ignored) { }
        Prefs.of(c).edit().putString("ext", a.toString()).apply();
    }
    static Item of(Context c, int n) { for (Item i : items(c)) if (i.n == n) return i; return null; }
    static Item added(Context c, Item like) { for (Item i : items(c)) if (i.same(like)) return i; return null; }

    static synchronized Item add(Context c, Item i, Bitmap icon) {
        Item old = added(c, i);
        if (old != null) return old;
        int n = Math.max(BASE, Prefs.of(c).getInt("extnext", BASE)); // numbers are never used twice
        i.n = n; items.add(i);
        Prefs.of(c).edit().putInt("extnext", n + 1).apply();
        if (icon != null) try (OutputStream o = new FileOutputStream(file(c, n))) { icon.compress(Bitmap.CompressFormat.PNG, 100, o); } catch (IOException ignored) { }
        store(c);
        return i;
    }
    /** Forgets everything that isn't in the layout any more. */
    static synchronized void keep(Context c, Set<Integer> used) {
        boolean any = false;
        for (Item i : items(c)) if (!used.contains(i.n)) { items.remove(i); LIVE.remove(i.n); ICONS.remove(i.n); file(c, i.n).delete(); any = true; }
        if (any) store(c);
    }

    private static File file(Context c, int n) { File d = new File(c.getFilesDir(), "ext"); d.mkdirs(); return new File(d, n + ".png"); }
    private static final Map<Integer, Bitmap> ICONS = new ConcurrentHashMap<>();
    /** One-color icons come back as a mask that takes any color, the others as they are. Null if it is gone. */
    static Bitmap icon(Context c, int n) {
        Bitmap b = ICONS.get(n);
        if (b != null) return b;
        Item i = of(c, n);
        b = i == null ? null : BitmapFactory.decodeFile(file(c, n).getPath());
        if (b == null) return null;
        if (i.mono) b = b.extractAlpha();
        b.setHasMipMap(true); ICONS.put(n, b);
        return b;
    }

    // ---- talking to the other app ----

    private static final Map<Integer, Live> LIVE = new ConcurrentHashMap<>();
    private static final Set<String> BUSY = ConcurrentHashMap.newKeySet();
    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "glass-ext"); t.setDaemon(true); return t; });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    static Live live(int n) { return LIVE.get(n); }
    static Uri uri(String authority) { return new Uri.Builder().scheme("content").authority(authority).build(); }

    /** The "unstable" kind of connection: if the other app crashes halfway, only the call fails and not this app. */
    private static Bundle call(Context c, String authority, String method, String arg, Bundle extras) throws Exception {
        ContentProviderClient p = c.getContentResolver().acquireUnstableContentProviderClient(uri(authority));
        if (p == null) throw new IllegalStateException("not there");
        try {
            Bundle b = p.call(method, arg, extras);
            if (b != null) b.setClassLoader(Ext.class.getClassLoader());
            return b;
        } finally { p.close(); }
    }

    /** Asks every app that has a control in use how things are. A slow app only delays itself. */
    static void refresh(Context c, Set<Integer> used, Runnable done) {
        final Context a = c.getApplicationContext() == null ? c : c.getApplicationContext();
        Map<String, List<Item>> by = new HashMap<>();
        for (Item i : items(c)) if (!i.app && (used == null || used.contains(i.n))) by.computeIfAbsent(i.where, k -> new ArrayList<>()).add(i);
        by.forEach((where, list) -> {
            if (!BUSY.add(where)) return;
            POOL.execute(() -> {
                Map<String, Bundle> got = new HashMap<>();
                try {
                    Bundle q = new Bundle(); q.putBoolean("icons", false);
                    for (Bundle b : controls(call(a, where, "list", null, q))) got.put(b.getString("id"), b);
                } catch (Throwable ignored) { }
                for (Item i : list) {
                    Bundle b = got.get(i.id); Live l = new Live();
                    if (b == null) l.status = "Not available";
                    else {
                        try {
                            l.on = b.getBoolean("on"); l.enabled = b.getBoolean("enabled", true); l.status = line(b.getString("status"), 60);
                            i.unlock = b.getBoolean("needsUnlock", true); i.closes = b.getBoolean("closesPanel"); // the newest answer counts
                        } catch (Throwable e) { l.status = "Not available"; }
                    }
                    LIVE.put(i.n, l);
                }
                BUSY.remove(where);
                if (done != null) MAIN.post(done);
            });
        });
    }
    private static List<Bundle> controls(Bundle b) {
        ArrayList<Bundle> l = b == null ? null : b.getParcelableArrayList("controls");
        List<Bundle> out = new ArrayList<>();
        if (l != null) for (Object o : l) if (o instanceof Bundle && out.size() < 40) { ((Bundle) o).setClassLoader(Ext.class.getClassLoader()); if (((Bundle) o).getString("id") != null) out.add((Bundle) o); }
        return out;
    }
    private static String line(String s, int most) {
        if (s == null) return null;
        s = s.replace('\n', ' ').trim();
        return s.isEmpty() ? null : s.length() > most ? s.substring(0, most - 1) + "\u2026" : s;
    }

    /** Taps a control. Always answers on the main thread, once, also when the other app never does. */
    static void send(Context c, Item i, boolean on, Consumer<Answer> done) {
        final Context a = c.getApplicationContext() == null ? c : c.getApplicationContext();
        final boolean[] over = {false};
        final String app = label(a, i);
        final Consumer<Answer> once = r -> { if (!over[0]) { over[0] = true; done.accept(r); } };
        MAIN.postDelayed(() -> { Answer r = new Answer(); r.message = app + " didn't answer"; once.accept(r); }, 5000);
        POOL.execute(() -> {
            Answer r = new Answer();
            try {
                Bundle x = null;
                if (i.toggle()) { x = new Bundle(); x.putBoolean("on", on); }
                Bundle b = call(a, i.where, i.toggle() ? "set" : "tap", i.id, x);
                if (b != null) { r.ok = b.getBoolean("ok"); r.message = line(b.getString("message"), 90); Object o = b.getParcelable("open"); if (o instanceof PendingIntent) r.open = (PendingIntent) o; }
            } catch (Throwable e) { r.message = null; }
            if (!r.ok && r.message == null) r.message = app + " couldn't do that";
            MAIN.post(() -> once.accept(r));
        });
    }
    static String label(Context c, Item i) {
        try {
            PackageManager m = c.getPackageManager();
            if (i.app) return i.name;
            ProviderInfo p = m.resolveContentProvider(i.where, 0);
            if (p != null) return m.getApplicationLabel(p.applicationInfo).toString();
        } catch (Exception ignored) { }
        return "The app";
    }
    static Intent launch(Item i) {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(i.where, i.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
    }

    // ---- what could be added ----

    /** Slow: starts the other apps. Not on the main thread. */
    static List<Group> offers(Context c) {
        List<Group> out = new ArrayList<>(); PackageManager m = c.getPackageManager();
        for (ResolveInfo r : m.queryIntentContentProviders(new Intent(ACTION), PackageManager.GET_META_DATA)) {
            ProviderInfo p = r.providerInfo;
            if (p == null || p.authority == null || !p.exported || p.metaData == null || !"1".equals(String.valueOf(p.metaData.get(MARK)))) continue;
            Group g = new Group(); g.label = p.applicationInfo == null ? p.packageName : m.getApplicationLabel(p.applicationInfo).toString();
            try {
                for (Bundle b : controls(call(c, p.authority.split(";")[0], "list", null, null))) {
                    Item i = new Item(); i.where = p.authority.split(";")[0]; i.id = b.getString("id"); i.name = line(b.getString("name"), 40); i.kind = b.getString("kind", "button");
                    if (i.name == null || !Arrays.asList("button", "toggle", "open").contains(i.kind)) continue;
                    i.color = b.getInt("color", Panel.WHITE) | 0xFF000000; i.unlock = b.getBoolean("needsUnlock", true); i.closes = b.getBoolean("closesPanel");
                    g.items.add(i);
                    Object o = b.getParcelable("icon");
                    if (o instanceof Bitmap) g.icons.put(i, fit((Bitmap) o));
                }
            } catch (Throwable ignored) { }
            if (!g.items.isEmpty()) out.add(g);
        }
        return out;
    }
    static List<Item> apps(Context c) {
        List<Item> out = new ArrayList<>(); PackageManager m = c.getPackageManager();
        for (ResolveInfo r : m.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
            if (r.activityInfo.packageName.equals(c.getPackageName())) continue;
            Item i = new Item(); i.app = true; i.where = r.activityInfo.packageName; i.id = r.activityInfo.name;
            i.name = line(String.valueOf(r.loadLabel(m)), 40); if (i.name != null) out.add(i);
        }
        java.text.Collator k = java.text.Collator.getInstance();
        out.sort((x, y) -> k.compare(x.name, y.name));
        return out;
    }
    /** The app's own one-color icon where it has one, as on a themed home screen; otherwise its normal icon. Sets mono. */
    static Bitmap appIcon(Context c, Item i) {
        try {
            Drawable d = c.getPackageManager().getActivityIcon(new ComponentName(i.where, i.id));
            Drawable one = Build.VERSION.SDK_INT >= 33 && d instanceof AdaptiveIconDrawable ? ((AdaptiveIconDrawable) d).getMonochrome() : null;
            Bitmap b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888); Canvas k = new Canvas(b);
            if (one != null) {
                one = one.mutate(); one.setTint(Panel.WHITE); one.setBounds(0, 0, ICON, ICON); one.draw(k);
                Bitmap f = fit(b);
                if (f != null) { i.mono = true; return f; }
            }
            i.mono = false;
            d.setBounds(0, 0, ICON, ICON); d.draw(k);
            return b;
        } catch (Exception e) { i.mono = false; return null; }
    }
    /** Centers a one-color icon and gives it the same size as the built-in ones. Null when nothing is drawn. */
    static Bitmap fit(Bitmap in) {
        if (in.getConfig() == Bitmap.Config.HARDWARE) in = in.copy(Bitmap.Config.ARGB_8888, false);
        if (in.getWidth() > 1024 || in.getHeight() > 1024) in = Bitmap.createScaledBitmap(in, ICON, ICON, true);
        Rect r = new Rect();
        if (!Island.visible(in, r)) return null;
        if (r.width() >= in.getWidth() && r.height() >= in.getHeight() && solid(in)) return null; // a filled square says nothing
        float s = ICON * 0.80f / Math.max(r.width(), r.height()), w = r.width() * s / 2, h = r.height() * s / 2;
        Bitmap b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888);
        new Canvas(b).drawBitmap(in, r, new RectF(ICON / 2f - w, ICON / 2f - h, ICON / 2f + w, ICON / 2f + h), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        return b;
    }
    private static boolean solid(Bitmap b) {
        for (int y = 0; y < b.getHeight(); y += 7) for (int x = 0; x < b.getWidth(); x += 7) if (b.getPixel(x, y) >>> 24 < 200) return false;
        return true;
    }
    private Ext() { }
}
