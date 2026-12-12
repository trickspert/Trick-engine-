package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A real game of chess (you are white) against a boss with a special attack:
 * LEVY: every few moves the face king charges up and lasers one of your pieces.
 * DRAGON: every few moves the piece dragon roars and burns one of your pieces.
 * Checkmate the boss to win. No text anywhere: bars, pips and animations tell the story.
 */
public final class BossScene extends Scene {
    public static final int LEVY = 0, DRAGON = 1;
    private static final int INTRO = 0, PLAYER = 1, PANIM = 2, THINK = 3, BANIM = 4, ABILITY = 5, OVER = 6;
    private static final int START_MAT = 4000;

    private final int kind;
    private final int every;     // boss attack every N boss moves
    private final int depth;
    private final int laserColor;
    private final BoardPainter bp = new BoardPainter();
    private final DragonRig rig = new DragonRig();
    private final Chess game = new Chess();
    private final Random rnd = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF rf = new RectF();
    private Bitmap face;
    private boolean levyFace;

    private int state;
    private float st;            // time in state
    private float time;
    private int bossMoves;
    private final int[] legal = new int[256];
    private int legalN;
    private volatile int thought;
    private volatile boolean thinking;
    private Thread worker;
    private int result;          // 1 white wins, -1 boss wins, 0 draw
    private float bossHp = 1, playerHp = 1;
    private boolean bossDead;
    private float lastFlap;

    // layout
    private float arenaH, barH, bossBarY, playerBarY;
    private float portX, portY, portS;
    private float dragX, dragY, dragS;

    public BossScene(Context ctx, int kind) {
        super(ctx);
        this.kind = kind;
        this.every = kind == LEVY ? 4 : 5;
        this.depth = 2;
        this.laserColor = Assets.laserColor(ctx, 0xFFFF2020);
        bp.setTheme(kind == LEVY ? 0 : 1);
        face = Assets.face(ctx);
        levyFace = Assets.isLevyFace(ctx);
        bp.eyeUV = levyFace ? BoardPainter.LEVY_EYES : BoardPainter.GENERIC_EYES;
        bp.eyeColor = laserColor;
        restart();
    }

    @Override
    protected void layout() {
        float size = Math.min(W, H * 0.6f);
        barH = Math.max(10, H * 0.016f);
        float bottomPad = Math.max(barH * 4, H * 0.06f);
        float y0 = H - bottomPad - size;
        bp.layout((W - size) / 2, y0, size);
        fx.unit = bp.sq / 135f;
        bossBarY = y0 - barH * 2.4f;
        playerBarY = y0 + size + barH * 1.4f;
        arenaH = bossBarY - barH;
        portS = Math.min(arenaH * 0.74f, W * 0.5f);
        portX = W / 2f;
        portY = arenaH * 0.52f;
        dragS = Math.min(arenaH * 1.05f, W * 0.95f);
        dragX = W / 2f;
        dragY = arenaH * 0.5f;
    }

    @Override
    public void restart() {
        if (worker != null) worker.interrupt();
        thinking = false;
        game.setStart();
        state = INTRO;
        st = 0;
        bossMoves = 0;
        result = 0;
        bossDead = false;
        bossHp = playerHp = 1;
        bp.hiA = bp.hiB = -1;
        bp.selected = -1;
        bp.targets = 0;
        bp.animT = 1;
        bp.checkSq = -1;
        bp.face = face;
        bp.avatarSq = kind == LEVY ? 60 : -1;
        rig.appear = 0;
        rig.deathT = -1;
        rig.flapSpeed = 1;
        rig.eyeGlow = 1;
        fx.clear();
        if (kind == LEVY) Assets.play(Assets.sCharge, 0.6f);
        else Assets.play(Assets.sRoar, 1f);
    }

    private void setState(int s) {
        state = s;
        st = 0;
    }

    // ------------------------------------------------------------------ flow

    @Override
    public void update(float dt) {
        time += dt;
        st += dt;
        fx.update(dt);
        rig.update(dt);
        bp.glow = Math.max(0, bp.glow - dt * 1.5f);
        float bossTarget = bossDead ? 0 : game.material(Chess.BLACK) / (float) START_MAT;
        float playerTarget = state == OVER && result == -1 ? 0 : game.material(Chess.WHITE) / (float) START_MAT;
        bossHp += (bossTarget - bossHp) * Math.min(1, dt * 6);
        playerHp += (playerTarget - playerHp) * Math.min(1, dt * 6);
        if (kind == LEVY) bp.avatarSq = bossDead ? -1 : game.kingSq(Chess.BLACK);
        if (kind == DRAGON && state != OVER) {
            rig.appear = Math.min(1, rig.appear + dt * 1.2f);
            float s = (float) Math.sin(rig.phase);
            if (lastFlap > 0 && s <= 0 && rig.flapSpeed > 1.5f) Assets.play(Assets.sFlap, 0.3f);
            lastFlap = s;
        }

        switch (state) {
            case INTRO:
                if (st > 1.6f) {
                    setState(PLAYER);
                    refreshLegal();
                }
                break;
            case PANIM:
            case BANIM:
                bp.animT = Math.min(1, st / 0.24f);
                if (bp.animT >= 1) {
                    if (bp.animCaptured != 0) {
                        Assets.play(Assets.sCapture, 0.9f);
                        fx.burst(bp.cx(bp.animTo), bp.cy(bp.animTo), bp.animCaptured > 0 ? 0xFFFFFFFF : 0xFF202020, 18, 300 * fx.unit, 6 * fx.unit);
                        fx.shake = Math.max(fx.shake, 5 * fx.unit);
                    }
                    bp.animCaptured = 0;
                    if (state == PANIM) afterPlayerMove();
                    else afterBossMove();
                }
                break;
            case THINK:
                if (!thinking && st > 0.45f) {
                    int m = thought;
                    if (m == 0) { checkEnd(); break; }
                    doMove(m, BANIM);
                }
                break;
            case ABILITY:
                updateAbility(dt);
                break;
            case OVER:
                if (result == 1 && kind == DRAGON && rig.deathT < 0) rig.deathT = 0;
                break;
        }
    }

    private void refreshLegal() {
        legalN = game.legal(legal);
        bp.checkSq = game.inCheck(game.side) ? game.kingSq(game.side) : -1;
    }

    private void doMove(int m, int animState) {
        int f = Chess.from(m), t = Chess.to(m);
        bp.animPiece = game.b[f];
        bp.animCaptured = Chess.flag(m) == 1 ? 0 : game.b[t]; // en passant pawn simply vanishes
        bp.animFrom = f;
        bp.animTo = t;
        bp.animT = 0;
        bp.hiA = f;
        bp.hiB = t;
        bp.selected = -1;
        bp.targets = 0;
        game.make(m);
        if (Chess.promo(m) != 0) bp.animPiece = game.b[t];
        Assets.play(Assets.sMove, 0.8f);
        setState(animState);
    }

    private void afterPlayerMove() {
        refreshLegal();
        if (checkEnd()) return;
        final Chess copy = game.copy();
        thinking = true;
        thought = 0;
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                int m = copy.think(depth, rnd, 18);
                thought = m;
                thinking = false;
            }
        }, "boss-think");
        worker.setDaemon(true);
        worker.start();
        setState(THINK);
    }

    private void afterBossMove() {
        bossMoves++;
        refreshLegal();
        if (checkEnd()) return;
        if (bossMoves % every == 0 && pickTarget() >= 0) {
            startAbility();
            return;
        }
        setState(PLAYER);
    }

    /** Ends the game if the side to move has no legal moves (or nothing can mate). */
    private boolean checkEnd() {
        if (legalN == 0) {
            boolean mate = game.inCheck(game.side);
            finish(mate ? (game.side == Chess.BLACK ? 1 : -1) : 0);
            return true;
        }
        if (game.insufficient() || game.ply > 400) {
            finish(0);
            return true;
        }
        return false;
    }

    private void finish(int r) {
        result = r;
        bp.selected = -1;
        bp.targets = 0;
        setState(OVER);
        if (r == 1) {
            bossDead = true;
            Assets.play(Assets.sBoom, 1f, 0.7f);
            int k = game.kingSq(Chess.BLACK);
            if (k >= 0) {
                fx.explode(bp.cx(k), bp.cy(k), kind == LEVY ? laserColor : 0xFFFF7A1A, fx.unit * 1.4f);
                game.b[k] = 0;
            }
            if (kind == LEVY) {
                fx.explode(portX, portY, 0xFFFF2020, fx.unit * 2.2f);
                fx.burst(portX, portY, 0xFF000000, 60, 600 * fx.unit, 14 * fx.unit);
            } else {
                Assets.play(Assets.sRoar, 1f, 0.6f);
            }
            fx.flash = 1;
            fx.flashColor = 0xFFFFFFFF;
            Assets.play(Assets.sWin, 0.9f);
        } else if (r == -1) {
            int k = game.kingSq(Chess.WHITE);
            if (k >= 0) {
                fx.explode(bp.cx(k), bp.cy(k), 0xFFFF2020, fx.unit * 1.4f);
                game.b[k] = 0;
            }
            Assets.play(Assets.sBoom, 1f);
            Assets.play(Assets.sLose, 0.9f);
            if (kind == LEVY) Assets.play(Assets.sLaser, 0.8f, 0.6f);
            else Assets.play(Assets.sRoar, 1f);
        } else {
            Assets.play(Assets.sLose, 0.5f, 1.3f);
        }
    }

    // ------------------------------------------------------------------ boss attack

    private int abilityTarget = -1;
    private boolean abilityFired;

    private int pickTarget() {
        List<Integer> c = new ArrayList<>();
        int[] w = {0, 3, 4, 4, 5, 6, 0};
        int total = 0;
        for (int s = 0; s < 64; s++) {
            int p = game.b[s];
            if (p > 0 && p != Chess.K) {
                c.add(s);
                total += w[p];
            }
        }
        if (c.isEmpty()) return -1;
        int r = rnd.nextInt(total);
        for (int s : c) {
            r -= w[game.b[s]];
            if (r < 0) return s;
        }
        return c.get(0);
    }

    private void startAbility() {
        abilityTarget = pickTarget();
        abilityFired = false;
        setState(ABILITY);
        if (kind == LEVY) Assets.play(Assets.sCharge, 0.9f);
        else {
            Assets.play(Assets.sRoar, 1f);
            fx.darken = 0.9f;
        }
    }

    private void updateAbility(float dt) {
        final int target = abilityTarget;
        if (kind == LEVY) {
            bp.glow = Math.min(1, st / 0.6f);
            bp.eyeGlow = st < 1.2f ? Math.min(1.2f, st / 0.5f) : 0;
            if (!abilityFired && st > 0.6f) {
                abilityFired = true;
                Assets.play(Assets.sLaser, 1f);
                float tx = bp.cx(target), ty = bp.cy(target);
                Fx.Hit hit = new Fx.Hit() {
                    @Override
                    public void onHit() {
                        zap(target, laserColor);
                    }
                };
                int k = game.kingSq(Chess.BLACK);
                if (k >= 0) fx.eyeLasers(bp.eyes(k), tx, ty, laserColor, 0.7f, 0.12f, hit);
                float[] eyes = eyes();
                fx.beam(eyes[0], eyes[1], tx, ty, laserColor, 0.7f, 0.12f, k >= 0 ? null : hit);
                fx.beam(eyes[2], eyes[3], tx, ty, laserColor, 0.7f, 0.12f, null);
            }
        } else {
            rig.flapSpeed = 2.6f;
            rig.eyeGlow = 2.4f;
            if (!abilityFired && st > 0.55f) {
                abilityFired = true;
                Assets.play(Assets.sFire, 1f);
                fx.fireball(rig.mouthX, rig.mouthY, bp.cx(target), bp.cy(target), 0.55f, new Fx.Hit() {
                    @Override
                    public void onHit() {
                        if (game.b[target] != 0) {
                            game.removePiece(target);
                            fx.fireBurst(bp.cx(target), bp.cy(target), fx.unit);
                            Assets.play(Assets.sBoom, 0.8f);
                        }
                    }
                });
            }
        }
        if (abilityFired && !fx.busy() && st > 1.5f) {
            rig.flapSpeed = 1f;
            rig.eyeGlow = 1f;
            refreshLegal();
            if (!checkEnd()) setState(PLAYER);
        }
    }

    private void zap(int target, int col) {
        if (game.b[target] != 0) {
            game.removePiece(target);
            fx.zap(bp.cx(target), bp.cy(target), col, fx.unit);
            Assets.play(Assets.sBoom, 0.8f);
        }
    }

    /** Screen positions of the portrait's eyes (x1, y1, x2, y2). */
    private float[] eyes() {
        float bob = (float) Math.sin(time * 2) * portS * 0.015f;
        if (levyFace) {
            return new float[]{portX + (0.405f - 0.5f) * portS, portY + bob + (0.364f - 0.5f) * portS,
                    portX + (0.609f - 0.5f) * portS, portY + bob + (0.364f - 0.5f) * portS};
        }
        return new float[]{portX - portS * 0.12f, portY + bob - portS * 0.1f, portX + portS * 0.12f, portY + bob - portS * 0.1f};
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean onTap(float x, float y) {
        if (state != PLAYER) return state != OVER && bp.hit(x, y) >= 0;
        int s = bp.hit(x, y);
        if (s < 0) return false;
        if (bp.selected >= 0 && (bp.targets >> s & 1) != 0) {
            for (int i = 0; i < legalN; i++) {
                if (Chess.from(legal[i]) == bp.selected && Chess.to(legal[i]) == s) {
                    doMove(legal[i], PANIM);
                    return true;
                }
            }
        }
        if (game.b[s] > 0 && s != bp.selected) {
            bp.selected = s;
            bp.targets = 0;
            for (int i = 0; i < legalN; i++) if (Chess.from(legal[i]) == s) bp.targets |= 1L << Chess.to(legal[i]);
            Assets.play(Assets.sMove, 0.25f, 1.6f);
        } else {
            bp.selected = -1;
            bp.targets = 0;
        }
        return true;
    }

    @Override
    public boolean finished() {
        return state == OVER && st > 1.8f;
    }

    @Override
    public void dispose() {
        if (worker != null) worker.interrupt();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void draw(Canvas c) {
        c.drawColor(0xFF121010);
        c.save();
        c.translate(fx.shakeX(), fx.shakeY());
        drawArena(c);
        drawBars(c);
        bp.drawSquares(c);
        bp.drawTargets(c, game.b);
        bp.drawPieces(c, game.b);
        fx.draw(c);
        c.restore();
        fx.drawOverlay(c, W, H);
        if (state == OVER) drawResult(c);
    }

    private void drawArena(Canvas c) {
        if (kind == LEVY) {
            paint.setShader(new RadialGradient(portX, portY, Math.max(W, arenaH) * 0.7f,
                    new int[]{0xFF5A0B0B, 0xFF1A0606, 0xFF121010}, new float[]{0, 0.6f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, arenaH + barH, paint);
            paint.setShader(null);
            if (bossDead) return;
            float in = state == INTRO ? Math.min(1, st / 0.7f) : 1;
            float drop = (1 - BoardPainter.ease(in)) * -arenaH;
            float bob = (float) Math.sin(time * 2) * portS * 0.015f;
            float sc = 1;
            if (state == THINK) sc = 1 + 0.03f * (float) Math.sin(time * 14);
            if (state == ABILITY) sc = 1 + 0.06f * Math.min(1, st / 0.6f);
            if (state == OVER && result == -1) sc = 1 + 0.12f * (float) Math.abs(Math.sin(st * 5));
            float s = portS * sc / 2, x = portX, y = portY + bob + drop;
            float g = state == ABILITY ? Math.min(1, st / 0.6f) : 0.25f + 0.1f * (float) Math.sin(time * 3);
            paint.setColor(laserColor);
            for (int i = 5; i >= 1; i--) {
                paint.setAlpha((int) (30 * i * g));
                float e = i * portS * 0.025f;
                rf.set(x - s - e, y - s - e, x + s + e, y + s + e);
                c.drawRoundRect(rf, portS * 0.08f, portS * 0.08f, paint);
            }
            paint.setAlpha(255);
            paint.setColor(0xFF000000);
            rf.set(x - s, y - s, x + s, y + s);
            c.drawRoundRect(rf, portS * 0.06f, portS * 0.06f, paint);
            src.set(0, 0, face.getWidth(), face.getHeight());
            c.save();
            c.clipRect(rf);
            c.drawBitmap(face, src, rf, paint);
            c.restore();
            if (state == ABILITY && !abilityFired || (state == ABILITY && st < 1.2f)) {
                float[] e = eyes();
                float k = Math.min(1, st / 0.6f);
                paint.setColor(laserColor);
                for (int i = 4; i >= 1; i--) {
                    paint.setAlpha((int) (50 * i * k));
                    c.drawCircle(e[0], e[1] + drop, portS * 0.018f * (5 - i) * (1 + k), paint);
                    c.drawCircle(e[2], e[3] + drop, portS * 0.018f * (5 - i) * (1 + k), paint);
                }
                paint.setColor(0xFFFFFFFF);
                paint.setAlpha((int) (255 * k));
                c.drawCircle(e[0], e[1] + drop, portS * 0.015f, paint);
                c.drawCircle(e[2], e[3] + drop, portS * 0.015f, paint);
                paint.setAlpha(255);
            }
        } else {
            c.save();
            c.clipRect(0, 0, W, arenaH + barH);
            bp.drawTiles(c, W, (int) (arenaH + barH));
            paint.setColor(0xFF000000);
            paint.setAlpha(110);
            c.drawRect(0, 0, W, arenaH + barH, paint);
            paint.setAlpha(255);
            float hover = (float) Math.sin(time * 2.4f) * dragS * 0.012f;
            paint.setColor(0xFF000000);
            paint.setAlpha((int) (80 * rig.appear));
            rf.set(dragX - dragS * 0.2f, dragY + dragS * 0.42f, dragX + dragS * 0.2f, dragY + dragS * 0.47f);
            c.drawOval(rf, paint);
            paint.setAlpha(255);
            if (!rig.gone()) rig.draw(c, dragX, dragY + hover, dragS);
            c.restore();
        }
    }

    private void drawBars(Canvas c) {
        float m = bp.x0 + bp.sq * 0.9f, wBar = bp.sq * 8 - bp.sq * 1.8f;
        // boss bar + icon
        drawBar(c, m, bossBarY, wBar, barH, bossHp, 0xFFFF3030, 0xFF8A0A0A);
        float ic = barH * 2.2f;
        if (kind == LEVY) {
            if (!bossDead) bp.drawFace(c, bp.x0 + bp.sq * 0.42f, bossBarY + barH / 2, ic, 1f);
        } else {
            bp.drawPiece(c, -Chess.N, bp.x0 + bp.sq * 0.42f, bossBarY + barH / 2, ic * 1.2f, 0, 255);
        }
        // attack countdown pips
        int filled = bossMoves % every;
        if (state == ABILITY) filled = every;
        for (int i = 0; i < every; i++) {
            float px = bp.x0 + bp.sq * 8 - bp.sq * 0.75f + i * barH * 1.15f - (every - 1) * barH * 0.575f;
            paint.setColor(i < filled ? (kind == LEVY ? laserColor : 0xFFFF8A1A) : 0x55FFFFFF);
            c.drawCircle(px + bp.sq * 0.3f, bossBarY + barH / 2, barH * 0.45f, paint);
        }
        // player bar
        drawBar(c, m, playerBarY, wBar, barH, playerHp, 0xFF6FD3FF, 0xFF2A6C8A);
        bp.drawPiece(c, Chess.K, bp.x0 + bp.sq * 0.42f, playerBarY + barH / 2, ic * 1.2f, 0, 255);
    }

    private void drawBar(Canvas c, float x, float y, float w, float h, float v, int c1, int c2) {
        v = Math.max(0, Math.min(1, v));
        paint.setColor(0xFF2A2626);
        rf.set(x, y, x + w, y + h);
        c.drawRoundRect(rf, h / 2, h / 2, paint);
        if (v > 0.001f) {
            paint.setShader(new LinearGradient(x, y, x, y + h, c1, c2, Shader.TileMode.CLAMP));
            rf.set(x, y, x + w * v, y + h);
            c.drawRoundRect(rf, h / 2, h / 2, paint);
            paint.setShader(null);
        }
    }

    private void drawResult(Canvas c) {
        float k = Math.min(1, st / 0.8f);
        float cx = W / 2f, cy = arenaH * 0.5f;
        float s = Math.min(arenaH, W) * 0.5f * BoardPainter.ease(k);
        if (result == 1) {
            // golden rays + giant white king
            paint.setColor(0xFFFFD34A);
            c.save();
            c.rotate(st * 30, cx, cy);
            for (int i = 0; i < 12; i++) {
                paint.setAlpha((int) (90 * k));
                c.rotate(30, cx, cy);
                c.drawRect(cx - s * 0.06f, cy - s * 1.1f, cx + s * 0.06f, cy, paint);
            }
            c.restore();
            paint.setAlpha(255);
            bp.drawPiece(c, Chess.K, cx, cy, s * 1.2f, (float) Math.sin(st * 3) * 6, 255);
        } else if (result == -1) {
            paint.setColor(0xFFFF0000);
            paint.setAlpha((int) (70 * k));
            c.drawRect(0, 0, W, H, paint);
            paint.setAlpha(255);
        } else {
            paint.setColor(0xFF000000);
            paint.setAlpha((int) (120 * k));
            c.drawRect(0, 0, W, H, paint);
            paint.setAlpha(255);
            bp.drawPiece(c, Chess.K, cx - s * 0.4f, cy, s * 0.8f, 0, 255);
            if (kind == LEVY) bp.drawFace(c, cx + s * 0.4f, cy, s * 0.65f, 1f);
            else bp.drawPiece(c, -Chess.N, cx + s * 0.4f, cy, s * 0.8f, 0, 255);
        }
    }
}
