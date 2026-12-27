package com.glasscenter.app;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Android lets one accessibility service picture a window about three times a second. These do nothing but share that
 * work, so the glass can follow a video. They are only ever switched on after the person granted the ADB permission.
 */
public abstract class Helper extends AccessibilityService {
    static final List<AccessibilityService> READY = new CopyOnWriteArrayList<>();
    static final Class<?>[] ALL = {A.class, B.class, C.class, D.class, E.class, F.class};
    public static final class A extends Helper { } public static final class B extends Helper { } public static final class C extends Helper { }
    public static final class D extends Helper { } public static final class E extends Helper { } public static final class F extends Helper { }

    @Override protected void onServiceConnected() { if (!READY.contains(this)) READY.add(this); }
    @Override public boolean onUnbind(Intent i) { READY.remove(this); return super.onUnbind(i); }
    @Override public void onDestroy() { READY.remove(this); super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    static boolean allowed(Context c) {
        return c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }
    static boolean wanted(Context c) { return Prefs.raw(c, "fast") == 1 && allowed(c); }

    /** Adds or removes only this app's helpers; every other service in the list keeps its place. */
    static void apply(Context c, boolean on) {
        if (!allowed(c)) return;
        try {
            String key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, now = Settings.Secure.getString(c.getContentResolver(), key), next = list(now, c, on);
            if (!next.equals(now == null ? "" : now)) Settings.Secure.putString(c.getContentResolver(), key, next);
        } catch (Exception ignored) { }
    }
    static String list(String now, Context c, boolean on) {
        List<String> out = new ArrayList<>();
        Set<ComponentName> mine = new HashSet<>();
        for (Class<?> k : ALL) mine.add(new ComponentName(c, k));
        for (String s : (now == null ? "" : now).split(":")) if (!s.isEmpty() && !mine.contains(ComponentName.unflattenFromString(s))) out.add(s);
        if (on) for (Class<?> k : ALL) out.add(new ComponentName(c, k).flattenToString());
        return String.join(":", out);
    }
}
