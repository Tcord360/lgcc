package com.glasscenter.app;

import android.app.Activity;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

/** Explains the one ADB command: first what it does and the risks, then the steps. */
public class AdbActivity extends Activity {
    private static final String DIR = "./adb shell sh /sdcard/Android/data/" + Power.PKG + "/files/";
    static String command(Context c) { return DIR + "start.sh"; }
    static String undo(Context c) { return DIR + "stop.sh"; }

    private Ui ui; private float d; private LinearLayout col; private boolean understood, wasDone;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable check = new Runnable() {
        @Override public void run() { if (ok() != wasDone) build(); main.postDelayed(this, 1000); }
    };

    private boolean ok() { return Helper.allowed(this) && Link.ready(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Link.prepare(this);
        ui = new Ui(this); d = getResources().getDisplayMetrics().density;
        if (b != null) understood = b.getBoolean("understood");
        ScrollView s = new ScrollView(this); s.setBackgroundColor(ui.bg); s.setFitsSystemWindows(true); s.setVerticalScrollBarEnabled(false);
        if (!ui.night) s.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setPadding(dp(16), dp(28), dp(16), dp(32));
        s.addView(col); setContentView(s);
        build();
    }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putBoolean("understood", understood); }
    @Override protected void onResume() { super.onResume(); main.post(check); }
    @Override protected void onPause() { main.removeCallbacks(check); super.onPause(); }
    @Override public void onBackPressed() { if (understood && !wasDone) { understood = false; build(); } else super.onBackPressed(); }

    private void build() {
        col.removeAllViews();
        wasDone = ok();
        if (wasDone) done(); else if (Helper.allowed(this) && Prefs.of(this).getBoolean("helped", false)) again(); else if (understood) steps(); else warning();
    }

    private void warning() {
        title("Read this first");
        card(null, "Android doesn't let any app switch things like hotspot, mobile data or airplane mode. ADB, the tool developers use from a computer, can. This one command starts a small Glass Center helper with ADB's rights.");
        card("What it is used for",
            "\u2022 Hotspot, mobile data, airplane mode, power saving, NFC, location, dark mode, Eye comfort shield, Always On Display and Extra dim\n\u2022 Opening Screen recorder, Quick Share, Dolby Atmos and Modes\n\u2022 Real-time background\n\nThe helper can only do what is on this list, and only when Glass Center asks. Glass Center uses the internet only to fetch its own updates from GitHub, and the helper never uses it.");
        card("What it does not do",
            "\u2022 It does not root the phone or unlock the bootloader, so it does not trip Knox\n\u2022 It does not change, replace or delete system files\n\u2022 It does not change any setting until you tap a control");
        card("What to watch out for",
            "\u2022 ADB's rights are strong. The helper keeps them in the background until you restart the phone\n\u2022 After every restart you have to run the command again\n\u2022 You need USB debugging. While it is on, anyone with your unlocked phone and a cable could use it\n\u2022 Some banking and work apps refuse to run while USB debugging is on\n\u2022 If this is a work phone, ask first: your company may not allow it\n\u2022 Only run the exact command on the next screen. Other ADB commands can do real harm");
        card("Undoing it", "Run the undo command on the next screen, or uninstall Glass Center.");
        button("I understand, show me how", true, () -> { understood = true; build(); });
        button("Not now", false, this::finish);
    }

    private void steps() {
        title("Set it up");
        card("1. On your phone", "Open Settings > About phone > Software information and tap Build number seven times. Then open Settings > Developer options and turn on USB debugging. If it is greyed out, turn off Auto Blocker under Security and privacy first.");
        card("2. On your computer", "Download \"SDK Platform Tools\" from developer.android.com and unpack it. Open a terminal in that folder: Terminal on a Mac, PowerShell on Windows.");
        card("3. Connect", "Plug the phone in with a USB cable and tap Allow on the phone.");
        card("4. Run this one command", "It works as it is on a Mac and in PowerShell. Only in the old Windows Command Prompt, leave out the ./ at the start.");
        code(command(this));
        card("5. Check", "This screen changes by itself when it worked.");
        status("Waiting for the command\u2026");
        card("To undo it later", null);
        code(undo(this));
    }

    private void again() {
        title("Run the command again");
        card(null, "The helper isn't running. It stops when the phone restarts, and it can stop when you turn USB debugging off.");
        card("Connect your phone and run this", "Turn on USB debugging first if it is off. Open the terminal in the platform-tools folder.");
        code(command(this));
        status("Waiting for the command\u2026");
        stops();
        button("Show all the steps", false, () -> { Prefs.of(this).edit().putBoolean("helped", false).apply(); understood = true; build(); });
        button("Not now", false, this::finish);
    }

    private void done() {
        Prefs.of(this).edit().putBoolean("helped", true).apply();
        title("All set");
        card(null, "The helper is running. All controls now switch directly, without Samsung's panel. You can turn on Real-time background in the Glass tab.");
        card("USB debugging", "You can unplug the cable. Then try turning USB debugging off and tap a control. If this message comes back, your phone needs USB debugging to stay on for the helper.");
        card("After a restart", "Run the same command again.");
        stops();
        card("To undo it", "Turn off Real-time background first, then run this, or uninstall the app.");
        code(undo(this));
        button("Done", true, this::finish);
    }

    /** What usually ends the helper, and the record of what happened this time. */
    private void stops() {
        card("If it stops by itself", "In Developer options, set Default USB configuration to \"Charging phone only\" (or \"No data transfer\"), turn on Disable adb authorization timeout, and leave USB debugging on. Turn off Auto Blocker under Security and privacy. Then run the command again.");
        button("Open Developer options", false, () -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); } catch (Exception e) { Toast.makeText(this, "Open it from Settings", Toast.LENGTH_SHORT).show(); }
        });
        button("Copy helper report", false, () -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("helper", report()));
            Toast.makeText(this, "Report copied. Paste it in the chat", Toast.LENGTH_SHORT).show();
        });
    }
    private String report() {
        StringBuilder b = new StringBuilder("Glass Center " + Updater.version(this) + ", " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
            + "\nhelper answers: " + (Link.ready() ? "yes" : "no") + "\n");
        b.append("last seen: ").append(read("helper.seen")).append('\n').append(read("helper.log"));
        return b.toString();
    }
    private String read(String name) {
        try { return new String(java.nio.file.Files.readAllBytes(new java.io.File(getExternalFilesDir(null), name).toPath()), "UTF-8").trim(); }
        catch (Exception e) { return "nothing recorded"; }
    }

    private void title(String s) { TextView t = text(s, 28, ui.text, false); t.setPadding(dp(8), 0, 0, dp(18)); col.addView(t); }
    private void card(String head, String body) {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setBackground(round(ui.group, 24)); l.setPadding(dp(20), dp(16), dp(20), dp(16));
        if (head != null) l.addView(text(head, 16, ui.text, true));
        if (body != null) { TextView t = text(body, 15, head == null ? ui.text : ui.soft, false); t.setLineSpacing(dp(3), 1); if (head != null) t.setPadding(0, dp(6), 0, 0); l.addView(t); }
        add(l);
    }
    private void code(String s) {
        TextView t = text(s + "\n\nTap to copy", 14, ui.onStrong, false);
        t.setTypeface(Typeface.MONOSPACE); t.setBackground(round(ui.strong, 24)); t.setPadding(dp(20), dp(16), dp(20), dp(16)); t.setLineSpacing(dp(3), 1);
        t.setOnClickListener(v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("adb", s));
            Toast.makeText(this, "Command copied", Toast.LENGTH_SHORT).show();
        });
        add(t);
    }
    private void status(String s) { TextView t = text(s, 15, ui.soft, true); t.setGravity(Gravity.CENTER); t.setPadding(0, dp(6), 0, dp(14)); col.addView(t); }
    private void button(String s, boolean main, Runnable r) {
        TextView t = text(s, 16, main ? ui.onStrong : ui.text, true); t.setGravity(Gravity.CENTER); t.setBackground(round(main ? ui.strong : ui.group, 26)); t.setPadding(0, dp(15), 0, dp(15));
        t.setOnClickListener(v -> r.run()); add(t);
    }
    private void add(View v) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); p.bottomMargin = dp(12); col.addView(v, p); }
    private GradientDrawable round(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(r)); return g; }
    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color); t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0)); return t;
    }
    private int dp(float v) { return Math.round(v * d); }
}
