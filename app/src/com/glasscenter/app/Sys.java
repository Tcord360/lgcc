package com.glasscenter.app;

import android.app.Notification;
import android.accessibilityservice.AccessibilityService;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.bluetooth.BluetoothAdapter;
import android.content.*;
import android.content.res.Configuration;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import java.util.List;

/** Everything that reads or changes a phone setting. All of it works without root. */
final class Sys {
    static final int WIFI = 1, DATA = 2, HOTSPOT = 3, RINGER = 4, TORCH = 5, DND = 6, CAMERA = 7, ROTATION = 8,
        CALC = 9, SAVER = 10, QR = 11, MIRROR = 12, AIRPLANE = 13, SYNC = 14, TIMER = 15, DARK = 16, LOCATION = 17,
        BT = 18, SHOT = 19, LOCK = 20, SYSTEM = 21, SETTINGS = 22, ALARM = 23, POWER = 24,
        NFC = 25, EYE = 26, AOD = 27, AUTOB = 28, TIMEOUT = 29, AWAKE = 30, RECORD = 31, SHARE = 32, DIM = 33, DOLBY = 34,
        MODES = 35, VOICE = 36, NOTES = 37, WALLET = 38, CALENDAR = 39, RECENTS = 40, SMOOTH = 41, LAST = 41;

    final Context c;
    final AudioManager audio;
    private final CameraManager cam;
    private String torchId;
    boolean torch;
    /** Shows a short line in the panel. */
    java.util.function.Consumer<String> say;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    Sys(Context c) {
        this.c = c;
        audio = c.getSystemService(AudioManager.class);
        cam = c.getSystemService(CameraManager.class);
        try {
            for (String id : cam.getCameraIdList()) {
                CameraCharacteristics k = cam.getCameraCharacteristics(id);
                if (Boolean.TRUE.equals(k.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) { torchId = id; break; }
            }
            cam.registerTorchCallback(torchCb, null);
        } catch (Exception ignored) { }
    }
    private final CameraManager.TorchCallback torchCb = new CameraManager.TorchCallback() {
        @Override public void onTorchModeChanged(String id, boolean on) { if (id.equals(torchId)) torch = on; }
    };
    void release() { try { cam.unregisterTorchCallback(torchCb); } catch (Exception ignored) { } }

    boolean isOn(int id) {
        try {
            ContentResolver r = c.getContentResolver();
            switch (id) {
                case WIFI: return wifi().isWifiEnabled();
                case DATA: return c.getSystemService(TelephonyManager.class).isDataEnabled();
                case TORCH: return torch;
                case DND: return nm().getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL;
                case ROTATION: return Settings.System.getInt(r, Settings.System.ACCELEROMETER_ROTATION, 1) == 0;
                case HOTSPOT: return (Boolean) WifiManager.class.getMethod("isWifiApEnabled").invoke(wifi());
                case NFC: android.nfc.NfcAdapter n = android.nfc.NfcAdapter.getDefaultAdapter(c); return n != null && n.isEnabled();
                case RECORD: return NotifService.recorder() != null;
                case EYE: return Settings.System.getInt(r, "blue_light_filter", 0) == 1;
                case AOD: return Settings.System.getInt(r, "aod_mode", 0) == 1;
                case DIM: return Settings.Secure.getInt(r, "reduce_bright_colors_activated", 0) == 1;
                case AUTOB: return Settings.System.getInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1;
                case SMOOTH: return Helper.wanted(c);
                case AWAKE: return awake != null && awake.isHeld();
                case SAVER: return c.getSystemService(PowerManager.class).isPowerSaveMode();
                case AIRPLANE: return Settings.Global.getInt(r, Settings.Global.AIRPLANE_MODE_ON, 0) == 1;
                case SYNC: return ContentResolver.getMasterSyncAutomatically();
                case DARK: return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES;
                case LOCATION: return c.getSystemService(LocationManager.class).isLocationEnabled();
                case BT: BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter(); return a != null && a.isEnabled();
                case RINGER: return audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** Returns true if the setting was switched in place, false if a screen was opened instead. */
    boolean tap(int id) {
        if (id == RECORD && isOn(RECORD)) return stopRecording();
        if (UnlockActivity.locked(c) && UnlockActivity.asks(c, id)) { UnlockActivity.first(c, () -> tap(id)); return false; }
        boolean on = isOn(id);
        try {
            ContentResolver r = c.getContentResolver();
            switch (id) {
                case WIFI:
                    if (wifi().setWifiEnabled(!on)) return true;
                    return go(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS);
                case BT:
                    BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                    if (a != null && (on ? a.disable() : a.enable())) return true;
                    return go(Settings.ACTION_BLUETOOTH_SETTINGS);
                case TORCH:
                    if (torchId != null) { cam.setTorchMode(torchId, !on); torch = !on; }
                    return true;
                case RINGER:
                    int m = audio.getRingerMode();
                    audio.setRingerMode(m == AudioManager.RINGER_MODE_NORMAL ? AudioManager.RINGER_MODE_VIBRATE
                        : m == AudioManager.RINGER_MODE_VIBRATE ? AudioManager.RINGER_MODE_SILENT : AudioManager.RINGER_MODE_NORMAL);
                    return true;
                case DND:
                    nm().setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_ALL
                        : NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                    return true;
                case ROTATION:
                    if (!Settings.System.canWrite(c)) return askWrite();
                    Settings.System.putInt(r, Settings.System.ACCELEROMETER_ROTATION, on ? 1 : 0);
                    return true;
                case DARK: if (Link.ready()) return direct(DARK, !on); dark(!on); return true;
                case SYNC: ContentResolver.setMasterSyncAutomatically(!on); return true;
                // These switch by themselves after the adb command; without it they throw and end up below.
                case LOCATION:
                    Settings.Secure.putInt(r, Settings.Secure.LOCATION_MODE, on ? 0 : 3);
                    return true;
                case DIM: Settings.Secure.putInt(r, "reduce_bright_colors_activated", on ? 0 : 1); return true;
                case AUTOB:
                    if (!Settings.System.canWrite(c)) return askWrite();
                    Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, on ? 0 : 1);
                    return true;
                case TIMEOUT:
                    if (!Settings.System.canWrite(c)) return askWrite();
                    int now = timeout(), next = TIMES[0];
                    for (int t : TIMES) if (t > now) { next = t; break; }
                    Settings.System.putInt(r, Settings.System.SCREEN_OFF_TIMEOUT, next * 1000);
                    tell("Screen turns off after " + timeoutText());
                    return true;
                case AWAKE:
                    if (on) awake.release();
                    else {
                        if (awake == null) awake = c.getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "glass:awake");
                        awake.setReferenceCounted(false); awake.acquire(4 * 3600000L);
                    }
                    tell(on ? "Screen can turn off again" : "Screen stays on until you turn it off");
                    return true;
                case SMOOTH:
                    if (Helper.allowed(c)) { realtime(c, !on); tell(on ? "Real-time background is off" : "Real-time background is on from the next time you open this"); return true; }
                    start(new Intent(c, AdbActivity.class));
                    return false;
                case RECENTS: return act(AccessibilityService.GLOBAL_ACTION_RECENTS);
                case SHOT: return act(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT);
                case POWER: return act(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG);
                case LOCK: return act(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                case SYSTEM: return act(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS);
            }
        } catch (Exception e) { /* no permission for the direct switch: fall through */ }
        if (Link.needs(id)) return direct(id, !on);
        return screen(id);
    }

    /** Samsung stores the new mode but only applies it when the UI mode changes, so car mode is switched on and off once. */
    private void dark(boolean want) {
        UiModeManager m = c.getSystemService(UiModeManager.class);
        try { m.setNightMode(want ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_NO); } catch (Exception ignored) { }
        try { Settings.Secure.putInt(c.getContentResolver(), "ui_night_mode", want ? 2 : 1); } catch (Exception ignored) { /* needs the adb grant */ }
        main.postDelayed(() -> {
            if (isOn(DARK) == want) return;
            try { m.enableCarMode(UiModeManager.ENABLE_CAR_MODE_ALLOW_SLEEP); } catch (Exception ignored) { }
            main.postDelayed(() -> {
                try { m.disableCarMode(2); } catch (Exception e) { try { m.disableCarMode(0); } catch (Exception ignored) { } }
            }, 150);
            main.postDelayed(() -> { if (isOn(DARK) != want) tell("Dark mode didn't switch. Set up ADB extras to make it work"); }, 1500);
        }, 350);
    }

    static void realtime(Context c, boolean on) { Prefs.of(c).edit().putInt("fast", on ? 1 : 0).apply(); Helper.apply(c, on); }
    private static final int[] TIMES = {15, 30, 60, 120, 300, 600};
    private PowerManager.WakeLock awake;
    void sleep() { if (awake != null && awake.isHeld()) awake.release(); }
    private int timeout() { return Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 30000) / 1000; }
    String timeoutText() { int t = timeout(); return t < 60 ? t + " sec" : t / 60 + " min"; }
    private void tell(String s) { if (say != null) say.accept(s); }

    /**
     * Versions before 2.2 wrote the battery saver setting themselves, which Samsung ignored. If that left the setting
     * saying "on" while power saving is really off, put it back.
     */
    void mendSaver() {
        try {
            ContentResolver r = c.getContentResolver();
            if (Helper.allowed(c) && Settings.Global.getInt(r, "low_power", 0) == 1 && !c.getSystemService(PowerManager.class).isPowerSaveMode())
                Settings.Global.putInt(r, "low_power", 0);
        } catch (Exception ignored) { }
    }
    /** The notification's stop button first; without one, Samsung's own recorder button, which also stops it. */
    private boolean stopRecording() {
        Notification.Action a = NotifService.stopper(NotifService.recorder());
        boolean sent = false;
        try { if (a != null) { a.actionIntent.send(); sent = true; } } catch (Exception ignored) { }
        if (!sent && Link.ready()) { Link.set(c, RECORD, false, (r, said) -> { }); sent = true; }
        CoreService core = CoreService.self;
        if (!sent && core != null) { core.after(() -> core.press(Tiles.labels(c, RECORD), Tiles.name(RECORD))); return false; }
        main.postDelayed(() -> { if (isOn(RECORD)) tell("Still recording. Stop it with the red button at the top"); }, sent ? 2500 : 0);
        return true;
    }
    /** Asks the helper. Samsung's panel is never opened for this. Returns false when the glass panel has to make way. */
    private boolean direct(int id, boolean want) {
        CoreService core = CoreService.self;
        if (!Link.ready()) { // no helper: the accessibility service presses Samsung's own button instead
            if (core == null) { start(new Intent(c, AdbActivity.class)); return false; }
            core.after(() -> core.press(Tiles.labels(c, id), Tiles.name(id)));
            return false;
        }
        if (Power.pressed(id) && core != null) { // these bring up something of their own, so the panel goes first
            core.after(() -> Link.set(c, id, true, (r, said) -> {
                if (r == Power.OK) return;
                if (id == DOLBY) go(Settings.ACTION_SOUND_SETTINGS);
                else core.toast(r == Power.NOT_ADDED ? "Add " + Tiles.name(id) + " to Samsung's quick panel once, then this works" : Tiles.name(id) + " didn't open. " + said);
            }));
            return false;
        }
        Link.set(c, id, want, (r, said) -> {
            if (r != Power.OK && id == SAVER && charging()) { tell("Power saving can't switch while charging"); return; }
            if (r != Power.OK) { tell(Tiles.name(id) + " didn't switch" + (said.isEmpty() ? "" : ": " + said)); return; }
            boolean known = id == AIRPLANE || id == DATA || id == SAVER || id == LOCATION || id == DARK || id == NFC;
            if (known) main.postDelayed(() -> { if (isOn(id) != want) tell(Tiles.name(id) + " didn't switch"); }, 2000);
        });
        return true;
    }

    boolean screen(int id) {
        switch (id) {
            case WIFI: return go(Settings.ACTION_WIFI_SETTINGS);
            case BT: return go(Settings.ACTION_BLUETOOTH_SETTINGS);
            case DATA: return go(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_DATA_USAGE_SETTINGS);
            case HOTSPOT: return go("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS);
            case RINGER: return go(Settings.ACTION_SOUND_SETTINGS);
            case DND: return go("android.settings.ZEN_MODE_SETTINGS", Settings.ACTION_SOUND_SETTINGS);
            case CAMERA:
                if (UnlockActivity.locked(c)) { // the camera that shows no older pictures
                    try { c.startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return false; } catch (Exception ignored) { }
                }
            case QR: return go(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            case ROTATION: case DARK: return go(Settings.ACTION_DISPLAY_SETTINGS);
            case SAVER: return go(Settings.ACTION_BATTERY_SAVER_SETTINGS);
            case MIRROR: return go(Settings.ACTION_CAST_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS);
            case AIRPLANE: return go(Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS);
            case SYNC: return go(Settings.ACTION_SYNC_SETTINGS);
            case TIMER: return go(AlarmClock.ACTION_SHOW_TIMERS, AlarmClock.ACTION_SHOW_ALARMS);
            case LOCATION: return go(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
            case VOICE: return app("Voice recorder", "com.sec.android.app.voicenote");
            case NOTES: return app("Notes", "com.samsung.android.app.notes", "com.google.android.keep");
            case WALLET: return app("Wallet", "com.samsung.android.spay", "com.google.android.apps.walletnfcrel");
            case CALENDAR: return app("Calendar", "com.samsung.android.calendar", "com.google.android.calendar");
            case ALARM: return go(AlarmClock.ACTION_SHOW_ALARMS);
            case CALC:
                for (String p : new String[]{"com.sec.android.app.popupcalculator", "com.google.android.calculator"}) {
                    Intent i = c.getPackageManager().getLaunchIntentForPackage(p);
                    if (i != null && start(i)) return false;
                }
                start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR));
                return false;
        }
        return go(Settings.ACTION_SETTINGS);
    }

    /** Opens the first of these apps that is installed. Returns true, so the panel stays, only if none is. */
    private boolean app(String name, String... packages) {
        for (String p : packages) {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(p);
            if (i != null && start(i)) return false;
        }
        tell(name + " isn't installed");
        return true;
    }
    private boolean askWrite() {
        start(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + c.getPackageName())));
        return false;
    }
    /** Tries each action in turn. Always returns false, meaning "a screen was opened". */
    private boolean go(String... actions) {
        for (String a : actions) if (start(new Intent(a))) return false;
        return false;
    }
    boolean start(Intent i) {
        if (i == null) return false;
        if (UnlockActivity.locked(c)) {
            if (i.getComponent() == null && i.resolveActivity(c.getPackageManager()) == null) return false;
            UnlockActivity.first(c, () -> start(i)); return true;
        }
        try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; } catch (Exception e) { return false; }
    }
    private boolean act(int a) { CoreService s = CoreService.self; if (s != null) s.globalLater(a); return false; }
    private WifiManager wifi() { return c.getApplicationContext().getSystemService(WifiManager.class); }
    private NotificationManager nm() { return c.getSystemService(NotificationManager.class); }

    float volume() { return audio.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)); }
    void volume(float f) {
        try {
            int v = Math.round(f * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            if (v != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
        } catch (Exception ignored) { }
    }
    float brightness() {
        int v = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
        return (float) Math.sqrt(Math.max(0, Math.min(255, v) - 1) / 254f);
    }
    boolean canBright() { return Settings.System.canWrite(c); }
    void brightness(float f) {
        if (!canBright()) return;
        ContentResolver r = c.getContentResolver();
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, 1 + Math.round(254 * f * f));
    }
    void askBrightness() { askWrite(); }

    MediaController media() {
        try {
            List<MediaController> l = c.getSystemService(MediaSessionManager.class)
                .getActiveSessions(new ComponentName(c, NotifService.class));
            for (MediaController m : l) if (playing(m)) return m;
            return l.isEmpty() ? null : l.get(0);
        } catch (Exception e) { return null; }
    }
    static boolean playing(MediaController m) {
        PlaybackState s = m == null ? null : m.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }
    String carrier() {
        try {
            String s = c.getSystemService(TelephonyManager.class).getNetworkOperatorName();
            return s == null || s.isEmpty() ? "No service" : s;
        } catch (Exception e) { return ""; }
    }
    int battery() { return c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY); }
    boolean charging() { return c.getSystemService(BatteryManager.class).isCharging(); }
}
