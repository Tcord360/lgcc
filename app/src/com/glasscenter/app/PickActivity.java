package com.glasscenter.app;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.net.wifi.*;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The menu behind a long press on Wi-Fi or Bluetooth: what is around or paired, and a tap connects to it. */
public class PickActivity extends Activity {
    static final String BT = "bluetooth";
    static Intent menu(Context c, boolean bluetooth) {
        return new Intent(c, PickActivity.class).putExtra(BT, bluetooth).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private Ui ui; private float d; private boolean bluetooth;
    private LinearLayout list;
    private String note = "";
    private String asking; // the network whose password is being typed
    private String trying; private int added = -1; private long since;
    private final Map<Integer, BluetoothProfile> profiles = new HashMap<>();
    private String drawn = "";

    private final Runnable tick = new Runnable() {
        @Override public void run() { follow(); build(false); main.postDelayed(this, 1000); }
    };
    private final BroadcastReceiver scanned = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { build(false); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Ui(this); d = getResources().getDisplayMetrics().density;
        bluetooth = getIntent().getBooleanExtra(BT, false);

        FrameLayout back = new FrameLayout(this); back.setBackgroundColor(0x99000000); back.setFitsSystemWindows(true);
        back.setOnClickListener(v -> finish());
        LinearLayout sheet = new LinearLayout(this); sheet.setOrientation(LinearLayout.VERTICAL); sheet.setClickable(true);
        sheet.setBackground(round(ui.bg, 32)); sheet.setPadding(dp(16), dp(20), dp(16), dp(16));
        TextView title = text(bluetooth ? "Bluetooth" : "Wi-Fi", 24, ui.text, false); title.setPadding(dp(8), 0, 0, dp(14));
        sheet.addView(title);
        ScrollView s = new ScrollView(this); s.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); s.addView(list);
        sheet.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout foot = new LinearLayout(this); foot.setPadding(0, dp(10), 0, 0);
        TextView more = pill(bluetooth ? "Pair new device" : "Wi-Fi settings", false), done = pill("Done", true);
        more.setOnClickListener(v -> settings()); done.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, -2, 1); half.rightMargin = dp(10);
        foot.addView(more, half); foot.addView(done, new LinearLayout.LayoutParams(0, -2, 1));
        sheet.addView(foot);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.62f), Gravity.BOTTOM);
        p.setMargins(dp(10), 0, dp(10), dp(10));
        back.addView(sheet, p);
        setContentView(back);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        if (bluetooth) {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            BluetoothProfile.ServiceListener l = new BluetoothProfile.ServiceListener() {
                @Override public void onServiceConnected(int n, BluetoothProfile proxy) { profiles.put(n, proxy); build(false); }
                @Override public void onServiceDisconnected(int n) { profiles.remove(n); }
            };
            if (a != null) try { a.getProfileProxy(this, l, BluetoothProfile.A2DP); a.getProfileProxy(this, l, BluetoothProfile.HEADSET); } catch (Exception ignored) { }
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        }
    }
    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { scan(); build(true); }

    @Override protected void onResume() {
        super.onResume();
        if (!bluetooth) { registerReceiver(scanned, new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)); scan(); }
        build(true);
        main.postDelayed(tick, 1000);
    }
    @Override protected void onPause() {
        main.removeCallbacks(tick);
        if (!bluetooth) unregisterReceiver(scanned);
        super.onPause();
    }
    @Override protected void onDestroy() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a != null) for (Map.Entry<Integer, BluetoothProfile> e : profiles.entrySet()) try { a.closeProfileProxy(e.getKey(), e.getValue()); } catch (Exception ignored) { }
        super.onDestroy();
    }

    private void settings() {
        try { startActivity(new Intent(bluetooth ? Settings.ACTION_BLUETOOTH_SETTINGS : Settings.ACTION_WIFI_SETTINGS)); } catch (Exception ignored) { }
        finish();
    }

    /** Lists again, but only when something changed, so a finger or a half typed password isn't interrupted. */
    private void build(boolean always) {
        if (asking != null && !always) return;
        List<String[]> rows = new ArrayList<>(); // name, second line, key
        String empty = null; String fix = null; Runnable fixed = null;
        try {
            if (bluetooth) {
                BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                if (a == null) empty = "This phone has no Bluetooth";
                else if (!a.isEnabled()) { empty = "Bluetooth is off"; fix = "Turn it on"; fixed = a::enable; }
                else {
                    for (BluetoothDevice v : a.getBondedDevices()) {
                        String name = v.getName() == null ? v.getAddress() : v.getName();
                        boolean on = connected(v);
                        rows.add(new String[]{name, on ? "Connected \u00b7 tap to disconnect" : v.getAddress().equals(trying) ? "Connecting\u2026" : "Paired", v.getAddress()});
                    }
                    rows.sort((x, y) -> x[1].startsWith("Connected") != y[1].startsWith("Connected") ? (x[1].startsWith("Connected") ? -1 : 1) : x[0].compareToIgnoreCase(y[0]));
                    if (rows.isEmpty()) empty = "No paired devices yet";
                }
            } else {
                WifiManager w = wifi();
                if (!w.isWifiEnabled()) { empty = "Wi-Fi is off"; fix = "Turn it on"; fixed = () -> { w.setWifiEnabled(true); main.postDelayed(this::scan, 1500); }; }
                else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    empty = "Android only shows nearby networks to apps allowed to use your location";
                    fix = "Allow"; fixed = () -> requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
                } else if (Build.VERSION.SDK_INT >= 28 && !getSystemService(LocationManager.class).isLocationEnabled()) {
                    empty = "Turn Location on to see nearby networks";
                    fix = "Location settings"; fixed = () -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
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

        StringBuilder now = new StringBuilder(note).append(empty).append(asking);
        for (String[] r : rows) now.append(r[0]).append(r[1].replaceAll(" \u00b7 (Strong|Good|Weak)", ""));
        if (!always && now.toString().equals(drawn)) return;
        drawn = now.toString();
        list.removeAllViews();
        if (!note.isEmpty()) add(text(note, 14, ui.soft, false), 8);
        if (empty != null) { TextView t = text(empty, 16, ui.soft, false); t.setPadding(dp(8), dp(8), dp(8), dp(12)); add(t, 0); }
        if (fix != null) { Runnable r = fixed; TextView t = pill(fix, true); t.setOnClickListener(v -> { try { r.run(); } catch (Exception e) { settings(); } }); add(t, 8); }
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.VERTICAL);
            boolean on = r[1].startsWith("Connected");
            row.setBackground(round(on ? ui.strong : ui.group, 20)); row.setPadding(dp(18), dp(12), dp(18), dp(12));
            row.addView(text(r[0], 16, on ? ui.onStrong : ui.text, true));
            row.addView(text(r[1], 13, on ? ui.onStrong : ui.soft, false));
            String key = r[2];
            row.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); if (bluetooth) device(key); else network(key); });
            add(row, 6);
            if (key.equals(asking)) password(key);
        }
    }

    // ---- Wi-Fi ----

    private WifiManager wifi() { return getApplicationContext().getSystemService(WifiManager.class); }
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
        asking = null; note = "";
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
        EditText e = new EditText(this);
        e.setHint("Password"); e.setTextColor(ui.text); e.setHintTextColor(ui.soft); e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setBackground(round(ui.group, 20)); e.setPadding(dp(18), dp(14), dp(18), dp(14));
        add(e, 6);
        TextView go = pill("Connect", true);
        go.setOnClickListener(v -> {
            String word = e.getText().toString();
            if (word.length() < 8) { e.setError("At least 8 characters"); return; }
            asking = null;
            try {
                WifiConfiguration c = new WifiConfiguration();
                c.SSID = "\"" + ssid + "\""; c.preSharedKey = "\"" + word + "\"";
                join(ssid, wifi().addNetwork(c), true);
            } catch (Exception x) { settings(); }
        });
        add(go, 12);
        e.requestFocus();
        e.postDelayed(() -> getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(e, 0), 100);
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
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0)); return t;
    }
    private TextView pill(String s, boolean strong) {
        TextView t = text(s, 15, strong ? ui.onStrong : ui.text, true); t.setGravity(Gravity.CENTER);
        t.setBackground(round(strong ? ui.strong : ui.group, 26)); t.setPadding(0, dp(14), 0, dp(14)); return t;
    }
    private void add(View v, int below) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.bottomMargin = dp(below); list.addView(v, p); }
    private GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(r)); return g; }
    private int dp(float v) { return Math.round(v * d); }
}
