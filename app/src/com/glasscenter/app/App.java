package com.glasscenter.app;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Keeps the reason of the last crash on the phone, so it can be read and copied in the app. Nothing is sent anywhere. */
public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        final Context c = this;
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            write(c, e);
            if (old != null) old.uncaughtException(t, e);
        });
    }
    static File file(Context c) { return new File(c.getFilesDir(), "crash.txt"); }
    static void write(Context c, Throwable e) {
        try (PrintWriter w = new PrintWriter(new FileWriter(file(c)))) { e.printStackTrace(w); } catch (Exception ignored) { }
    }

    /** The newest crash the person hasn't dismissed yet, or null. */
    static String report(Context c) {
        StringBuilder b = new StringBuilder();
        long seen = Prefs.of(c).getLong("crashseen", 0);
        try {
            File f = file(c);
            if (f.exists() && f.lastModified() > seen) b.append(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).append('\n');
        } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 30) try {
            for (ApplicationExitInfo i : c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 8)) {
                int r = i.getReason();
                if (i.getTimestamp() <= seen || (r != ApplicationExitInfo.REASON_CRASH && r != ApplicationExitInfo.REASON_CRASH_NATIVE && r != ApplicationExitInfo.REASON_ANR)) continue;
                b.append(r == ApplicationExitInfo.REASON_ANR ? "Not responding: " : r == ApplicationExitInfo.REASON_CRASH_NATIVE ? "Native crash: " : "Crash: ").append(i.getDescription()).append('\n');
                if (r != ApplicationExitInfo.REASON_CRASH) try (InputStream in = i.getTraceInputStream()) { if (in != null) b.append(readable(in)); }
                break;
            }
        } catch (Exception ignored) { }
        if (b.length() == 0) return null;
        String s = b.length() > 12000 ? b.substring(0, 12000) : b.toString();
        return "Glass Center " + version(c) + ", " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ", " + Build.DISPLAY + "\n" + s;
    }
    static void dismiss(Context c) { Prefs.of(c).edit().putLong("crashseen", System.currentTimeMillis()).apply(); file(c).delete(); }
    private static String version(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "?"; } }

    /** Native reports are binary; this keeps the pieces of text in them, which hold the message and the call stack. */
    static String readable(InputStream in) throws IOException {
        StringBuilder out = new StringBuilder(), run = new StringBuilder();
        byte[] buf = new byte[8192]; int n, total = 0;
        while ((n = in.read(buf)) > 0 && out.length() < 10000 && (total += n) < 4000000)
            for (int i = 0; i < n; i++) {
                char ch = (char) (buf[i] & 255);
                if (ch >= 32 && ch < 127) run.append(ch);
                else { if (run.length() >= 6) out.append(run).append('\n'); run.setLength(0); }
            }
        if (run.length() >= 6) out.append(run);
        return out.toString();
    }
}
