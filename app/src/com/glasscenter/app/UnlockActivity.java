package com.glasscenter.app;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

/** Everything about the lock screen. The activity itself shows nothing: it asks for the unlock, then does what was tapped. */
public class UnlockActivity extends Activity {
    private static Runnable next;

    static boolean locked(Context c) { return c.getSystemService(KeyguardManager.class).isKeyguardLocked(); }
    /** Runs this now, or after the owner has unlocked the phone. Nothing happens if they don't. */
    static void first(Context c, Runnable r) {
        if (!locked(c)) { r.run(); return; }
        next = r;
        try { c.startActivity(new Intent(c, UnlockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); } catch (Exception e) { next = null; }
    }
    /** Controls that would help a thief, or that show something of the owner. */
    static boolean asks(Context c, int id) {
        switch (id) {
            case Sys.RECORD: case Sys.SHARE: case Sys.DOLBY: case Sys.MODES: case Sys.RECENTS: case Sys.SMOOTH: return true;
            case Sys.WIFI: case Sys.BT: case Sys.DATA: case Sys.AIRPLANE: case Sys.HOTSPOT: case Sys.LOCATION: case Sys.NFC: return Prefs.raw(c, "lockask") == 1;
        }
        return false;
    }
    /** Follows the phone's own lock screen settings. If one can't be read, contents stay hidden. */
    static boolean listAllowed(Context c) { return !locked(c) || setting(c, "lock_screen_show_notifications", 1); }
    static boolean veiled(Context c, StatusBarNotification s) {
        return c.getSystemService(KeyguardManager.class).isDeviceLocked() && s.getNotification().visibility != Notification.VISIBILITY_PUBLIC
            && !setting(c, "lock_screen_allow_private_notifications", 0);
    }
    static boolean secret(Context c, StatusBarNotification s) { return s.getNotification().visibility == Notification.VISIBILITY_SECRET && locked(c); }
    private static boolean setting(Context c, String key, int otherwise) {
        try { return Settings.Secure.getInt(c.getContentResolver(), key, otherwise) == 1; } catch (Exception e) { return false; }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true);
        KeyguardManager k = getSystemService(KeyguardManager.class);
        if (!k.isKeyguardLocked()) { done(true); return; }
        k.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { done(true); }
            @Override public void onDismissCancelled() { done(false); }
            @Override public void onDismissError() { done(false); }
        });
    }
    private void done(boolean ok) {
        Runnable r = next; next = null;
        finish(); overridePendingTransition(0, 0);
        if (ok && r != null) new Handler(Looper.getMainLooper()).postDelayed(r, 150);
    }
}
