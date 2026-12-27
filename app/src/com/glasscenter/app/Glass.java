package com.glasscenter.app;

import android.content.Context;
import android.graphics.*;

/** Draws the blurred backdrop and refracting glass shapes on top of it. Coordinates are screen pixels. */
final class Glass {
    /** The glass itself. With blend it mixes three pictures, otherwise it reads just one, which is faster. */
    private static String source(boolean blend) { return
        "uniform shader bg;" + (blend ? "uniform shader bg2; uniform shader bg3; uniform float s2; uniform float s3; uniform float3 mx;" : "") +
        "uniform float2 c; uniform float2 h; uniform float r; uniform float s;" +
        "uniform float bend; uniform float a; uniform float u;" +
        "uniform float4 tint; uniform float4 wash;" +
        "uniform float4 cam; uniform float2 mid; uniform float2 lit;" +
        "uniform float lum; uniform float sat; uniform float edge; uniform float fringe;" +
        "float sd(float2 p){ float2 q=abs(p)-h+r; return min(max(q.x,q.y),0.0)+length(max(q,float2(0.0)))-r; }" +
        (blend ? "half3 tap(float2 p){ p=(p-mid-cam.xy)/cam.z+mid; return bg.eval(p*s).rgb*half(mx.x)+bg2.eval(p*s2).rgb*half(mx.y)+bg3.eval(p*s3).rgb*half(mx.z); }"
            : "half3 tap(float2 p){ p=(p-mid-cam.xy)/cam.z+mid; return bg.eval(p*s).rgb; }") +
        "half4 main(float2 p){" +
        " float2 q=p-c; float d=sd(q); if(d>1.0) return half4(0.0);" +
        " float2 g=float2(sd(q+float2(1.0,0.0))-sd(q-float2(1.0,0.0)), sd(q+float2(0.0,1.0))-sd(q-float2(0.0,1.0)));" +
        " float2 n=g/max(length(g),0.001);" +
        // curved rim: light entering near the edge is pulled from further inside, as in a thick lens
        " float t=min(min(h.x,h.y)*0.75,34.0*u); float x=clamp(1.0+d/t,0.0,1.0);" +
        " float lens=1.0-sqrt(max(1.0-x*x,0.0));" +
        " float2 o=n*lens*bend*150.0*u;" +
        " half3 col=half3(tap(p-o*(1.0-fringe)).r, tap(p-o).g, tap(p-o*(1.0+fringe)).b);" +
        " float l=dot(col,half3(0.299,0.587,0.114));" +
        " col=max(mix(half3(l),col,sat),0.0)*lum+0.05;" +
        " col=mix(col,half3(wash.rgb),wash.a);" +
        " col=mix(col,half3(tint.rgb),tint.a);" +
        " float2 L=normalize(float2(-0.5,-0.85)+lit); float k=dot(n,L);" +
        " float line=smoothstep(-2.6*u,-0.9*u,d);" +
        " float glow=smoothstep(-16.0*u,0.0,d);" +
        " float spec=0.20+0.60*pow(abs(k),2.0);" +
        " col+=edge*(line*spec*0.75+glow*glow*(0.05+0.10*max(k,0.0)));" +
        " float cov=clamp(0.5-d,0.0,1.0)*a;" +
        " return half4(clamp(col,0.0,1.0)*cov,cov); }"; }

    final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint back = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Compiled once for the whole app: [0] samples one picture, [1] blends three. Compiling takes long enough to drop frames. */
    private static final RuntimeShader[] SH = new RuntimeShader[2];
    private static final Glass[] OWNER = new Glass[2];
    private static final int[] SEEN = new int[2];
    private RuntimeShader sh;
    private float bend, lum, sat, edge, fringe, tintA; private int tintC;
    /** Goes up whenever anything drawn through this glass has to be drawn again. */
    int version;
    static void warm() {
        if (SH[0] != null) return;
        SH[1] = new RuntimeShader(source(true));
        SH[0] = new RuntimeShader(source(false));
    }
    private Shot old, mid, cur;
    private float mix = 1;
    private float dim;
    private float u = 1;
    private int w, hgt;
    private final RectF dst = new RectF(); private final Matrix place = new Matrix();

    void setup(Context c, Shot b, int w, int h, float unit) {
        this.w = w; hgt = h; u = unit;
        dim = Prefs.get(c, "dim");
        if (b == null) { Bitmap f = fallback(); b = new Shot(f, f); }
        warm();
        bend = Prefs.get(c, "bend"); lum = 0.2f + 0.84f * Prefs.get(c, "light"); sat = 2.5f * Prefs.get(c, "color");
        edge = 2 * Prefs.get(c, "edge"); fringe = 0.2f * Prefs.get(c, "fringe"); tintC = Prefs.tintColor(c); tintA = 0.6f * Prefs.get(c, "tint");
        show(b);
    }
    /** Points the shared shader at this glass, only when it was used for something else in between. */
    private void use() {
        int n = old == cur ? 0 : 1;
        sh = SH[n];
        if (OWNER[n] == this && SEEN[n] == version) return;
        OWNER[n] = this; SEEN[n] = version;
        input("bg", "s", old.glass);
        if (n == 1) {
            input("bg2", "s2", mid.glass); input("bg3", "s3", cur.glass);
            set("mx", (1 - mix) * (1 - mix) / 2, 0.5f + mix - mix * mix, mix * mix / 2);
        }
        set("u", u); set("bend", bend); set("lum", lum); set("sat", sat); set("edge", edge); set("fringe", fringe);
        set("wash", Color.red(tintC) / 255f, Color.green(tintC) / 255f, Color.blue(tintC) / 255f, tintA);
    }

    private void set(String name, float... v) { sh.setFloatUniform(name, v); }

    private void input(String name, String size, Bitmap b) {
        BitmapShader bs = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        bs.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
        sh.setInputShader(name, bs);
        set(size, b.getWidth() / (float) w);
    }
    /** Shows this picture at once. */
    void show(Shot s) { old = mid = cur = s; mix(1); }
    /**
     * Adds a newer picture. Three are blended with weights that glide (a quadratic B-spline), so the change never
     * stops and starts at each picture the way a plain cross-fade does.
     */
    void feed(Shot next) { if (cur == null) return; old = mid; mid = cur; cur = next; mix(0); }
    void mix(float t) {
        mix = t; version++;
    }

    boolean ready() { return cur != null; }

    void backdrop(Canvas c, float alpha) {
        int a = (int) (255 * Math.max(0, Math.min(1, alpha)));
        float w0 = (1 - mix) * (1 - mix) / 2, w1 = 0.5f + mix - mix * mix;
        if (old == cur) picture(c, cur.back, a);
        else {
            picture(c, old.back, a);
            picture(c, mid.back, (int) (a * w1 / (w0 + w1)));
            picture(c, cur.back, (int) (a * mix * mix / 2));
        }
        c.drawColor(Color.argb((int) (a * dim), 0, 0, 0));
    }

    private float camX, camY, zoom = 1, litX, litY;
    /** Slides and enlarges the picture behind the glass, and turns the light on its edges. */
    void camera(float x, float y, float zoom, float litX, float litY) { camX = x; camY = y; this.zoom = zoom; this.litX = litX; this.litY = litY; }

    private void picture(Canvas c, Bitmap b, int a) {
        float mx = w / 2f, my = hgt / 2f, bh = b.getHeight() * w / (float) b.getWidth();
        dst.set(mx - mx * zoom + camX, my - my * zoom + camY, mx + (w - mx) * zoom + camX, my + (bh - my) * zoom + camY);
        back.setAlpha(a);
        if (camX == 0 && camY == 0) { c.drawBitmap(b, null, dst, back); return; }
        // moved by the parallax: the outermost pixels continue, so no gap opens at the edge
        BitmapShader wide = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        place.setRectToRect(new RectF(0, 0, b.getWidth(), b.getHeight()), dst, Matrix.ScaleToFit.FILL); wide.setLocalMatrix(place);
        back.setShader(wide); c.drawRect(0, 0, w, hgt, back); back.setShader(null);
    }

    void shape(Canvas c, RectF r, float radius, int tint, float amount, float alpha) {
        if (alpha <= 0.004f || r.width() <= 2) return;
        use();
        set("c", r.centerX(), r.centerY());
        set("h", r.width() / 2, r.height() / 2);
        set("r", Math.min(radius, Math.min(r.width(), r.height()) / 2));
        set("a", Math.min(1, alpha));
        set("cam", camX, camY, zoom, 0); set("mid", w / 2f, hgt / 2f); set("lit", litX, litY);
        set("tint", Color.red(tint) / 255f, Color.green(tint) / 255f, Color.blue(tint) / 255f, amount);
        p.setShader(sh);
        c.drawRect(r.left - 1, r.top - 1, r.right + 1, r.bottom + 1, p);
    }

    /** Used only when Android refuses to hand over a picture of the screen. */
    static Bitmap fallback() {
        Bitmap b = Bitmap.createBitmap(108, 234, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b); Paint p = new Paint();
        c.drawColor(0xFF1B1C1F);
        blob(c, p, 20, 30, 90, 0xFF55585F); blob(c, p, 100, 95, 80, 0xFF3E4A57);
        blob(c, p, 10, 160, 80, 0xFF4A4648); blob(c, p, 90, 225, 80, 0xFF6A6E75);
        return b;
    }
    private static void blob(Canvas c, Paint p, float x, float y, float r, int col) {
        p.setShader(new RadialGradient(x, y, r, col, col & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 108, 234, p);
    }

    /** The two blurred copies of the screen: one for behind the panel, one seen through the glass. */
    static final class Shot {
        final Bitmap back, glass;
        Shot(Bitmap back, Bitmap glass) { this.back = back; this.glass = glass; }
    }
    static Shot shot(Context c, Bitmap src) {
        int a = Prefs.raw(c, "bgblur"), b = Prefs.raw(c, "glblur");
        Bitmap x = blur(src, a);
        return new Shot(x, a == b ? x : blur(src, b));
    }

    /** Three box blurs on a reduced copy. amount is 0..100, where 100 is a 90 px spread on a 1080 px wide screen. */
    static Bitmap blur(Bitmap src, int amount) {
        float sigma = amount * 0.9f * src.getWidth() / 1080f;
        int f = sigma < 1 ? 1 : sigma < 10 ? 2 : 4;
        int w = Math.max(8, src.getWidth() / f), h = Math.max(8, src.getHeight() / f);
        Bitmap in = f == 4 ? Bitmap.createScaledBitmap(src, w * 2, h * 2, true) : src;
        Bitmap small = Bitmap.createScaledBitmap(in, w, h, true);
        if (f == 1) return small == src ? src.copy(Bitmap.Config.ARGB_8888, false) : small;
        if (small == src || small.getConfig() != Bitmap.Config.ARGB_8888 || !small.isMutable())
            small = small.copy(Bitmap.Config.ARGB_8888, true);
        int[] a = new int[w * h], b = new int[w * h];
        small.getPixels(a, 0, w, 0, 0, w, h);
        float s = sigma / f;
        int rad = Math.max(1, Math.round((float) (Math.sqrt(1 + 4 * s * s) - 1) / 2)); // three passes spread sqrt(r*r + r)
        for (int i = 0; i < 3; i++) { box(a, b, w, h, rad); box(b, a, h, w, rad); }
        for (int i = 0; i < a.length; i++) a[i] |= 0xFF000000;
        small.setPixels(a, 0, w, 0, 0, w, h);
        return small;
    }
    /** Horizontal box blur that also transposes, so calling it twice does both directions. */
    private static void box(int[] in, int[] out, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int o = y * w, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int q = in[o + Math.min(w - 1, Math.max(0, i))];
                sr += q >> 16 & 255; sg += q >> 8 & 255; sb += q & 255;
            }
            for (int x = 0; x < w; x++) {
                out[x * h + y] = (sr / n) << 16 | (sg / n) << 8 | (sb / n);
                int p = in[o + Math.min(w - 1, x + r + 1)], m = in[o + Math.max(0, x - r)];
                sr += (p >> 16 & 255) - (m >> 16 & 255);
                sg += (p >> 8 & 255) - (m >> 8 & 255);
                sb += (p & 255) - (m & 255);
            }
        }
    }
}
