package com.glasscenter.app;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;

/** Asks for location, which Android wants before it shows nearby networks to the Wi-Fi menu (Picker.java). */
public class PickActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
    }
    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { finish(); }
}
