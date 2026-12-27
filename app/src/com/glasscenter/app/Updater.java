package com.glasscenter.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/**
 * Updates from GitHub. update.json names the newest version and its APK. Android installs it over this one, which keeps
 * the settings and layout, and refuses anything not signed with the same key.
 */
final class Updater {
    static String base = "https://raw.githubusercontent.com/tcord360/lgcc/main/release/";

    static final class Release {
        final int code; final String name, apk, sha256;
        Release(String json) throws Exception {
            JSONObject o = new JSONObject(json);
            code = o.getInt("versionCode"); name = o.getString("versionName"); apk = o.getString("apk"); sha256 = o.getString("sha256");
        }
    }

    /** What the row in Setup says under its title. Null shows the installed version. */
    static String status;
    /** A newer release found on GitHub, or null. */
    static Release found;
    static Runnable changed;
    private static boolean busy, looked;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static String version(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }
    private static long code(Context c) throws Exception { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); }

    /** Looks once each time the app starts, and only says so when there is something newer. */
    static void peek(Context c) {
        if (!looked) { looked = true; run(c.getApplicationContext(), false); }
    }
    /** The button: looks, and when there is something newer, downloads and installs it. */
    static void update(Context c) {
        if (!busy && !c.getPackageManager().canRequestPackageInstalls()) {
            say("Allow Glass Center to install updates, then tap again");
            c.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName())));
            return;
        }
        run(c.getApplicationContext(), true);
    }

    private static void run(Context c, boolean install) {
        if (busy) return;
        busy = true;
        if (install) say("Checking\u2026");
        new Thread(() -> {
            try {
                Release r = new Release(text(base + "update.json"));
                boolean newer = r.code > code(c);
                MAIN.post(() -> found = newer ? r : null);
                if (!newer) finish(install ? "Version " + version(c) + " is the latest" : null);
                else if (!install) finish("Version " + r.name + " is available. Tap to update");
                else {
                    post("Downloading " + r.name + "\u2026");
                    install(c, download(c, r));
                    finish("Installing " + r.name + "\u2026");
                }
            } catch (FileNotFoundException e) {
                finish(install ? "No releases published yet" : null);
            } catch (IOException e) {
                finish(install ? "Couldn't reach GitHub. Check your connection and tap again" : null);
            } catch (Exception e) {
                finish(install ? "Update failed: " + e.getMessage() : null);
            }
        }, "glass-update").start();
    }
    private static void post(String s) { MAIN.post(() -> say(s)); }
    private static void finish(String s) { MAIN.post(() -> { busy = false; say(s); }); }
    static void say(String s) { status = s; if (changed != null) changed.run(); }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(30000); h.setUseCaches(false);
        int code = h.getResponseCode();
        if (code == 404) throw new FileNotFoundException(url);
        if (code != 200) throw new IOException("GitHub answered " + code);
        return h;
    }
    private static String text(String url) throws IOException {
        try (InputStream in = open(url).getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0 && out.size() < 100000; ) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    static File download(Context c, Release r) throws Exception {
        File f = new File(c.getCacheDir(), "update.apk");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = open(base + r.apk).getInputStream(); OutputStream out = new FileOutputStream(f)) {
            byte[] b = new byte[65536];
            for (int n; (n = in.read(b)) > 0; ) { out.write(b, 0, n); sha.update(b, 0, n); }
        }
        StringBuilder hex = new StringBuilder();
        for (byte x : sha.digest()) hex.append(String.format("%02x", x & 255));
        if (!hex.toString().equalsIgnoreCase(r.sha256)) { f.delete(); throw new Exception("the download was damaged. Try again in a few minutes"); }
        return f;
    }
    private static void install(Context c, File apk) throws Exception {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, apk.length())) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                s.fsync(out);
            }
            // Android fills in the result, so the intent has to be mutable (FLAG_MUTABLE, Android 12 and up).
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0);
            s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, UpdateReceiver.class), flags).getIntentSender());
        } catch (Exception e) {
            installer.abandonSession(id);
            throw e;
        }
    }
}
