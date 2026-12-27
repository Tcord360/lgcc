package com.glasscenter.app;

import android.app.Notification;
import android.content.Context;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.*;

/** Gives the notification center its list. Nothing is stored or sent anywhere. */
public class NotifService extends NotificationListenerService {
    static volatile NotifService self;
    static Runnable changed;

    @Override public void onListenerConnected() { self = this; ping(); }
    @Override public void onListenerDisconnected() { self = null; ping(); }
    @Override public void onDestroy() { self = null; super.onDestroy(); }
    @Override public void onNotificationPosted(StatusBarNotification s) { ping(); }
    @Override public void onNotificationRemoved(StatusBarNotification s) { forget(this, s.getKey()); ping(); }
    private void ping() { Runnable r = changed; if (r != null) r.run(); }

    static List<StatusBarNotification> list() {
        try {
            NotifService s = self;
            if (s == null || !UnlockActivity.listAllowed(s)) return new ArrayList<>();
            List<StatusBarNotification> l = visible(s, tidy(s.getActiveNotifications()));
            l.removeIf(x -> UnlockActivity.secret(s, x));
            return l;
        } catch (Exception e) { return new ArrayList<>(); }
    }

    /** Newest first, without media players and without group headers that only repeat their children. */
    static List<StatusBarNotification> tidy(StatusBarNotification[] in) {
        List<StatusBarNotification> out = new ArrayList<>();
        if (in == null) return out;
        Map<String, Integer> children = new HashMap<>();
        for (StatusBarNotification s : in)
            if ((s.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) == 0) children.merge(s.getGroupKey(), 1, Integer::sum);
        for (StatusBarNotification s : in) {
            Notification n = s.getNotification();
            if (n.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) continue;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 && children.containsKey(s.getGroupKey())) continue;
            if (n.extras.getCharSequence(Notification.EXTRA_TITLE) == null && n.extras.getCharSequence(Notification.EXTRA_TEXT) == null) continue;
            out.add(s);
        }
        out.sort((a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
        return out;
    }
    /**
     * Android lets nobody clear the notification of an app that is still running. Those are hidden in this panel only:
     * until their words change (numbers don't count, so a timer or download stays away) or the app posts a new one.
     */
    static void hide(Context c, StatusBarNotification s) {
        Set<String> h = new HashSet<>(Prefs.of(c).getStringSet("hidden", new HashSet<>()));
        h.removeIf(x -> x.startsWith(s.getKey() + SEP));
        h.add(s.getKey() + SEP + words(s));
        Prefs.of(c).edit().putStringSet("hidden", h).apply();
    }
    private static final String SEP = "\n";
    static String words(StatusBarNotification s) {
        android.os.Bundle e = s.getNotification().extras;
        StringBuilder b = new StringBuilder();
        for (char x : (e.getCharSequence(Notification.EXTRA_TITLE) + "|" + e.getCharSequence(Notification.EXTRA_TEXT)).toCharArray()) if (!Character.isDigit(x)) b.append(x);
        return b.toString();
    }
    static List<StatusBarNotification> visible(Context c, List<StatusBarNotification> in) {
        Set<String> h = Prefs.of(c).getStringSet("hidden", new HashSet<>());
        if (h.isEmpty()) return in;
        List<StatusBarNotification> out = new ArrayList<>();
        for (StatusBarNotification s : in) if (!h.contains(s.getKey() + SEP + words(s))) out.add(s);
        return out;
    }
    static int hiddenCount(Context c) { return Prefs.of(c).getStringSet("hidden", new HashSet<>()).size(); }
    static void showAll(Context c) { Prefs.of(c).edit().remove("hidden").apply(); Runnable r = changed; if (r != null) r.run(); }
    static void forget(Context c, String key) {
        Set<String> h = new HashSet<>(Prefs.of(c).getStringSet("hidden", new HashSet<>()));
        if (h.removeIf(x -> x.startsWith(key + SEP))) Prefs.of(c).edit().putStringSet("hidden", h).apply();
    }
    /** Samsung's recorder keeps a permanent notification for as long as it records. */
    static StatusBarNotification recorder() {
        try {
            NotifService s = self;
            if (s != null) return recorder(s.getActiveNotifications());
        } catch (Exception ignored) { }
        return null;
    }
    static StatusBarNotification recorder(StatusBarNotification[] in) {
        if (in != null) for (StatusBarNotification x : in) if (x.getPackageName().equals("com.samsung.android.app.smartcapture") && x.isOngoing()) return x;
        return null;
    }
    private static final String[] STOP = {"stop", "beëindig", "beenden", "arrêt", "détener", "detener", "parar", "interrompi", "zatrzymaj"};
    /** The notification's own stop button, if it has one. */
    static Notification.Action stopper(StatusBarNotification s) {
        if (s != null && s.getNotification().actions != null) for (Notification.Action a : s.getNotification().actions)
            if (a.title != null && a.actionIntent != null) for (String w : STOP) if (a.title.toString().toLowerCase(Locale.ROOT).contains(w)) return a;
        return null;
    }
    static void snooze(String key) { try { if (self != null) self.snoozeNotification(key, 3600000L); } catch (Exception ignored) { } }
    static void dismiss(String key) { try { if (self != null) self.cancelNotification(key); } catch (Exception ignored) { } }
}
