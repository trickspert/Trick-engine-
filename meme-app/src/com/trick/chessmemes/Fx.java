package com.trick.chessmemes;

import android.graphics.Canvas;
import android.graphics.Paint;

import java.util.ArrayList;
import java.util.Random;

/** Particles, laser beams, fireballs, screen shake and flashes. */
public final class Fx {
    public interface Hit { void onHit(); }

    static final int MAXP = 900;
    final float[] px = new float[MAXP], py = new float[MAXP], vx = new float[MAXP], vy = new float[MAXP];
    final float[] life = new float[MAXP], maxLife = new float[MAXP], size = new float[MAXP], grav = new float[MAXP];
    final int[] color = new int[MAXP];
    int count;

    public float shake, flash;
    public int flashColor = 0xFFFFFFFF;
    public float darken; // 0..1 overlay, fades out
    /** Size unit in px (square size / 135); scales beam and fireball thickness. */
    public float unit = 1f;
    final Random rnd = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    static final class Beam {
        float x1, y1, x2, y2, t, dur, hitAt;
        float scale = 1f; // thickness multiplier (eye lasers are thinner)
        int color;
        Hit hit;
        boolean fired;
    }

    static final class Fireball {
        float x1, y1, x2, y2, t, dur;
        Hit hit;
    }

    final ArrayList<Beam> beams = new ArrayList<>();
    final ArrayList<Fireball> balls = new ArrayList<>();

    public void clear() {
        count = 0;
        beams.clear();
        balls.clear();
        shake = flash = darken = 0;
    }

    public void particle(float x, float y, float vx0, float vy0, float lifeS, float sz, int col, float g) {
        if (count >= MAXP) return;
        int i = count++;
        px[i] = x; py[i] = y; vx[i] = vx0; vy[i] = vy0;
        life[i] = lifeS; maxLife[i] = lifeS; size[i] = sz; color[i] = col; grav[i] = g;
    }

    public void burst(float x, float y, int col, int n, float speed, float sz) {
        for (int i = 0; i < n; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            float s = speed * (0.25f + rnd.nextFloat());
            particle(x, y, (float) Math.cos(a) * s, (float) Math.sin(a) * s,
                    0.35f + rnd.nextFloat() * 0.6f, sz * (0.5f + rnd.nextFloat()), col, speed * 0.6f);
        }
    }

    public void explode(float x, float y, int col, float scale) {
        burst(x, y, 0xFFFFFFFF, 26, 520 * scale, 7 * scale);
        burst(x, y, col, 40, 420 * scale, 9 * scale);
        burst(x, y, 0xFF333333, 14, 260 * scale, 12 * scale);
        flash = Math.max(flash, 0.35f);
        flashColor = col;
        shake = Math.max(shake, 14 * scale);
    }

    /** Laser hit: sparks and a small shake, no screen flash (the clip has none). */
    public void zap(float x, float y, int col, float scale) {
        burst(x, y, 0xFFFFFFFF, 16, 420 * scale, 6 * scale);
        burst(x, y, col, 26, 360 * scale, 8 * scale);
        shake = Math.max(shake, 6 * scale);
    }

    public void fireBurst(float x, float y, float scale) {
        burst(x, y, 0xFFFFE070, 30, 380 * scale, 9 * scale);
        burst(x, y, 0xFFFF7A1A, 45, 300 * scale, 12 * scale);
        burst(x, y, 0xFFD02008, 25, 200 * scale, 14 * scale);
        for (int i = 0; i < 18; i++)
            particle(x + (rnd.nextFloat() - 0.5f) * 60 * scale, y, (rnd.nextFloat() - 0.5f) * 40,
                    -120 - rnd.nextFloat() * 160, 0.9f + rnd.nextFloat() * 0.6f, 10 * scale, 0xFF555555, -30);
        shake = Math.max(shake, 16 * scale);
        flash = Math.max(flash, 0.3f);
        flashColor = 0xFFFF7A1A;
    }

    public void beam(float x1, float y1, float x2, float y2, int col, float dur, float hitAt, Hit hit) {
        Beam b = new Beam();
        b.x1 = x1; b.y1 = y1; b.x2 = x2; b.y2 = y2; b.color = col; b.dur = dur; b.hitAt = hitAt; b.hit = hit;
        beams.add(b);
    }

    /**
     * Two thin lasers, one from each eye ({x1, y1, x2, y2}), converging on the target.
     * {@code hit} runs once, when the beams land.
     */
    public void eyeLasers(float[] eyes, float tx, float ty, int col, float dur, float hitAt, Hit hit) {
        beam(eyes[0], eyes[1], tx, ty, col, dur, hitAt, hit);
        beams.get(beams.size() - 1).scale = 0.62f;
        beam(eyes[2], eyes[3], tx, ty, col, dur, hitAt, null);
        beams.get(beams.size() - 1).scale = 0.62f;
    }

    public void fireball(float x1, float y1, float x2, float y2, float dur, Hit hit) {
        Fireball f = new Fireball();
        f.x1 = x1; f.y1 = y1; f.x2 = x2; f.y2 = y2; f.dur = dur; f.hit = hit;
        balls.add(f);
    }

    public boolean busy() {
        return !beams.isEmpty() || !balls.isEmpty();
    }

    public void update(float dt) {
        for (int i = 0; i < count; i++) {
            life[i] -= dt;
            if (life[i] <= 0) {
                count--;
                px[i] = px[count]; py[i] = py[count]; vx[i] = vx[count]; vy[i] = vy[count];
                life[i] = life[count]; maxLife[i] = maxLife[count]; size[i] = size[count];
                color[i] = color[count]; grav[i] = grav[count];
                i--;
                continue;
            }
            px[i] += vx[i] * dt;
            py[i] += vy[i] * dt;
            vx[i] *= 1 - 1.8f * dt;
            vy[i] = vy[i] * (1 - 1.8f * dt) + grav[i] * dt;
        }
        for (int i = beams.size() - 1; i >= 0; i--) {
            Beam b = beams.get(i);
            b.t += dt;
            if (!b.fired && b.t >= b.hitAt) {
                b.fired = true;
                for (int k = 0; k < 6; k++)
                    burst(b.x2, b.y2, b.color, 4, 300 * unit, 6 * unit);
                if (b.hit != null) b.hit.onHit();
            }
            if (b.t >= b.dur) beams.remove(i);
        }
        for (int i = balls.size() - 1; i >= 0; i--) {
            Fireball f = balls.get(i);
            f.t += dt;
            float k = Math.min(1, f.t / f.dur);
            float e = k * k;
            float x = f.x1 + (f.x2 - f.x1) * e, y = f.y1 + (f.y2 - f.y1) * e;
            for (int j = 0; j < 3; j++)
                particle(x + (rnd.nextFloat() - 0.5f) * 14, y + (rnd.nextFloat() - 0.5f) * 14,
                        (rnd.nextFloat() - 0.5f) * 60, (rnd.nextFloat() - 0.5f) * 60, 0.3f + rnd.nextFloat() * 0.3f,
                        8 + rnd.nextFloat() * 10, rnd.nextBoolean() ? 0xFFFF8A1A : 0xFFFFD050, -40);
            if (k >= 1) {
                balls.remove(i);
                if (f.hit != null) f.hit.onHit();
            }
        }
        shake = Math.max(0, shake - dt * 45);
        flash = Math.max(0, flash - dt * 1.6f);
        darken = Math.max(0, darken - dt * 0.9f);
    }

    public void draw(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < count; i++) {
            float k = life[i] / maxLife[i];
            paint.setColor(color[i]);
            paint.setAlpha((int) (255 * Math.min(1, k * 1.5f)));
            c.drawCircle(px[i], py[i], size[i] * (0.4f + 0.6f * k), paint);
        }
        for (Beam b : beams) drawBeam(c, b);
        for (Fireball f : balls) {
            float k = Math.min(1, f.t / f.dur), e = k * k;
            float x = f.x1 + (f.x2 - f.x1) * e, y = f.y1 + (f.y2 - f.y1) * e;
            paint.setColor(0x66FF6010);
            c.drawCircle(x, y, 34 * unit, paint);
            paint.setColor(0xFFFF8A1A);
            c.drawCircle(x, y, 20 * unit, paint);
            paint.setColor(0xFFFFF0A0);
            c.drawCircle(x, y, 10 * unit, paint);
        }
    }

    private void drawBeam(Canvas c, Beam b) {
        float grow = Math.min(1, b.t / Math.max(0.01f, b.hitAt));
        float fade = b.t < b.dur * 0.6f ? 1 : Math.max(0, 1 - (b.t - b.dur * 0.6f) / (b.dur * 0.4f));
        float x2 = b.x1 + (b.x2 - b.x1) * grow, y2 = b.y1 + (b.y2 - b.y1) * grow;
        float dx = b.x2 - b.x1, dy = b.y2 - b.y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1) return;
        float nx = -dy / len, ny = dx / len; // normal, for the twin-rail look
        float flick = 0.85f + 0.15f * rnd.nextFloat();
        float unit = this.unit * b.scale;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        int[] widths = {34, 22, 13};
        int[] alphas = {40, 70, 120};
        for (int i = 0; i < widths.length; i++) {
            paint.setColor(b.color);
            paint.setAlpha((int) (alphas[i] * fade * flick));
            paint.setStrokeWidth(widths[i] * unit);
            c.drawLine(b.x1, b.y1, x2, y2, paint);
        }
        float off = 4.5f * unit;
        paint.setAlpha(255);
        paint.setColor(b.color);
        paint.setAlpha((int) (255 * fade));
        paint.setStrokeWidth(5 * unit);
        c.drawLine(b.x1 + nx * off, b.y1 + ny * off, x2 + nx * off, y2 + ny * off, paint);
        c.drawLine(b.x1 - nx * off, b.y1 - ny * off, x2 - nx * off, y2 - ny * off, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha((int) (230 * fade));
        paint.setStrokeWidth(2.5f * unit);
        c.drawLine(b.x1, b.y1, x2, y2, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(b.color);
        paint.setAlpha((int) (120 * fade));
        c.drawCircle(b.x1, b.y1, 16 * unit, paint);
        c.drawCircle(x2, y2, 22 * flick * unit, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha((int) (240 * fade));
        c.drawCircle(x2, y2, 7 * unit, paint);
        c.drawCircle(b.x1, b.y1, 5 * unit, paint);
    }

    /** Full-screen overlays (darken + flash); call last. */
    public void drawOverlay(Canvas c, int w, int h) {
        if (darken > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            paint.setAlpha((int) (200 * Math.min(1, darken)));
            c.drawRect(0, 0, w, h, paint);
        }
        if (flash > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(flashColor);
            paint.setAlpha((int) (180 * Math.min(1, flash)));
            c.drawRect(0, 0, w, h, paint);
        }
    }

    public float shakeX() { return shake > 0 ? (rnd.nextFloat() - 0.5f) * 2 * shake : 0; }
    public float shakeY() { return shake > 0 ? (rnd.nextFloat() - 0.5f) * 2 * shake : 0; }
}
