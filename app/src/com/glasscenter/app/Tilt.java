package com.glasscenter.app;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * How far the phone has been turned since the panel opened, from the gyroscope. It slowly takes the way the phone is
 * being held as the new middle, so the picture never stays pushed to one side.
 */
final class Tilt implements SensorEventListener {
    /** -1 to 1. x: the right edge turned away. y: the top edge turned away. */
    float x, y;
    private final SensorManager m; private final Sensor s; private final Runnable moved;
    private final float[] now = new float[9], base = new float[9], turn = new float[3];
    private boolean has; private float cx, cy; private long at;

    Tilt(Context c, Runnable moved) {
        this.moved = moved;
        m = c.getSystemService(SensorManager.class);
        Sensor q = m.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        s = q != null ? q : m.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }
    static boolean on(Context c) { return Prefs.raw(c, "parallax") == 1; }
    void start() { has = false; x = y = cx = cy = 0; if (s != null) m.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME); }
    void stop() { m.unregisterListener(this); }

    @Override public void onAccuracyChanged(Sensor s, int a) { }
    @Override public void onSensorChanged(SensorEvent e) {
        SensorManager.getRotationMatrixFromVector(now, e.values.length > 4 ? java.util.Arrays.copyOf(e.values, 4) : e.values);
        feed(now, e.timestamp);
    }
    void feed(float[] r, long nanos) {
        float dt = has ? Math.max(0, Math.min(0.1f, (nanos - at) / 1e9f)) : 0;
        at = nanos;
        if (!has) { System.arraycopy(r, 0, base, 0, 9); has = true; return; }
        SensorManager.getAngleChange(turn, r, base);
        float ax = turn[2], ay = turn[1];
        if (Math.abs(ax) > 1.1f || Math.abs(ay) > 1.1f) { System.arraycopy(r, 0, base, 0, 9); cx = -x * RANGE; cy = -y * RANGE; return; }
        cx += (ax - cx) * dt * 0.45f; cy += (ay - cy) * dt * 0.45f;
        float nx = clamp((ax - cx) / RANGE), ny = clamp((ay - cy) / RANGE);
        boolean far = Math.abs(nx - x) > 0.004f || Math.abs(ny - y) > 0.004f;
        if (far) { x = nx; y = ny; moved.run(); }
    }
    private static final float RANGE = 0.32f; // about 18 degrees
    private static float clamp(float v) { return Math.max(-1, Math.min(1, v)); }
}
