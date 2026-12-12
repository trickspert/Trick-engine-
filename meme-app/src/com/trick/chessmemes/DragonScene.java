package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The "chess dragon" clip: black's whole army flies together into a dragon made of pieces
 * that hovers over white, flapping, with a glowing red eye and periodic roars. No text.
 */
public final class DragonScene extends Scene {
    private final BoardPainter bp = new BoardPainter();
    private final DragonRig rig = new DragonRig();
    private final Chess board = new Chess();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private float t, nextRoar, roarT = -1, lastFlap;
    private boolean formed;
    private float size, dcx, dcy;

    public DragonScene(Context ctx) {
        super(ctx);
        bp.setTheme(1);
        restart();
    }

    @Override
    protected void layout() {
        size = Math.min(W, H * 0.75f);
        bp.layout((W - size) / 2, H * 0.52f - size * 0.42f, size);
        dcx = W / 2f;
        dcy = bp.y0 + size * 0.32f;
        fx.unit = bp.sq / 135f;
    }

    @Override
    public void restart() {
        board.setStart();
        t = 0;
        formed = false;
        rig.appear = 0;
        rig.deathT = -1;
        rig.flapSpeed = 1;
        rig.eyeGlow = 1;
        nextRoar = 5.5f;
        roarT = -1;
        fx.clear();
    }

    private static final float GATHER0 = 0.8f, GATHER1 = 2.3f;

    @Override
    public void update(float dt) {
        t += dt;
        fx.update(dt);
        rig.update(dt);
        if (!formed && t >= GATHER1) {
            formed = true;
            fx.flash = 1;
            fx.flashColor = 0xFFFFFFFF;
            fx.shake = 22 * fx.unit;
            Assets.play(Assets.sBoom, 0.9f, 0.8f);
            Assets.play(Assets.sRoar, 1f);
            fx.burst(dcx, dcy, 0xFF222222, 60, 700 * fx.unit, 12 * fx.unit);
            fx.burst(dcx, dcy, 0xFFFF2020, 30, 500 * fx.unit, 6 * fx.unit);
        }
        if (formed) {
            rig.appear = Math.min(1, rig.appear + dt * 2.2f);
            float s = (float) Math.sin(rig.phase);
            if (lastFlap > 0 && s <= 0) Assets.play(Assets.sFlap, 0.25f);
            lastFlap = s;
            if (t >= nextRoar) {
                roarT = 0;
                nextRoar = t + 4.5f;
                Assets.play(Assets.sRoar, 1f);
            }
            if (roarT >= 0) {
                roarT += dt;
                fx.darken = Math.max(fx.darken, roarT < 0.7f ? 0.75f : 0);
                rig.flapSpeed = roarT < 1.2f ? 2.4f : 1f;
                rig.eyeGlow = roarT < 1.2f ? 2.2f : 1f;
                if (roarT < 0.8f) fx.shake = Math.max(fx.shake, 7 * fx.unit);
                if (roarT > 1.4f) roarT = -1;
            }
        }
        // floating embers (the little red dots in the clip)
        if (fx.rnd.nextFloat() < dt * 6) {
            fx.particle(fx.rnd.nextFloat() * W, bp.y0 + size * (0.2f + fx.rnd.nextFloat() * 0.7f), (fx.rnd.nextFloat() - 0.5f) * 20,
                    -20 - fx.rnd.nextFloat() * 30, 2.5f, 2.5f * fx.unit, fx.rnd.nextBoolean() ? 0xFFFF3030 : 0xFFFFB070, -5);
        }
    }

    @Override
    public void draw(Canvas c) {
        c.save();
        c.translate(fx.shakeX(), fx.shakeY());
        bp.drawTiles(c, W, H);
        // white army stays put
        for (int s = 0; s < 16; s++) bp.drawPiece(c, board.b[s], bp.cx(s), bp.cy(s), bp.sq, 0, 255);
        float hover = (float) Math.sin(t * 2.4f) * size * 0.012f;
        if (!formed) {
            for (int s = 48; s < 64; s++) {
                float k = (t - GATHER0 - (s - 48) * 0.04f) / (GATHER1 - GATHER0 - 0.6f);
                k = Math.max(0, Math.min(1, k));
                float e = k * k * (3 - 2 * k);
                float x = bp.cx(s) + (dcx - bp.cx(s)) * e;
                float y = bp.cy(s) + (dcy - bp.cy(s)) * e - (float) Math.sin(Math.PI * e) * size * 0.15f;
                float sc = 1 + 0.4f * (float) Math.sin(Math.PI * e);
                bp.drawPiece(c, board.b[s], x, y, bp.sq * sc, e * 540, 255);
            }
        } else {
            // shadow on the board
            paint.setColor(0xFF000000);
            paint.setAlpha((int) (70 * rig.appear));
            float sw = size * (0.42f - hover / size * 2);
            oval.set(dcx - sw / 2, bp.y0 + size * 0.66f, dcx + sw / 2, bp.y0 + size * 0.72f);
            c.drawOval(oval, paint);
            rig.draw(c, dcx, dcy + hover, size * 0.95f);
        }
        fx.draw(c);
        c.restore();
        fx.drawOverlay(c, W, H);
    }
}
