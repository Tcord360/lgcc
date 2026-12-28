package com.glasscenter.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** Nothing to see: asks what Android wants asked before a screen recording, then hands over to RecordService. */
public class RecordActivity extends Activity {
    private boolean asked;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) { asked = b.getBoolean("asked"); return; }
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO);
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        if (need.isEmpty()) ask(); else requestPermissions(need.toArray(new String[0]), 1);
    }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putBoolean("asked", asked); }
    /** Without the microphone it records without sound. */
    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { ask(); }

    private void ask() {
        if (asked) return;
        asked = true;
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        try {
            // the whole screen, without the extra question of which app
            startActivityForResult(Build.VERSION.SDK_INT >= 34 ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) : m.createScreenCaptureIntent(), 2);
        } catch (Exception e) { Toast.makeText(this, "This phone didn't allow recording", Toast.LENGTH_LONG).show(); finish(); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result == RESULT_OK && data != null) startForegroundService(new Intent(this, RecordService.class).putExtra("result", result).putExtra("data", data));
        finish();
    }
}
