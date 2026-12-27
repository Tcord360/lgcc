package com.glasscenter.app;

/** Small damped spring, stepped by the view that owns it. */
final class Spring {
    float x, v, target, k, d;
    Spring(float x, float stiffness, float damping) { this.x = target = x; k = stiffness; d = damping; }
    /** Returns true while still moving. */
    boolean step(float dt) {
        if (Float.isNaN(target) || Float.isInfinite(target)) target = 0;
        if (Float.isNaN(x + v) || Float.isInfinite(x + v)) { x = target; v = 0; } // never let one bad number stick
        dt = Math.min(dt, 0.05f);
        int n = Math.max(1, (int) Math.ceil(dt / 0.004f));
        float h = dt / n;
        for (int i = 0; i < n; i++) { v += (-k * (x - target) - d * v) * h; x += v * h; }
        if (Math.abs(x - target) < 0.001f && Math.abs(v) < 0.01f) { x = target; v = 0; return false; }
        return true;
    }
    /** z is the damping ratio: 1 stops dead, lower values overshoot more. */
    void tune(float stiffness, float z) { k = stiffness; d = 2 * z * (float) Math.sqrt(stiffness); }
    void snap(float to) { x = target = to; v = 0; }
}
