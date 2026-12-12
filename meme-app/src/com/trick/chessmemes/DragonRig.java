package com.trick.chessmemes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * The "chess dragon": a creature built procedurally out of black chess pieces —
 * a knight head with a king crown and a glowing red eye, a spine of stacked pieces,
 * two flapping wings with piece "feathers", and a curled tail ending in a pawn.
 * Local units are fractions of the dragon size S; (0,0) is the middle of the body.
 */
public final class DragonRig {
    public float phase;          // wing phase (radians)
    public float time;
    public float flapSpeed = 1f; // 1 = idle hover, 2+ = roaring
    public float appear = 1f;    // 0..1 build-in scale
    public float deathT = -1;    // >= 0 while falling apart
    public float eyeGlow = 1f;

    /** Screen position of the mouth after the last draw (fire comes out here). */
    public float mouthX, mouthY;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private float cx, cy, S, k;
    private int slot;
    private final float[] pt = new float[4];

    public DragonRig() {
        paint.setColorFilter(new LightingColorFilter(0xFFFFFF, 0x262626));
    }

    public void update(float dt) {
        time += dt;
        phase += dt * (float) (Math.PI * 2 * 1.25) * flapSpeed;
        if (deathT >= 0) deathT += dt;
    }

    /** True when the death animation has finished. */
    public boolean gone() {
        return deathT > 2.4f;
    }

    private static float hash(int i) {
        int x = i * 374761393 + 668265263;
        x = (x ^ (x >>> 13)) * 1274126177;
        return ((x ^ (x >>> 16)) & 0xFFFF) / 65535f;
    }

    private void put(Canvas c, int piece, float lx, float ly, float size, float rotDeg) {
        float x = cx + lx * S * k, y = cy + ly * S * k, sz = size * S * k;
        int a = 255;
        if (deathT >= 0) {
            float r = hash(slot), t = deathT;
            x += (r - 0.5f) * S * 0.7f * t;
            y += 0.5f * 1.8f * t * t * (0.6f + r) * S;
            rotDeg += (r - 0.5f) * 900 * t;
            a = (int) (255 * Math.max(0, Math.min(1, 1 - (t - 0.9f) / 1.3f)));
        }
        slot++;
        if (a <= 0 || sz < 1) return;
        Bitmap bm = Assets.BLACK[piece];
        if (bm == null) return;
        src.set(0, 0, bm.getWidth(), bm.getHeight());
        dst.set(x - sz / 2, y - sz / 2, x + sz / 2, y + sz / 2);
        paint.setAlpha(a);
        c.save();
        c.rotate(rotDeg, x, y);
        c.drawBitmap(bm, src, dst, paint);
        c.restore();
    }

    /** Cubic Bezier point + tangent (degrees) into pt[0..2]. */
    private void bez(float[] p, float t) {
        float u = 1 - t;
        float a = u * u * u, b = 3 * u * u * t, cc = 3 * u * t * t, d = t * t * t;
        pt[0] = a * p[0] + b * p[2] + cc * p[4] + d * p[6];
        pt[1] = a * p[1] + b * p[3] + cc * p[5] + d * p[7];
        float dx = 3 * u * u * (p[2] - p[0]) + 6 * u * t * (p[4] - p[2]) + 3 * t * t * (p[6] - p[4]);
        float dy = 3 * u * u * (p[3] - p[1]) + 6 * u * t * (p[5] - p[3]) + 3 * t * t * (p[7] - p[5]);
        pt[2] = (float) Math.toDegrees(Math.atan2(dy, dx));
    }

    private static final int[] CYCLE = {Chess.R, Chess.B, Chess.N, Chess.P, Chess.Q, Chess.B, Chess.R, Chess.P};

    private void wing(Canvas c, float s) {
        float flap = (float) Math.sin(phase);
        float ang = flap * 0.5f;                 // radians
        float th = -s * ang;
        float cos = (float) Math.cos(th), sin = (float) Math.sin(th);
        float shx = s * 0.05f, shy = -0.15f;
        float lift = 0.85f + 0.15f * flap;
        float[] base = {0, 0, 0.10f, -0.16f, 0.24f, -0.34f * lift, 0.41f, -0.42f * lift};
        float[] p = new float[8];
        for (int i = 0; i < 4; i++) {
            float bx = base[i * 2] * s, by = base[i * 2 + 1];
            p[i * 2] = shx + bx * cos - by * sin;
            p[i * 2 + 1] = shy + bx * sin + by * cos;
        }
        // feathers first (behind the arm)
        float[] ts = {0.28f, 0.38f, 0.48f, 0.58f, 0.68f, 0.78f, 0.89f, 1f};
        for (int j = 0; j < ts.length; j++) {
            bez(p, ts[j]);
            float bxp = pt[0], byp = pt[1];
            float dx = s * (0.25f + 0.25f * ts[j]), dy = 1f;
            float rdx = dx * cos - dy * sin * 0.6f, rdy = dx * sin * 0.6f + dy * cos;
            float len = (float) Math.hypot(rdx, rdy);
            rdx /= len;
            rdy /= len;
            float L = 0.10f + 0.13f * ts[j] + 0.02f * (float) Math.sin(phase + j);
            int n = 5;
            float rot = (float) Math.toDegrees(Math.atan2(rdy, rdx)) - 90;
            for (int i = 0; i < n; i++) {
                float tt = (i + 1f) / n;
                put(c, i == n - 1 ? Chess.P : CYCLE[(i + j) % CYCLE.length], bxp + rdx * L * tt, byp + rdy * L * tt,
                        0.056f - 0.016f * tt, rot + 180);
            }
        }
        // arm
        int n = 18;
        for (int i = 0; i < n; i++) {
            float t = i / (n - 1f);
            bez(p, t);
            put(c, CYCLE[i % CYCLE.length], pt[0], pt[1], 0.09f - 0.035f * t, pt[2] + 90);
        }
    }

    private void tail(Canvas c) {
        float sway = (float) Math.sin(time * 1.7f) * 0.025f;
        float[] p = {0, 0.10f, 0.03f, 0.30f, -0.07f + sway, 0.41f, -0.21f + sway * 1.4f, 0.36f};
        int n = 14;
        for (int i = 0; i < n; i++) {
            float t = i / (n - 1f);
            bez(p, t);
            put(c, CYCLE[(i + 3) % CYCLE.length], pt[0], pt[1], 0.085f - 0.03f * t, pt[2] + 90);
        }
        // the curl: back up, ending in a pawn
        float[] q = {-0.21f + sway * 1.4f, 0.36f, -0.27f + sway * 1.5f, 0.33f, -0.29f + sway * 1.6f, 0.29f, -0.28f + sway * 1.6f, 0.25f};
        for (int i = 1; i < 4; i++) {
            bez(q, i / 3f);
            put(c, i == 3 ? Chess.P : CYCLE[(i + 5) % CYCLE.length], pt[0], pt[1], i == 3 ? 0.07f : 0.052f, i == 3 ? 0 : pt[2] + 90);
        }
    }

    private void body(Canvas c) {
        float breathe = (float) Math.sin(time * 2.2f) * 0.006f;
        for (int i = 0; i < 10; i++) {
            float t = i / 9f;
            float y = -0.22f + t * 0.34f;
            float w = (float) Math.sin(Math.PI * t) * 0.055f + 0.012f + breathe;
            put(c, CYCLE[(i + 1) % CYCLE.length], -w, y, 0.085f, -10);
            put(c, CYCLE[(i + 5) % CYCLE.length], w, y + 0.01f, 0.085f, 10);
            put(c, i % 2 == 0 ? Chess.R : Chess.Q, 0, y, 0.095f, 0);
        }
    }

    public void draw(Canvas c, float cx, float cy, float S) {
        this.cx = cx;
        this.cy = cy;
        this.S = S;
        this.k = deathT >= 0 ? 1 : (0.25f + 0.75f * appear);
        if (appear <= 0) return;
        slot = 0;
        wing(c, -1);
        wing(c, 1);
        tail(c);
        body(c);
        float bob = (float) Math.sin(time * 2.4f) * 0.008f;
        float headSize = 0.2f;
        float hx = -0.012f, hy = -0.31f + bob;
        put(c, Chess.K, hx + 0.02f, hy - 0.125f, 0.11f, 0);
        put(c, Chess.N, hx, hy, headSize, -6);
        // eye + mouth in screen space
        float ex = cx + (hx - 0.178f * headSize + 0.01f) * S * k;
        float ey = cy + (hy - 0.156f * headSize + 0.004f) * S * k;
        mouthX = cx + (hx - 0.34f * headSize) * S * k;
        mouthY = cy + (hy + 0.08f * headSize) * S * k;
        if (deathT < 0 && eyeGlow > 0) {
            float pulse = 0.8f + 0.2f * (float) Math.sin(time * 9);
            glow.setColor(0xFFFF1010);
            for (int i = 5; i >= 1; i--) {
                glow.setAlpha((int) (36 * i * eyeGlow * pulse));
                c.drawCircle(ex, ey, S * k * 0.0032f * (6 - i) * (1 + 0.6f * eyeGlow), glow);
            }
            glow.setColor(0xFFFFD0D0);
            glow.setAlpha((int) (255 * Math.min(1, eyeGlow)));
            c.drawCircle(ex, ey, S * k * 0.0045f, glow);
        }
    }
}
