package com.glasscenter.app;

import android.Manifest;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.net.wifi.*;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * The menu behind a long press on Wi-Fi or Bluetooth: a pane of the same glass, inside the control center, with what
 * is around or paired. A tap connects to it.
 */
final class Picker extends FrameLayout {
    private final Host host;
    private final Sys sys;
    private final boolean bluetooth;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float d;
    private final RectF pane = new RectF();
    private final LinearLayout sheet, list;
    private final TextView power;
    private String note = "";
    private String asking; // the network whose password is being typed
    private String trying; private int added = -1; private long since;
    private final Map<Integer, BluetoothProfile> profiles = new HashMap<>();
    private String drawn = "";
    private boolean listening;

    private static final int SOFT = 0xB3FFFFFF, DARK = 0xFF16171A;

    private final Runnable tick = new Runnable() {
        @Override public void run() { follow(); build(false); main.postDelayed(this, 1000); }
    };
    private final BroadcastReceiver scanned = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { build(false); }
    };

    Picker(Context c, Host host, Sys sys, boolean bluetooth, int top) {
        super(c);
        this.host = host; this.sys = sys; this.bluetooth = bluetooth;
        d = c.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setOnClickListener(v -> host.closeMenu()); // a tap beside the pane goes back to the controls

        sheet = new LinearLayout(c); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setClickable(true);
        sheet.setPadding(dp(16), dp(18), dp(16), dp(16));
        LinearLayout head = new LinearLayout(c); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(dp(8), 0, 0, dp(14));
        head.addView(text(bluetooth ? "Bluetooth" : "Wi-Fi", 24, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
        power = pill("", false); power.setPadding(dp(20), dp(8), dp(20), dp(8));
        power.setOnClickListener(v -> { sys.tap(bluetooth ? Sys.BT : Sys.WIFI); main.postDelayed(() -> { scan(); build(true); }, 1200); });
        head.addView(power);
        sheet.addView(head);
        ScrollView s = new ScrollView(c); s.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(c); list.setOrientation(LinearLayout.VERTICAL); s.addView(list);
        sheet.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout foot = new LinearLayout(c); foot.setPadding(0, dp(10), 0, 0);
        TextView more = pill(bluetooth ? "Pair new device" : "Wi-Fi settings", false), done = pill("Done", true);
        more.setOnClickListener(v -> settings()); done.setOnClickListener(v -> host.closeMenu());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1); half.rightMargin = dp(10);
        foot.addView(more, half); foot.addView(done, new LinearLayout.LayoutParams(0, -2, 1));
        sheet.addView(foot);
        // high up, so that a keyboard does not cover the password
        LayoutParams p = new LayoutParams(-1, (int) (c.getResources().getDisplayMetrics().heightPixels * 0.55f), Gravity.TOP);
        p.setMargins(dp(12), top + dp(12), dp(12), 0);
        addView(sheet, p);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Context c = getContext();
        if (bluetooth) {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            BluetoothProfile.ServiceListener l = new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int n, BluetoothProfile proxy) { profiles.put(n, proxy); build(false); }
                @Override public void onServiceDisconnected(int n) { profiles.remove(n); }
            };
            if (a != null) try { a.getProfileProxy(c, l, BluetoothProfile.A2DP); a.getProfileProxy(c, l, BluetoothProfile.HEADSET); } catch (Exception ignored) { }
        } else try {
            c.registerReceiver(scanned, new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)); listening = true;
        } catch (Exception ignored) { }
        scan();
        build(true);
        main.postDelayed(tick, 1000);
    }
    @Override protected void onDetachedFromWindow() {
        main.removeCallbacksAndMessages(null);
        if (listening) { getContext().unregisterReceiver(scanned); listening = false; }
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a != null) for (Map.Entry<Integer, BluetoothProfile> e : profiles.entrySet()) try { a.closeProfileProxy(e.getKey(), e.getValue()); } catch (Exception ignored) { }
        profiles.clear();
        super.onDetachedFromWindow();
    }

    /** The pane itself: the panel's own glass, bending the same picture the buttons do. */
    @Override protected void onDraw(Canvas c) {
        pane.set(sheet.getLeft(), sheet.getTop(), sheet.getRight(), sheet.getBottom());
        if (host.controls.glass.ready()) host.controls.glass.shape(c, pane, dp(34), Color.WHITE, 0.10f, 1);
    }

    private void settings() {
        sys.start(new Intent(bluetooth ? Settings.ACTION_BLUETOOTH_SETTINGS : Settings.ACTION_WIFI_SETTINGS));
        host.hide();
    }

    /** Lists again, but only when something changed, so a finger or a half typed password isn't interrupted. */
    private void build(boolean always) {
        if (asking != null && !always) return;
        Context c = getContext();
        List<String[]> rows = new ArrayList<>(); // name, second line, key
        String empty = null; String fix = null; Runnable fixed = null; boolean on = false;
        try {
            if (bluetooth) {
                BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                if (a == null) empty = "This phone has no Bluetooth";
                else if (!(on = a.isEnabled())) { empty = "Bluetooth is off"; }
                else {
                    for (BluetoothDevice v : a.getBondedDevices()) {
                        String name = v.getName() == null ? v.getAddress() : v.getName();
                        boolean there = connected(v);
                        rows.add(new String[]{name, there ? "Connected \u00b7 tap to disconnect" : v.getAddress().equals(trying) ? "Connecting\u2026" : "Paired", v.getAddress()});
                    }
                    rows.sort((x, y) -> x[1].startsWith("Connected") != y[1].startsWith("Connected") ? (x[1].startsWith("Connected") ? -1 : 1) : x[0].compareToIgnoreCase(y[0]));
                    if (rows.isEmpty()) empty = "No paired devices yet";
                }
            } else {
                WifiManager w = wifi();
                if (!(on = w.isWifiEnabled())) { empty = "Wi-Fi is off"; }
                else if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    empty = "Android only shows nearby networks to apps allowed to use your location";
                    fix = "Allow"; fixed = () -> { sys.start(new Intent(c, PickActivity.class)); host.hide(); };
                } else if (Build.VERSION.SDK_INT >= 28 && !c.getSystemService(LocationManager.class).isLocationEnabled()) {
                    empty = "Turn Location on to see nearby networks";
                    fix = "Turn it on"; fixed = () -> { if (sys.tap(Sys.LOCATION)) main.postDelayed(() -> { scan(); build(true); }, 1200); else host.hide(); };
                } else {
                    Map<String, ScanResult> best = new HashMap<>();
                    for (ScanResult r : w.getScanResults()) {
                        if (r.SSID == null || r.SSID.isEmpty()) continue;
                        ScanResult have = best.get(r.SSID);
                        if (have == null || r.level > have.level) best.put(r.SSID, r);
                    }
                    String now = current();
                    List<ScanResult> found = new ArrayList<>(best.values());
                    found.sort((x, y) -> x.SSID.equals(now) != y.SSID.equals(now) ? (x.SSID.equals(now) ? -1 : 1) : y.level - x.level);
                    for (ScanResult r : found) {
                        int bars = WifiManager.calculateSignalLevel(r.level, 4);
                        String signal = bars >= 3 ? "Strong" : bars == 2 ? "Good" : "Weak";
                        String line = r.SSID.equals(now) ? "Connected" : r.SSID.equals(trying) ? "Connecting\u2026" : saved(r.SSID) >= 0 ? "Saved" : open(r) ? "Open" : "Needs a password";
                        rows.add(new String[]{r.SSID, line + " \u00b7 " + signal, r.SSID});
                    }
                    if (rows.isEmpty()) empty = "Looking for networks\u2026";
                }
            }
        } catch (Exception e) { empty = "The phone didn't give the list. Use the button below"; }

        StringBuilder now = new StringBuilder(note).append(empty).append(asking).append(on);
        for (String[] r : rows) now.append(r[0]).append(r[1].replaceAll(" \u00b7 (Strong|Good|Weak)", ""));
        if (!always && now.toString().equals(drawn)) return;
        drawn = now.toString();
        power.setText(on ? "On" : "Off");
        power.setTextColor(on ? DARK : Color.WHITE);
        power.setBackground(round(on ? 0xE6FFFFFF : 0x2EFFFFFF, 26));
        list.removeAllViews();
        if (!note.isEmpty()) add(text(note, 14, SOFT, false), 8);
        if (empty != null) { TextView t = text(empty, 16, SOFT, false); t.setPadding(dp(8), dp(8), dp(8), dp(12)); add(t, 0); }
        if (fix != null) { Runnable r = fixed; TextView t = pill(fix, true); t.setOnClickListener(v -> { try { r.run(); } catch (Exception e) { settings(); } }); add(t, 8); }
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(c); row.setOrientation(LinearLayout.VERTICAL);
            boolean here = r[1].startsWith("Connected");
            row.setBackground(round(here ? 0xE6FFFFFF : 0x24FFFFFF, 22)); row.setPadding(dp(18), dp(12), dp(18), dp(12));
            row.addView(text(r[0], 16, here ? DARK : Color.WHITE, true));
            row.addView(text(r[1], 13, here ? DARK : SOFT, false));
            String key = r[2];
            row.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); if (bluetooth) device(key); else network(key); });
            add(row, 6);
            if (key.equals(asking)) password(key);
        }
    }

    // ---- Wi-Fi ----

    private WifiManager wifi() { return getContext().getApplicationContext().getSystemService(WifiManager.class); }
    private void scan() { if (!bluetooth) try { wifi().startScan(); } catch (Exception ignored) { } }
    private String current() {
        WifiInfo i = wifi().getConnectionInfo();
        if (i == null || i.getSupplicantState() != SupplicantState.COMPLETED || i.getSSID() == null) return "";
        return i.getSSID().replaceAll("^\"|\"$", "");
    }
    private int saved(String ssid) {
        try {
            List<WifiConfiguration> l = wifi().getConfiguredNetworks();
            if (l != null) for (WifiConfiguration c : l) if (("\"" + ssid + "\"").equals(c.SSID)) return c.networkId;
        } catch (SecurityException ignored) { }
        return -1;
    }
    private ScanResult seen(String ssid) {
        for (ScanResult r : wifi().getScanResults()) if (ssid.equals(r.SSID)) return r;
        return null;
    }
    private static boolean open(ScanResult r) { return !r.capabilities.matches(".*(WEP|PSK|SAE|EAP).*"); }

    private void network(String ssid) {
        if (ssid.equals(current())) return;
        asking = null; note = ""; host.keyboard(false);
        try {
            int id = saved(ssid);
            if (id >= 0) { join(ssid, id, false); return; }
            ScanResult r = seen(ssid);
            if (r == null) return;
            if (open(r)) {
                WifiConfiguration c = new WifiConfiguration();
                c.SSID = "\"" + ssid + "\""; c.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                join(ssid, wifi().addNetwork(c), true);
            } else if (r.capabilities.contains("PSK")) { asking = ssid; build(true); }
            else settings(); // company and other special networks need more than a password
        } catch (Exception e) { settings(); }
    }
    private void password(String ssid) {
        EditText e = new EditText(getContext());
        e.setHint("Password"); e.setTextColor(Color.WHITE); e.setHintTextColor(SOFT); e.setSingleLine(true); e.setLongClickable(false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setBackground(round(0x38FFFFFF, 22)); e.setPadding(dp(18), dp(14), dp(18), dp(14));
        add(e, 6);
        TextView go = pill("Connect", true);
        go.setOnClickListener(v -> {
            String word = e.getText().toString();
            if (word.length() < 8) { note = "A password has at least 8 characters"; asking = null; host.keyboard(false); build(true); return; }
            asking = null; host.keyboard(false);
            try {
                WifiConfiguration c = new WifiConfiguration();
                c.SSID = "\"" + ssid + "\""; c.preSharedKey = "\"" + word + "\"";
                join(ssid, wifi().addNetwork(c), true);
            } catch (Exception x) { settings(); }
        });
        add(go, 12);
        host.keyboard(true);
        e.requestFocus();
        e.postDelayed(() -> getContext().getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(e, 0), 200);
    }
    private void join(String ssid, int id, boolean isNew) {
        WifiManager w = wifi();
        if (id < 0 || !w.disconnect() || !w.enableNetwork(id, true)) { settings(); return; }
        w.reconnect();
        trying = ssid; added = isNew ? id : -1; since = SystemClock.uptimeMillis(); note = "";
        build(true);
    }

    // ---- Bluetooth ----

    private boolean connected(BluetoothDevice v) {
        for (BluetoothProfile p : profiles.values()) if (p.getConnectionState(v) == BluetoothProfile.STATE_CONNECTED) return true;
        return false;
    }
    /** Android has no public way to connect a paired device, so the headphone and call profiles are asked directly. */
    private void device(String address) {
        note = "";
        try {
            BluetoothDevice v = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(address);
            boolean off = connected(v), asked = false;
            for (BluetoothProfile p : profiles.values()) {
                try { asked |= Boolean.TRUE.equals(p.getClass().getMethod(off ? "disconnect" : "connect", BluetoothDevice.class).invoke(p, v)); }
                catch (Exception ignored) { }
            }
            if (!asked) note = "The phone didn't allow that from here. Use the button below for this device";
            trying = !off && asked ? address : null; added = -1; since = SystemClock.uptimeMillis();
        } catch (Exception e) { note = "That didn't work. Use the button below"; }
        build(true);
    }

    /** Watches what was tapped, and says so if it didn't come through. */
    private void follow() {
        if (trying == null) return;
        try {
            boolean there = bluetooth ? connected(BluetoothAdapter.getDefaultAdapter().getRemoteDevice(trying)) : trying.equals(current());
            if (there) trying = null;
            else if (SystemClock.uptimeMillis() - since > 15000) {
                note = bluetooth ? "Couldn't connect. Is the device on and nearby?" : "Couldn't connect to " + trying + ". Check the password";
                if (!bluetooth && added >= 0) wifi().removeNetwork(added); // so a wrong password can be typed again
                trying = null;
            }
        } catch (Exception e) { trying = null; }
    }

    // ---- looks ----

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(getContext()); t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0)); return t;
    }
    private TextView pill(String s, boolean strong) {
        TextView t = text(s, 15, strong ? DARK : Color.WHITE, true); t.setGravity(Gravity.CENTER);
        t.setBackground(round(strong ? 0xE6FFFFFF : 0x2EFFFFFF, 26)); t.setPadding(0, dp(14), 0, dp(14)); return t;
    }
    private void add(View v, int below) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(below); list.addView(v, p); }
    private GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(r)); return g; }
    private int dp(float v) { return Math.round(v * d); }
}
