package com.glasscenter.app;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** Four tabs: Glass, Controls, Alerts and Setup. */
public class MainActivity extends Activity {
    private Ui ui;
    private LinearLayout page, col, group;
    private ScrollView scroll;
    private Preview preview;
    private Host live;
    private String crash;
    private float d;
    private int tab = -1, scene;
    private boolean more;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        ui = new Ui(this);
        if (b != null) { tab = b.getInt("tab", -1); more = b.getBoolean("more"); scene = b.getInt("scene"); }
        if (tab < 0) tab = listed(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, CoreService.class) ? 0 : 3;
        crash = App.report(this);
        if (crash != null) tab = 3; // no preview while something is wrong
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ui.bg); root.setFitsSystemWindows(true);
        if (!ui.night) root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL);
        root.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(new Ui.Nav(this, ui, new String[]{"Glass", "Controls", "Alerts", "Setup"}, tab, this::show), ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        setContentView(root);
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b); b.putInt("tab", tab); b.putBoolean("more", more); b.putInt("scene", scene);
    }
    @Override protected void onResume() {
        super.onResume();
        Updater.changed = () -> { if (tab == 3) build(true); };
        Updater.peek(this);
        build(true);
    }
    @Override protected void onPause() { Updater.changed = null; super.onPause(); }

    void show(int n) {
        int from = n > tab ? 1 : -1;
        tab = n; build(false);
        page.setTranslationX(from * dp(60)); page.setAlpha(0);
        page.animate().translationX(0).alpha(1).setDuration(420)
            .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f)).start();
    }

    private void build(boolean keep) {
        int at = keep && scroll != null ? scroll.getScrollY() : 0;
        page.removeAllViews(); preview = null; live = null;
        if (tab < 3 && Build.VERSION.SDK_INT >= 33) addPreview();
        scroll = new ScrollView(this); scroll.setVerticalScrollBarEnabled(false);
        col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(16), dp(4), dp(16), dp(24));
        scroll.addView(col);
        page.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        if (Build.VERSION.SDK_INT < 33) col.addView(text("Needs Android 13 or newer", 16, ui.text, false));
        else if (tab == 0) look(); else if (tab == 1) controls(); else if (tab == 2) alerts(); else setup();
        scroll.post(() -> scroll.scrollTo(0, at));
    }

    /** Glass gets a small sample; the other tabs show the top of the real panel, shrunk to fit. */
    private void addPreview() {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(round(0xFF000000, 28)); box.setClipToOutline(true);
        Runnable next = () -> { scene = (scene + 1) % 3; build(true); };
        int w = getResources().getDisplayMetrics().widthPixels, pw = w - 2 * dp(16);
        if (tab == 0) {
            preview = new Preview(this); preview.scene(scene); preview.onTap = next;
            box.addView(preview);
        } else {
            int h = Math.round(w * 2340 / 1080f);
            Sys sys = new Sys(getApplicationContext());
            live = new Host(this, sys, tab == 1);
            live.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { }
                @Override public void onViewDetachedFromWindow(View v) { sys.release(); }
            });
            live.demo = true;
            if (tab == 2) live.notifs.demo();
            live.setShot(Glass.shot(this, Preview.sample(scene, w, h, w / 494f)), dp(20)); live.still();
            live.setPivotX(0); live.setPivotY(0); live.setScaleX(pw / (float) w); live.setScaleY(pw / (float) w);
            box.addView(live, new FrameLayout.LayoutParams(w, h));
            live.kick();
            box.setOnClickListener(v -> next.run());
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(264));
        p.setMargins(dp(16), dp(12), dp(16), dp(8)); page.addView(box, p);
    }

    private void controls() {
        startGroup(null);
        line("Add controls", "Search all controls, supported apps and your installed apps", null).setOnClickListener(v -> startActivity(new Intent(this, AddActivity.class)));
        line("Edit layout", "Move, resize and remove controls, and arrange pages", null).setOnClickListener(v -> {
            if (CoreService.self != null) CoreService.self.openEditor(); else needsSetup();
        });
        animations();
        line("Move or remove the clock", "The clock on the notification screen: hold an empty spot there. A clock for the controls waits in Edit layout", null)
            .setOnClickListener(v -> { if (CoreService.self != null) CoreService.self.open(false); else needsSetup(); });
        startGroup("Shape");
        slider("Size", "cscale", 60, 100); slider("Roundness", "round", 0, 100); slider("Icon size", "icons", 70, 130);
        startGroup("Style");
        choice("Switched-on controls", "iconstyle", "Colored icon", "White tile", "Plain");
        toggle("Carrier and battery", null, "status");
        toggle("Page indicator", "Small dots at the bottom. Swiping works without them too", "pill");
        startGroup(null); open("Try it", true); reset("cscale", "round", "icons", "iconstyle", "status", "pill");
    }
    private void animations() {
        Anim a = Anim.current(this);
        line("Appearance animation", "How the controls come in. Make your own by hand", a == null ? "Default" : a.name)
            .setOnClickListener(v -> startActivity(new Intent(this, AnimActivity.class)));
    }
    private void alerts() {
        startGroup("Clock");
        choice("Font", "clockstyle", Clock.STYLES); choice("Fill", "clockfill", "Solid", "Glass");
        choice("Position", "clockalign", "Left", "Center", "Right"); choice("Layout", "clockstack", "One line", "Stacked");
        choice("Hours", "clockhours", "Phone setting", "12 hour", "24 hour");
        slider("Size", "clocksize", 0, 160); slider("Opacity", "clockalpha", 0, 100); toggle("Date", null, "clockdate");
        startGroup("Swiping");
        choice("Left to right", "swiperight", NotifPanel.SWIPES); choice("Right to left", "swipeleft", NotifPanel.SWIPES);
        startGroup("Cards");
        slider("Size", "nscale", 70, 130); slider("Roundness", "nround", 0, 100); slider("Spacing", "ngap", 0, 100); slider("Whiteness", "nfill", 0, 100);
        int hidden = NotifService.hiddenCount(this);
        if (hidden > 0) line("Show hidden notifications", hidden + " permanent " + (hidden == 1 ? "one is" : "ones are") + " hidden", null).setOnClickListener(v -> { NotifService.showAll(this); build(true); });
        choice("Lines of text", "nlines", "0", "1", "2", "3", "4", "5");
        startGroup(null); open("Try it", false);
        reset("clockstyle", "clockfill", "clockalign", "clockstack", "clockhours", "clocksize", "clockalpha", "clockdate", "swiperight", "swipeleft", "nscale", "nround", "ngap", "nfill", "nlines");
    }
    private void reset(String... keys) {
        line("Reset this tab", null, null).setOnClickListener(v -> { Prefs.reset(this, keys); Helper.apply(this, Helper.wanted(this)); build(true); });
    }
    private void needsSetup() { Toast.makeText(this, "Turn on Accessibility in Setup first", Toast.LENGTH_SHORT).show(); }
    private void choice(String name, String key, String... options) {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(0, dp(12), 0, dp(12));
        TextView t = text(name, 16, ui.text, false); t.setPadding(dp(20), 0, dp(20), dp(8)); box.addView(t);
        HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false); hs.setClipToPadding(false); hs.setPadding(dp(20), 0, dp(12), 0);
        LinearLayout r = new LinearLayout(this);
        int now = Prefs.raw(this, key);
        for (int i = 0; i < options.length; i++) {
            final int n = i; boolean on = i == now;
            TextView o = text(options[i], 14, on ? ui.onStrong : ui.text, true);
            o.setGravity(Gravity.CENTER); o.setMinWidth(dp(44)); o.setPadding(dp(14), 0, dp(14), 0); o.setSelected(on); o.setContentDescription(name + ": " + options[i]);
            o.setBackground(ripple(round(on ? ui.strong : ui.bg, 12)));
            o.setOnClickListener(v -> { Prefs.of(this).edit().putInt(key, n).apply(); build(true); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)); p.rightMargin = dp(8);
            r.addView(o, p);
            if (on) hs.post(() -> hs.scrollTo(Math.max(0, o.getLeft() - dp(60)), 0));
        }
        hs.addView(r); box.addView(hs); group.addView(box);
    }
    private void toggle(String title, String sub, String key) {
        boolean on = Prefs.raw(this, key) == 1;
        LinearLayout r = line(title, sub, null);
        r.addView(mark(on));
        r.setOnClickListener(v -> { Prefs.of(this).edit().putInt(key, on ? 0 : 1).apply(); build(true); });
    }
    private View mark(boolean on) {
        View v = new Ui.Mark(this, ui, on); v.setLayoutParams(new LinearLayout.LayoutParams(dp(50), dp(30))); return v;
    }

    private void setup() {
        TextView h = text("Glass Center", 28, ui.text, false); h.setPadding(dp(8), dp(28), 0, dp(20)); col.addView(h);
        if (crash != null) {
            startGroup(null);
            line("Glass Center crashed", "Tap to copy the report, then paste it in the chat. It stays on this phone until you do.", null).setOnClickListener(v -> {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("crash", crash));
                Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
            });
            line("Dismiss", null, null).setOnClickListener(v -> { App.dismiss(this); crash = null; build(true); });
        }
        startGroup(null);
        boolean on = Prefs.on(this);
        LinearLayout main = line(on ? "On" : "Off", on ? "Swiping down opens Glass Center" : "Swiping down opens Samsung's own panels", null);
        main.addView(mark(on));
        main.setOnClickListener(v -> { CoreService.turn(this, !on); build(true); });
        String pkg = "package:" + getPackageName();
        boolean acc = listed(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, CoreService.class), nls = listed("enabled_notification_listeners", NotifService.class);
        startGroup(null);
        link("Accessibility", "Shows the panels", acc, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        link("Notification access", "Notifications and music", nls, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        link("Modify system settings", "Brightness and rotation", Settings.System.canWrite(this), new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse(pkg)));
        link("Do not disturb access", "Moon tile and silent mode", getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted(),
            new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        if (!acc || !nls) {
            startGroup(null);
            link("Switch greyed out?", "Tap the greyed-out switch once and close the message. Then open App info here, tap the three dots and choose Allow restricted settings.", null,
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse(pkg)));
        }
        startGroup(null);
        boolean swap = Prefs.swap(this);
        LinearLayout r = line("Controls on the left", swap ? "Notifications open from the right" : "Controls now open from the right", null);
        r.addView(mark(swap));
        r.setOnClickListener(v -> { Prefs.of(this).edit().putBoolean("swap", !swap).apply(); build(true); });
        slider("Width of the controls side", "split", 10, 90); slider("Pull distance", "pull", 0, 100);
        toggle("Vibration", null, "haptic");
        startGroup(null);
        toggle("Use on the lock screen", "Opening apps always asks you to unlock first", "lock");
        if (Prefs.raw(this, "lock") == 1) toggle("Unlock for connections", "Wi-Fi, Bluetooth, mobile data, airplane mode, hotspot, location and NFC. Off means anyone holding your phone can switch them", "lockask");
        startGroup(null);
        if (Build.VERSION.SDK_INT >= 34) toggle("Keep floating capsule in front", "For MaterialCapsule and similar apps", "island");
        startGroup(null);
        boolean adb = Helper.allowed(this) && Link.ready();
        line("ADB extras", "Hotspot, mobile data, airplane mode, power saving, screen recorder and more", adb ? "On" : Helper.allowed(this) ? "Not running" : "Needs ADB")
            .setOnClickListener(v -> startActivity(new Intent(this, AdbActivity.class)));
        startGroup("Updates");
        line(Updater.found != null ? "Update to " + Updater.found.name : "Check for updates",
            Updater.status != null ? Updater.status : "Version " + Updater.version(this) + " \u00b7 your settings and layout are kept", null)
            .setOnClickListener(v -> Updater.update(this));
    }

    private void look() {
        HorizontalScrollView hs = new HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
        LinearLayout r = new LinearLayout(this); r.setPadding(0, dp(4), 0, 0);
        int now = current();
        for (int i = 0; i < Prefs.PRESETS.length; i++) {
            final int n = i; boolean on = i == now;
            TextView t = text(Prefs.PRESETS[i], 14, on ? ui.onStrong : ui.text, true);
            t.setGravity(Gravity.CENTER); t.setPadding(dp(16), 0, dp(16), 0);
            t.setBackground(ripple(round(on ? ui.strong : ui.group, 12)));
            t.setOnClickListener(v -> { Prefs.preset(this, n); build(true); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)); p.rightMargin = dp(8);
            r.addView(t, p);
        }
        hs.addView(r); col.addView(hs);

        startGroup("Blur");
        slider("Background", "bgblur", 0, 100); slider("Glass", "glblur", 0, 100); slider("Dimming", "dim", 0, 100);
        if (Build.VERSION.SDK_INT >= 34) toggle("Live background", "Slow color changes, about three a second. Only with button navigation", "live");
        if (Build.VERSION.SDK_INT >= 34) {
            boolean ok = Helper.allowed(this), on = Helper.wanted(this);
            LinearLayout r2 = line("Real-time background", "Follows a video behind the panel, about 20 times a second. Uses more battery.", ok ? null : "Needs ADB");
            if (ok) r2.addView(mark(on));
            r2.setOnClickListener(v -> { if (!ok) startActivity(new Intent(this, AdbActivity.class)); else { Sys.realtime(this, !on); build(true); } });
        }
        startGroup("Glass");
        slider("Edge bending", "bend", 0, 100); slider("Brightness", "light", 0, 100);
        if (more) {
            slider("Color", "color", 0, 100); slider("Edge shine", "edge", 0, 100); slider("Rainbow fringe", "fringe", 0, 100);
            slider("Tint", "tint", 0, 100); swatches();
        }
        LinearLayout m = line(more ? "Show less" : "More options", null, null);
        m.setOnClickListener(v -> { more = !more; build(true); });
        startGroup("Motion");
        animations();
        slider("Bounce", "bounce", 0, 100); slider("Speed", "speed", 0, 100); slider("Ripple", "ripple", 0, 100); slider("Stretch", "stretch", 0, 100);
        toggle("Parallax", "The background and glass shift as you tilt the phone", "parallax");
        if (Tilt.on(this)) slider("Parallax strength", "parallaxamt", 10, 100);
        startGroup(null); open("Try it", true); reset("live", "fast", "parallax", "parallaxamt", "bgblur", "dim", "glblur", "bend", "light", "color", "edge", "fringe", "tint", "tintcolor", "bounce", "speed", "ripple", "stretch");
    }
    private void open(String s, boolean control) {
        line(s, null, null).setOnClickListener(v -> {
            if (CoreService.self != null) CoreService.self.open(control);
            else needsSetup();
        });
    }
    private void swatches() {
        LinearLayout sw = new LinearLayout(this); sw.setPadding(dp(12), 0, dp(12), dp(12));
        for (int c : new int[]{0xFFFFFFFF, 0xFF000000, 0xFF8E9399, 0xFF4778A8, 0xFF4E8F6A, 0xFFC4604F, 0xFFD9A441}) {
            FrameLayout cell = new FrameLayout(this);
            View v = new View(this);
            GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(c);
            boolean on = Prefs.tintColor(this) == c;
            g.setStroke(dp(on ? 3 : 1), on ? ui.soft : ui.track); v.setBackground(g);
            v.setOnClickListener(q -> {
                SharedPreferences.Editor e = Prefs.of(this).edit().putInt("tintcolor", c);
                if (Prefs.raw(this, "tint") == 0) e.putInt("tint", 30); // otherwise picking a color would show nothing
                e.apply(); build(true);
            });
            cell.addView(v, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
            sw.addView(cell, new LinearLayout.LayoutParams(0, dp(44), 1));
        }
        group.addView(sw);
    }
    /** The preset that matches the current values, or -1. */
    private int current() {
        if (Prefs.tintColor(this) != 0xFFFFFFFF) return -1;
        for (int n = 0; n < Prefs.PRESET.length; n++) {
            boolean same = true;
            for (int i = 0; i < Prefs.KEYS.length; i++) same &= Prefs.raw(this, Prefs.KEYS[i]) == Prefs.PRESET[n][i];
            if (same) return n;
        }
        return -1;
    }

    private void startGroup(String title) {
        if (title != null) { TextView t = text(title, 14, ui.soft, true); t.setPadding(dp(16), dp(20), 0, dp(8)); col.addView(t); }
        group = new LinearLayout(this); group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(round(ui.group, 24)); group.setClipToOutline(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (title == null) { p.topMargin = dp(12); }
        col.addView(group, p);
    }
    private LinearLayout line(String title, String sub, String end) {
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setMinimumHeight(dp(56));
        r.setPadding(dp(20), dp(12), dp(20), dp(12)); r.setBackground(ripple(null));
        LinearLayout t = new LinearLayout(this); t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text(title, 16, ui.text, false));
        if (sub != null) t.addView(text(sub, 14, ui.soft, false));
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (end != null) { TextView e = text(end, 14, ui.soft, true); e.setPadding(dp(12), 0, 0, 0); r.addView(e); }
        group.addView(r);
        return r;
    }
    private void link(String title, String sub, Boolean ok, Intent i) {
        line(title, sub, ok == null ? null : ok ? "On" : "Off").setOnClickListener(v -> {
            try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
    }
    private void slider(String name, String key, int min, int max) {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(20), dp(12), dp(20), dp(8));
        LinearLayout top = new LinearLayout(this);
        TextView val = text(Prefs.raw(this, key) + "%", 14, ui.soft, false);
        top.addView(text(name, 16, ui.text, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)); top.addView(val);
        box.addView(top);
        Ui.Slider s = new Ui.Slider(this, ui); s.setMax(max); s.setMin(min); s.setProgress(Prefs.raw(this, key)); s.setContentDescription(name);
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                Prefs.of(MainActivity.this).edit().putInt(key, v).apply();
                val.setText(v + "%");
                if (preview != null) preview.refresh(key.endsWith("blur"));
                if (live != null) live.reload();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { build(true); }
        });
        box.addView(s, ViewGroup.LayoutParams.MATCH_PARENT, dp(44)); group.addView(box);
    }

    private GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(r)); return g; }
    private RippleDrawable ripple(GradientDrawable g) { return new RippleDrawable(ColorStateList.valueOf(ui.track), g, g == null ? round(0xFFFFFFFF, 0) : null); }
    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0));
        return t;
    }
    private boolean listed(String key, Class<?> k) {
        String s = Settings.Secure.getString(getContentResolver(), key);
        if (s == null) return false;
        for (String p : s.split(":")) if (new ComponentName(this, k).equals(ComponentName.unflattenFromString(p))) return true;
        return false;
    }
    private int dp(float v) { return Math.round(v * d); }
}
