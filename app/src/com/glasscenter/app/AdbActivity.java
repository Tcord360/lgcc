package com.glasscenter.app;

import android.app.Activity;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;

/** Explains the one ADB command that gives Glass Center a permission: first what it is for, then the steps. */
public class AdbActivity extends Activity {
    static String command(Context c) { return "./adb shell pm grant " + c.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS"; }
    static String undo(Context c) { return "./adb shell pm revoke " + c.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS"; }

    private Ui ui; private float d; private LinearLayout col; private boolean understood, wasDone;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable check = new Runnable() {
        @Override public void run() { if (ok() != wasDone) build(); main.postDelayed(this, 1000); }
    };

    private boolean ok() { return Helper.allowed(this); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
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
        if (wasDone) done(); else if (understood) steps(); else warning();
    }

    private void warning() {
        title("Read this first");
        card(null, "One command from a computer gives Glass Center a permission Android doesn't offer on the phone. It is given once and stays after restarts and updates. Nothing keeps running for it.");
        card("What it is used for", "\u2022 Real-time background\n\u2022 Switching location and Extra dim without opening settings\n\u2022 Making dark mode switch reliably");
        card("What to watch out for",
            "\u2022 The permission lets an app change many system settings\n\u2022 You need USB debugging for the command. You can turn it off afterwards\n\u2022 If this is a work phone, ask first\n\u2022 Only run the exact command on the next screen");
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

    private void done() {
        title("All set");
        card(null, "Glass Center has the permission. It stays after restarts and updates, so there is nothing to run again. You can turn on Real-time background in the Glass tab.");
        card("To undo it", "Turn off Real-time background first, then run this, or uninstall the app.");
        code(undo(this));
        button("Done", true, this::finish);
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
