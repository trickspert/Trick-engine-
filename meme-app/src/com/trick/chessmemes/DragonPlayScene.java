package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * "Chess CANNOT be this serious" as a game: the blue board from the clip, white's full army,
 * and the piece dragon hovering above it. You move white by real chess rules. Land a piece in
 * the dragon's shadow (the three dark squares under it) to hit it. Every second move it roars,
 * flies off the top of the screen and dives back down onto one of your pieces, like in the clip.
 * Knock its health to zero and it falls apart; lose when it has smashed your whole army.
 */
public final class DragonPlayScene extends PlayScene {
    private static final int INTRO = 0, PLAYER = 1, HIT = 2, SWOOP = 3, WIN = 4, LOSE = 5, PAUSE = 6;
    private static final int MAX_HP = 14, EVERY = 2;
    private static final int[] DAMAGE = {0, 1, 2, 2, 3, 4, 3};

    private final DragonRig rig = new DragonRig();
    private final RectF oval = new RectF();
    private int state;
    private float st, time;
    private int hp;
    private float shownHp;
    private int movesSinceAttack;
    private int lair;               // square under the dragon
    private float dx, dy, tilt, scale = 1f; // dragon centre on screen
    private float size, S;
    private int victim = -1;
    private float swoopSide = 1;
    private float sx0, sy0;         // swoop start / rise start
    private boolean impacted;
    private float idleRoar = 7f, roarT = -1, lastFlap;
    private float hurt;             // white flash on the dragon when hit

    public DragonPlayScene(Context ctx) {
        super(ctx);
        bp.setTheme(1);
        restart();
    }

    @Override
    protected void layout() {
        size = Math.min(W, H * 0.62f);
        bp.layout((W - size) / 2, H - size - H * 0.04f, size);
        S = size * 0.78f;
        fx.unit = bp.sq / 135f;
        dx = lairX(lair);
        dy = lairY(lair);
    }

    private float lairX(int s) { return bp.cx(s); }
    private float lairY(int s) { return bp.cy(s) - size * 0.30f; }

    @Override
    public void restart() {
        resetBoardState();
        game.setPlacement("8/8/8/8/8/8/PPPPPPPP/RNBQKBNR");
        hp = MAX_HP;
        shownHp = 1;
        movesSinceAttack = 0;
        lair = 5 * 8 + 3; // d6
        rig.appear = 0;
        rig.deathT = -1;
        rig.flapSpeed = 1;
        rig.eyeGlow = 1;
        tilt = 0;
        scale = 1;
        hurt = 0;
        idleRoar = 7f;
        roarT = -1;
        state = INTRO;
        st = 0;
        if (W > 0) layout();
        Assets.play(Assets.sRoar, 1f);
    }

    private void set(int s) {
        state = s;
        st = 0;
    }

    private boolean inShadow(int s) {
        return (s >> 3) == (lair >> 3) && Math.abs((s & 7) - (lair & 7)) <= 1;
    }

    private int newLair() {
        for (int tries = 0; tries < 30; tries++) {
            int s = (4 + fx.rnd.nextInt(3)) * 8 + 1 + fx.rnd.nextInt(6);
            if (s != lair) return s;
        }
        return lair;
    }

    @Override
    protected void onPlayerMoved(int m) {
        int t = m == 0 ? -1 : Chess.to(m);
        movesSinceAttack++;
        if (t >= 0 && inShadow(t)) {
            hp -= DAMAGE[game.b[t]];
            hurt = 1;
            fx.explode(dx, dy, 0xFFFFFFFF, fx.unit * 1.3f);
            fx.burst(dx, dy, 0xFF222222, 30, 500 * fx.unit, 10 * fx.unit);
            Assets.play(Assets.sBoom, 0.9f);
            Assets.play(Assets.sRoar, 1f, 1.35f);
            set(HIT);
        } else {
            set(PAUSE);
        }
    }

    private void afterAction() {
        if (hp <= 0) {
            set(WIN);
            rig.deathT = 0;
            Assets.play(Assets.sRoar, 1f, 0.6f);
            Assets.play(Assets.sBoom, 1f, 0.7f);
            fx.flash = 1;
            fx.flashColor = 0xFFFFFFFF;
            return;
        }
        if (movesSinceAttack >= EVERY) {
            movesSinceAttack = 0;
            victim = pickVictim(-1, 0);
            if (victim >= 0) {
                set(SWOOP);
                impacted = false;
                swoopSide = fx.rnd.nextBoolean() ? 1 : -1;
                sx0 = dx;
                sy0 = dy;
                Assets.play(Assets.sRoar, 1f);
                return;
            }
        }
        set(PLAYER);
        beginTurn();
    }

    @Override
    public void update(float dt) {
        time += dt;
        st += dt;
        fx.update(dt);
        rig.update(dt);
        updateMoveAnim(dt);
        hurt = Math.max(0, hurt - dt * 2.5f);
        shownHp += (Math.max(0, hp) / (float) MAX_HP - shownHp) * Math.min(1, dt * 6);
        if (rig.deathT < 0) rig.appear = Math.min(1, rig.appear + dt * 1.6f);
        float s = (float) Math.sin(rig.phase);
        if (lastFlap > 0 && s <= 0 && rig.flapSpeed > 1.5f) Assets.play(Assets.sFlap, 0.35f);
        lastFlap = s;
        // embers
        if (fx.rnd.nextFloat() < dt * 5)
            fx.particle(fx.rnd.nextFloat() * W, H * (0.2f + fx.rnd.nextFloat() * 0.7f), (fx.rnd.nextFloat() - 0.5f) * 20,
                    -20 - fx.rnd.nextFloat() * 30, 2.5f, 2.5f * fx.unit, fx.rnd.nextBoolean() ? 0xFFFF3030 : 0xFFFFB070, -5);

        switch (state) {
            case INTRO:
                if (st > 1.2f) {
                    set(PLAYER);
                    beginTurn();
                }
                break;
            case PLAYER:
                idleRoar -= dt;
                if (idleRoar <= 0) {
                    idleRoar = 8f + fx.rnd.nextFloat() * 4;
                    roarT = 0;
                    Assets.play(Assets.sRoar, 0.8f);
                }
                break;
            case PAUSE:
                if (st > 0.25f) afterAction();
                break;
            case HIT:
                if (st > 0.5f) {
                    if (hp > 0) lair = newLair();
                    afterAction();
                }
                break;
            case SWOOP:
                updateSwoop();
                break;
        }
        if (roarT >= 0) {
            roarT += dt;
            fx.darken = Math.max(fx.darken, roarT < 0.6f ? 0.7f : 0);
            if (roarT > 1.2f) roarT = -1;
        }
        // hover / glide toward the lair when not swooping
        if (state != SWOOP && rig.deathT < 0) {
            float k = Math.min(1, dt * 3.5f);
            dx += (lairX(lair) - dx) * k;
            dy += (lairY(lair) - dy) * k;
            tilt += (0 - tilt) * k;
            scale += (1 - scale) * k;
            boolean angry = roarT >= 0 && roarT < 1f;
            rig.flapSpeed = angry ? 2.4f : 1f;
            rig.eyeGlow = angry ? 2.2f : 1f;
        }
    }

    /** Roar, fly off the top, dive onto the victim ("falling" back in), smash, rise to a new lair. */
    private void updateSwoop() {
        float t = st;
        rig.flapSpeed = 2.4f;
        rig.eyeGlow = 2.2f;
        if (t < 0.55f) {
            fx.darken = Math.max(fx.darken, 0.75f);
            fx.shake = Math.max(fx.shake, 5 * fx.unit);
            dx = sx0;
            dy = sy0 + (float) Math.sin(t / 0.55f * Math.PI) * size * 0.03f;
        } else if (t < 1.05f) {
            float k = (t - 0.55f) / 0.5f, e = k * k;
            dx = sx0 + (W * 0.55f * swoopSide) * e;
            dy = sy0 + (-sy0 - S * 0.9f) * e;
            tilt = 30 * swoopSide * k;
            scale = 1 + 0.2f * k;
        } else if (t < 1.3f) {
            dx = -10 * W;
        } else if (t < 1.75f) {
            float k = (t - 1.3f) / 0.45f, e = k * k;
            float tx = bp.cx(victim), ty = bp.cy(victim) - S * 0.22f;
            float fx0 = tx - W * 0.45f * swoopSide, fy0 = -S * 0.8f;
            dx = fx0 + (tx - fx0) * e;
            dy = fy0 + (ty - fy0) * e;
            tilt = -25 * swoopSide * (1 - k);
            scale = 1.25f;
        } else {
            if (!impacted) {
                impacted = true;
                if (victim >= 0 && game.b[victim] != 0) {
                    game.removePiece(victim);
                    fx.explode(bp.cx(victim), bp.cy(victim), 0xFFFF7A1A, fx.unit * 1.5f);
                    fx.burst(bp.cx(victim), bp.cy(victim), 0xFF6B6B6B, 40, 420 * fx.unit, 12 * fx.unit);
                    fx.shake = 30 * fx.unit;
                    Assets.play(Assets.sBoom, 1f);
                }
                lair = newLair();
                sx0 = dx;
                sy0 = dy;
            }
            float k = Math.min(1, (t - 1.75f) / 0.75f), e = 1 - (1 - k) * (1 - k);
            dx = sx0 + (lairX(lair) - sx0) * e;
            dy = sy0 + (lairY(lair) - sy0) * e;
            tilt = 0;
            scale = 1.25f - 0.25f * e;
            if (k >= 1) {
                if (!whiteLeft()) {
                    set(LOSE);
                    Assets.play(Assets.sLose, 0.9f);
                    Assets.play(Assets.sRoar, 1f);
                } else {
                    set(PLAYER);
                    beginTurn();
                }
            }
        }
    }

    @Override
    public void draw(Canvas c) {
        c.save();
        c.translate(fx.shakeX(), fx.shakeY());
        bp.drawTiles(c, W, H);
        bp.drawSquares(c);
        // the dragon's shadow = where you can hit it
        boolean showShadow = rig.deathT < 0 && state != SWOOP;
        if (showShadow) {
            paint.setStyle(Paint.Style.FILL);
            for (int f = -1; f <= 1; f++) {
                int sq = lair + f;
                if ((lair & 7) + f < 0 || (lair & 7) + f > 7) continue;
                paint.setColor(0xFFFF2020);
                paint.setAlpha((int) ((playerTurn ? 50 : 20) + 25 * Math.sin(time * 4)));
                c.drawRect(bp.cx(sq) - bp.sq / 2, bp.cy(sq) - bp.sq / 2, bp.cx(sq) + bp.sq / 2, bp.cy(sq) + bp.sq / 2, paint);
            }
            paint.setColor(0xFF000000);
            paint.setAlpha((int) (95 * rig.appear));
            float w = bp.sq * 3.1f;
            oval.set(bp.cx(lair) - w / 2, bp.cy(lair) - bp.sq * 0.32f, bp.cx(lair) + w / 2, bp.cy(lair) + bp.sq * 0.32f);
            c.drawOval(oval, paint);
            paint.setAlpha(255);
        } else if (state == SWOOP && st > 1.3f && st < 1.75f && victim >= 0) {
            // shadow grows on the victim as the dragon falls
            float k = (st - 1.3f) / 0.45f;
            paint.setColor(0xFF000000);
            paint.setAlpha((int) (130 * k));
            float w = bp.sq * (0.8f + 1.8f * k);
            oval.set(bp.cx(victim) - w / 2, bp.cy(victim) + bp.sq * 0.1f, bp.cx(victim) + w / 2, bp.cy(victim) + bp.sq * 0.45f);
            c.drawOval(oval, paint);
            paint.setAlpha(255);
        }
        bp.drawPieces(c, game.b);
        if (!rig.gone()) {
            c.save();
            c.rotate(tilt, dx, dy);
            rig.draw(c, dx, dy, S * scale);
            c.restore();
            if (hurt > 0 && rig.deathT < 0) {
                paint.setColor(0xFFFFFFFF);
                paint.setAlpha((int) (120 * hurt));
                c.drawCircle(dx, dy, S * 0.35f, paint);
                paint.setAlpha(255);
            }
        }
        bp.drawTargets(c, game.b);
        fx.draw(c);
        c.restore();
        drawHud(c);
        fx.drawOverlay(c, W, H);
        if (state == WIN && st > 1.6f) drawTrophy(c, W / 2f, H * 0.32f, Math.min(W, H) * 0.32f, st - 1.6f);
        if (state == LOSE) {
            paint.setColor(0xFFFF0000);
            paint.setAlpha((int) (70 * Math.min(1, st / 0.8f)));
            c.drawRect(0, 0, W, H, paint);
            paint.setAlpha(255);
        }
    }

    private void drawHud(Canvas c) {
        float barH = Math.max(10, H * 0.014f), y = H * 0.035f;
        float x = W * 0.16f, w = W * 0.62f;
        bp.drawPiece(c, -Chess.N, W * 0.09f, y + barH / 2, barH * 3.2f, 0, 255);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xAA000000);
        oval.set(x, y, x + w, y + barH);
        c.drawRoundRect(oval, barH / 2, barH / 2, paint);
        if (shownHp > 0.002f) {
            paint.setColor(0xFFFF3030);
            oval.set(x, y, x + w * shownHp, y + barH);
            c.drawRoundRect(oval, barH / 2, barH / 2, paint);
        }
        for (int i = 0; i < EVERY; i++) {
            paint.setColor(i < movesSinceAttack || state == SWOOP ? 0xFFFF8A1A : 0x66000000);
            c.drawCircle(x + w + barH * 1.6f + i * barH * 1.4f, y + barH / 2, barH * 0.5f, paint);
        }
    }

    @Override
    public boolean finished() {
        return (state == WIN && st > 2.6f) || (state == LOSE && st > 1.8f);
    }
}
