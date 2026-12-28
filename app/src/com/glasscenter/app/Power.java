package com.glasscenter.app;

import android.content.*;
import android.content.pm.ApplicationInfo;
import android.os.*;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The helper that the one ADB command starts. It is a separate process with ADB's rights, and it lives until the
 * phone restarts. It can only do what is listed in {@link #command}: it takes a number and on or off, never a
 * command, and it only listens to Glass Center itself.
 */
public final class Power {
    /** Raise this whenever this class changes, so a helper left over from an older version replaces itself. */
    static final int VERSION = 6;
    static final int SET = IBinder.FIRST_CALL_TRANSACTION, QUIT = SET + 1;
    static final int OK = 0, FAILED = 1, NOT_ADDED = 2;
    static final String PKG = "com.glasscenter.app", NAME = "glass_power";
    private static final String TOKEN = "com.glasscenter.app.Power";

    static final String KILL = "pkill -f " + NAME + " 2>/dev/null\n";
    /** Where the loop notes what happened, in the app's own folder, so the app can show it when the helper is gone. */
    static final String LOG = "/sdcard/Android/data/" + PKG + "/files/helper.log", SEEN = "/sdcard/Android/data/" + PKG + "/files/helper.seen";
    /**
     * Keeps the helper running: whatever ends it, short of its own clean exit, it is started again. The app's file moves
     * with every update, so it is looked up each time; after two minutes without one the app is gone and this ends.
     * The name is part of this loop's command line, so KILL takes the loop along with the helper.
     * It notes each start and end, any change to USB or ADB, and every 15 seconds that it is still there. A record that
     * stops without an "ended" line means the phone killed the loop and the helper together.
     */
    static String keeper() {
        return "say() { echo \"$(date +%H:%M:%S) $*\" >> " + LOG + "; }; "
            + "n=0; was=; while :; do apk=$(pm path " + PKG + " | head -n 1 | cut -d: -f2); "
            + "if [ -n \"$apk\" ]; then n=0; KEPT=1 CLASSPATH=\"$apk\" app_process /system/bin --nice-name=" + NAME + " " + Power.class.getName() + " & p=$!; say helper started; "
            + "(while kill -0 $p; do is=\"usb=$(getprop sys.usb.state) adb=$(settings get global adb_enabled)\"; "
            + "if [ \"$is\" != \"$was\" ]; then say \"$is\"; was=$is; fi; date +%H:%M:%S > " + SEEN + "; sleep 15; done) & "
            + "wait $p; code=$?; say helper ended, code $code; [ $code = 0 ] && break; "
            + "else n=$((n+1)); [ $n -gt 40 ] && break; fi; sleep 3; done";
    }
    /** Written to the app's own folder. Nothing is installed or changed on the system. */
    static String script() {
        return "pm grant " + PKG + " android.permission.WRITE_SECURE_SETTINGS\n"
            + KILL
            + "if [ -z \"$(pm path " + PKG + ")\" ]; then echo \"Glass Center is not installed.\"; exit 1; fi\n"
            // step out of ADB's own group where the phone allows it, so restarting ADB doesn't take the helper along
            + "for g in /acct /dev/cg2_bpf /sys/fs/cgroup /dev/memcg/apps; do (echo $$ > $g/cgroup.procs) 2>/dev/null; done\n"
            + "tail -n 60 " + LOG + " > " + LOG + ".old 2>/dev/null && cat " + LOG + ".old > " + LOG + "; rm -f " + LOG + ".old\n"
            + "echo \"$(date +%H:%M:%S) command run\" >> " + LOG + "\n"
            + "setsid sh -c '" + keeper() + "' </dev/null >/dev/null 2>&1 &\n"
            + "sleep 2\n"
            + "if pidof " + NAME + " >/dev/null; then echo \"Done. Look at your phone.\"; else echo \"The helper did not start.\"; exit 1; fi\n";
    }
    static String undoScript() { return KILL + "pm revoke " + PKG + " android.permission.WRITE_SECURE_SETTINGS\necho \"Undone.\"\n"; }

    /** The command for a control, or null if this isn't one of the controls the helper may switch. */
    static String[] command(int id, boolean on) {
        switch (id) {
            case Sys.AIRPLANE: return new String[]{"cmd", "connectivity", "airplane-mode", on ? "enable" : "disable"};
            case Sys.DATA: return new String[]{"svc", "data", on ? "enable" : "disable"};
            case Sys.SAVER: return new String[]{"cmd", "power", "set-mode", on ? "1" : "0"};
            case Sys.NFC: return new String[]{"svc", "nfc", on ? "enable" : "disable"};
            case Sys.DARK: return new String[]{"cmd", "uimode", "night", on ? "yes" : "no"};
            case Sys.LOCATION: return new String[]{"cmd", "location", "set-location-enabled", on ? "true" : "false"};
            case Sys.EYE: return new String[]{"settings", "put", "system", "blue_light_filter", on ? "1" : "0"};
            case Sys.AOD: return new String[]{"settings", "put", "system", "aod_mode", on ? "1" : "0"};
            case Sys.DIM: return new String[]{"settings", "put", "secure", "reduce_bright_colors_activated", on ? "1" : "0"};
        }
        return null;
    }
    /** These have no command. The system is asked to press their quick panel button, which doesn't open the panel. */
    static boolean pressed(int id) { return id == Sys.RECORD || id == Sys.SHARE || id == Sys.DOLBY || id == Sys.MODES; }
    static boolean component(String s) { return s != null && s.matches("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+"); }

    // ---- everything below runs in the helper process ----

    private static Handler main;
    private static int appUid = -1;

    public static void main(String[] args) {
        Looper.prepareMainLooper();
        main = new Handler(Looper.getMainLooper());
        new Thread(() -> connect()).start();
        Looper.loop();
    }

    private static final Binder SERVICE = new Binder() {
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
            if (code != SET && code != QUIT) return super.onTransact(code, in, out, flags);
            if (Binder.getCallingUid() != appUid) throw new SecurityException("Only Glass Center may use this");
            if (code == QUIT) { main.postDelayed(() -> System.exit(0), 100); return true; }
            int id = in.readInt(); boolean on = in.readInt() == 1; String tile = in.readString();
            StringBuilder said = new StringBuilder();
            int result;
            long who = Binder.clearCallingIdentity();
            try { result = set(id, on, tile, said); } catch (Throwable e) { result = FAILED; said.append(e); } finally { Binder.restoreCallingIdentity(who); }
            if (out != null) { out.writeInt(result); out.writeString(said.toString()); }
            return true;
        }
    };

    private static int set(int id, boolean on, String tile, StringBuilder said) throws Exception {
        if (id == Sys.HOTSPOT) return hotspot(on, said);
        if (pressed(id)) {
            if (!component(tile)) return NOT_ADDED;
            StringBuilder have = new StringBuilder();
            run(have, 20000, "settings", "get", "secure", "sysui_qs_tiles");
            if (!added(have.toString(), tile)) return NOT_ADDED;
            return run(said, 300, "cmd", "statusbar", "click-tile", tile) == 0 ? OK : FAILED;
        }
        if (id == Sys.SAVER) return saver(on, tile, said);
        String[] c = command(id, on);
        return c != null && run(said, 300, c) == 0 ? OK : FAILED;
    }
    /** Android's own switch refuses while the phone is charging. Samsung allows it, so there its setting and its button follow. */
    private static int saver(boolean on, String tile, StringBuilder said) throws Exception {
        if (saving() == on) return OK;
        run(said, 300, command(Sys.SAVER, on));
        if (became(on)) return OK;
        StringBuilder was = new StringBuilder();
        run(was, 20, "settings", "get", "global", "low_power");
        run(said, 300, "settings", "put", "global", "low_power", on ? "1" : "0");
        if (became(on)) return OK;
        String old = was.toString().trim();
        run(said, 300, "settings", "put", "global", "low_power", old.equals("1") ? "1" : "0");
        if (component(tile)) {
            StringBuilder have = new StringBuilder();
            run(have, 20000, "settings", "get", "secure", "sysui_qs_tiles");
            if (added(have.toString(), tile)) { run(said, 300, "cmd", "statusbar", "click-tile", tile); if (became(on)) return OK; }
        }
        return FAILED;
    }
    private static boolean became(boolean on) throws Exception {
        for (int i = 0; i < 8; i++) { if (saving() == on) return true; Thread.sleep(100); }
        return false;
    }
    /** Replaced in tests. */
    static java.util.function.BooleanSupplier isSaving;
    private static boolean saving() throws Exception {
        if (isSaving != null) return isSaving.getAsBoolean();
        return android.os.IPowerManager.Stub.asInterface(ServiceManager.getService("power")).isPowerSaveMode();
    }
    static boolean added(String list, String tile) {
        ComponentName want = ComponentName.unflattenFromString(tile);
        for (String t : list.trim().split(","))
            if (t.startsWith("custom(") && t.endsWith(")") && want.equals(ComponentName.unflattenFromString(t.substring(7, t.length() - 1)))) return true;
        return false;
    }

    private static int run(StringBuilder out, int most, String... command) throws Exception {
        java.lang.Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        p.getOutputStream().close();
        Thread reader = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                byte[] b = new byte[2048]; int n;
                while ((n = in.read(b)) > 0) synchronized (out) { if (out.length() < most) out.append(new String(b, 0, Math.min(n, most - out.length()))); }
            } catch (Exception ignored) { }
        });
        reader.start();
        if (!p.waitFor(8, TimeUnit.SECONDS)) { p.destroy(); return -1; }
        reader.join(1000);
        return p.exitValue();
    }

    /** The phone's own hotspot, with the name and password that are set in Samsung's settings. */
    private static int hotspot(boolean on, StringBuilder said) throws Exception {
        Context c = context();
        java.util.function.Supplier<IBinder> service = () -> ServiceManager.getService("tethering");
        android.net.TetheringManager t = new android.net.TetheringManager(c, service);
        if (!on) { t.stopTethering(android.net.TetheringManager.TETHERING_WIFI); Thread.sleep(300); return OK; }
        final CountDownLatch done = new CountDownLatch(1); final int[] error = {-1};
        t.startTethering(new android.net.TetheringManager.TetheringRequest.Builder(android.net.TetheringManager.TETHERING_WIFI).setShouldShowEntitlementUi(false).build(),
            Runnable::run, new android.net.TetheringManager.StartTetheringCallback() {
                @Override public void onTetheringStarted() { error[0] = 0; done.countDown(); }
                @Override public void onTetheringFailed(int e) { error[0] = e; done.countDown(); }
            });
        if (!done.await(10, TimeUnit.SECONDS)) { said.append("no answer"); return FAILED; }
        if (error[0] != 0) said.append("error ").append(error[0]);
        return error[0] == 0 ? OK : FAILED;
    }

    private static Context context;
    /** A context that says who this process really is: ADB's shell. */
    private static synchronized Context context() throws Exception {
        if (context != null) return context;
        final CountDownLatch done = new CountDownLatch(1); final Context[] base = {null}; final Throwable[] why = {null};
        main.post(() -> {
            try { base[0] = system(); } catch (Throwable e) { why[0] = e; }
            done.countDown();
        });
        done.await(8, TimeUnit.SECONDS);
        if (base[0] == null) throw new Exception("no context", why[0]);
        return context = new ContextWrapper(base[0]) {
            @Override public String getPackageName() { return "com.android.shell"; }
            @Override public String getOpPackageName() { return "com.android.shell"; }
            @Override public String getAttributionTag() { return null; }
            @Override public AttributionSource getAttributionSource() { return source(); }
            @Override public Context getApplicationContext() { return this; }
        };
    }
    private static Context system() throws Exception {
        try {
            Class<?> k = Class.forName("android.app.ActivityThread");
            java.lang.reflect.Constructor<?> make = k.getDeclaredConstructor(); make.setAccessible(true);
            Object t = make.newInstance();
            java.lang.reflect.Field now = k.getDeclaredField("sCurrentActivityThread"); now.setAccessible(true); now.set(null, t);
            java.lang.reflect.Field sys = k.getDeclaredField("mSystemThread"); sys.setAccessible(true); sys.setBoolean(t, true);
            return (Context) k.getMethod("getSystemContext").invoke(t);
        } catch (Exception e) { return android.app.ActivityThread.systemMain().getSystemContext(); }
    }
    private static AttributionSource source() { return new AttributionSource.Builder(android.os.Process.myUid()).setPackageName("com.android.shell").build(); }

    private static ApplicationInfo app() {
        try { return android.app.AppGlobals.getPackageManager().getApplicationInfo(PKG, 0L, 0); } catch (Throwable e) { return null; }
    }
    /** Hands this helper to the app, and does so again whenever the app was restarted or updated. */
    private static void connect() {
        try { Thread.sleep(400); } catch (InterruptedException ignored) { }
        ApplicationInfo a = app();
        for (int gone = 0; a == null; gone++) { // an update takes the app away for a moment; longer means it was removed
            if (gone > 14) System.exit(0);
            try { Thread.sleep(5000); } catch (InterruptedException ignored) { }
            a = app();
        }
        try {
            // the person stopped the app on purpose, so don't wake it up
            while (a != null && (a.flags & ApplicationInfo.FLAG_STOPPED) != 0) { Thread.sleep(2000); a = app(); }
            if (a != null) {
                appUid = a.uid;
                IBinder me = new Binder();
                android.app.IActivityManager am = android.app.ActivityManager.getService();
                android.app.ContentProviderHolder h = am.getContentProviderExternal(PKG + ".power", 0, me, TOKEN);
                Bundle b = new Bundle(); b.putBinder("power", SERVICE);
                Bundle r = null;
                try { if (h != null && h.provider != null) r = h.provider.call(source(), PKG + ".power", "hello", null, b); }
                finally { try { am.removeContentProviderExternal(PKG + ".power", me); } catch (Throwable ignored) { } }
                if (r != null && r.getInt("version") != VERSION) {
                    new ProcessBuilder("sh", "/sdcard/Android/data/" + PKG + "/files/start.sh").start(); // the app was updated: start the new helper instead
                    return;
                }
                // An update moved the app's file. End, and the loop that started this starts the new code. Without that loop
                // (KEPT not set) ending would be the end of the helper, so it carries on instead.
                String now = r == null ? null : r.getString("apk");
                if (now != null && moved(System.getenv("CLASSPATH"), now, System.getenv("KEPT"))) System.exit(2);
                IBinder them = r == null ? null : r.getBinder("app");
                // Asked every few seconds, not left to a death notice: that notice is lost once Java has cleaned up the
                // object it was set on, and then a restarted app would never hear from this helper again.
                if (them != null) while (them.pingBinder()) Thread.sleep(3000);
            }
        } catch (Throwable ignored) { }
        try { Thread.sleep(5000); } catch (InterruptedException ignored) { }
        new Thread(() -> connect()).start();
    }
    static boolean moved(String running, String installed, String kept) { return "1".equals(kept) && running != null && !running.equals(installed); }
    private Power() { }
}
