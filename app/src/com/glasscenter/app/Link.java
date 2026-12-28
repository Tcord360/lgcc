package com.glasscenter.app;

import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BiConsumer;

/** The app's end of the line to {@link Power}. The helper calls in here when it starts. */
public class Link extends ContentProvider {
    private static volatile IBinder power;
    private static final Binder APP = new Binder();
    private static Handler work;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Controls Android lets no app switch, so they need the helper. */
    static boolean needs(int id) { return id == Sys.HOTSPOT || Power.pressed(id) || Power.command(id, true) != null; }
    static boolean ready() { IBinder p = power; return p != null && p.isBinderAlive(); }

    /** Never blocks: the helper is asked on its own thread, and the answer comes back on the main one. */
    static void set(Context c, int id, boolean on, BiConsumer<Integer, String> done) {
        final Context a = c.getApplicationContext();
        synchronized (Link.class) {
            if (work == null) { HandlerThread t = new HandlerThread("glass-link"); t.start(); work = new Handler(t.getLooper()); }
        }
        work.post(() -> {
            int r = Power.FAILED; String said = "";
            IBinder p = power; Parcel in = Parcel.obtain(), out = Parcel.obtain();
            try {
                in.writeInt(id); in.writeInt(on ? 1 : 0); in.writeString(Power.pressed(id) || id == Sys.SAVER ? tile(a, id) : null);
                if (p != null && p.transact(Power.SET, in, out, 0)) { r = out.readInt(); said = out.readString(); }
            } catch (Exception e) { said = String.valueOf(e.getMessage()); } finally { in.recycle(); out.recycle(); }
            final int result = r; final String text = said == null ? "" : said.trim();
            MAIN.post(() -> done.accept(result, text));
        });
    }

    /** The phone maker's own quick panel button with this name. Buttons of downloaded apps are never pressed. */
    static String tile(Context c, int id) {
        PackageManager m = c.getPackageManager();
        List<String> want = Tiles.labels(c, id);
        for (ResolveInfo r : m.queryIntentServices(new Intent("android.service.quicksettings.action.QS_TILE"), 0)) {
            ServiceInfo s = r.serviceInfo;
            if ((s.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) continue;
            if (Tiles.matches(Tiles.clean(r.loadLabel(m)), want)) return new ComponentName(s.packageName, s.name).flattenToString();
        }
        return null;
    }

    /** The script the ADB command runs. It has to be in the one folder that both the app and ADB can read. */
    static boolean prepare(Context c) {
        try {
            File d = c.getExternalFilesDir(null);
            if (d == null) return false;
            write(new File(d, "start.sh"), Power.script()); write(new File(d, "stop.sh"), Power.undoScript());
            return true;
        } catch (Exception e) { return false; }
    }
    private static void write(File f, String s) throws IOException { try (OutputStream o = new FileOutputStream(f)) { o.write(s.getBytes(StandardCharsets.UTF_8)); } }

    @Override public boolean onCreate() { return true; }
    @Override public Bundle call(String method, String arg, Bundle b) {
        int who = Binder.getCallingUid();
        if (who != 2000 && who != 0) throw new SecurityException("Only ADB may do this");
        IBinder p = b == null ? null : b.getBinder("power");
        if (!"hello".equals(method) || p == null) return null;
        prepare(getContext()); // a helper from an older version restarts itself from this script, so it must be the new one
        Bundle r = new Bundle(); r.putInt("version", Power.VERSION); r.putBinder("app", APP); r.putString("apk", getContext().getApplicationInfo().sourceDir);
        try { p.linkToDeath(() -> { if (power == p) power = null; }, 0); power = p; } catch (RemoteException e) { return null; }
        return r;
    }
    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String a, String[] b) { return 0; }
    @Override public int update(Uri u, ContentValues v, String a, String[] b) { return 0; }
}
