package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Canvas;

/**
 * Plays a {@link MemeScript}: white moves, the face king fires a laser and the piece is gone.
 * Recreates the "Levy laser" clip (without any caption text).
 */
public final class ScriptScene extends Scene {
    private final MemeScript script;
    private final BoardPainter bp = new BoardPainter();
    private final Chess board = new Chess();
    private int step;
    private float timer;
    private int phase; // 0 = pre-move wait, 1 = moving, 2 = wait, 3 = zapping, 4 = victory
    private int zapIdx;
    private float victoryT;
    private boolean done;
    private final float speed;

    public ScriptScene(Context ctx, MemeScript script) {
        super(ctx);
        this.script = script;
        this.speed = 1f;
        bp.setTheme(script.theme);
        bp.face = Assets.face(ctx);
        bp.eyeUV = Assets.isLevyFace(ctx) ? BoardPainter.LEVY_EYES : BoardPainter.GENERIC_EYES;
        bp.eyeColor = script.laserColor;
        restart();
    }

    @Override
    protected void layout() {
        float size = Math.min(W, H * 0.9f);
        bp.layout((W - size) / 2, (H - size) / 2, size);
        fx.unit = bp.sq / 135f;
    }

    @Override
    public void restart() {
        board.setPlacement(script.setup);
        bp.avatarSq = findAvatar();
        bp.hiA = bp.hiB = -1;
        bp.animT = 1;
        step = 0;
        phase = 0;
        timer = 0;
        zapIdx = 0;
        victoryT = 0;
        done = false;
        fx.clear();
    }

    private int findAvatar() {
        // the avatar is the black king written as 'A' in setup
        int r = 7, f = 0;
        String s = script.setup;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/') { r--; f = 0; continue; }
            if (c >= '1' && c <= '8') { f += c - '0'; continue; }
            if (c == 'A') return r * 8 + f;
            f++;
        }
        return -1;
    }

    private float stepSec() {
        return script.stepMs / 1000f / speed;
    }

    @Override
    public void update(float dt) {
        fx.update(dt);
        timer += dt;
        bp.glow = Math.max(0, bp.glow - dt * 2.5f);
        bp.eyeGlow = Math.max(0, bp.eyeGlow - dt * 2.2f);
        float S = stepSec();
        if (phase == 4) {
            victoryT += dt;
            if (victoryT > 2.4f) done = true;
            if (script.loop && victoryT > 4.5f) restart();
            return;
        }
        if (step >= script.moves.size()) {
            phase = 4;
            victoryT = 0;
            Assets.play(Assets.sBoom, 0.5f, 0.7f);
            return;
        }
        switch (phase) {
            case 0:
                if (timer >= S * 0.12f) {
                    int[] mv = script.moves.get(step);
                    if (mv != null && board.b[mv[0]] != 0) {
                        startMove(mv[0], mv[1]);
                        phase = 1;
                    } else {
                        phase = 2;
                    }
                    timer = 0;
                }
                break;
            case 1:
                bp.animT = Math.min(1, timer / (0.28f / speed));
                if (bp.animT >= 1) {
                    phase = 2;
                    timer = 0;
                }
                break;
            case 2:
                if (timer >= S * 0.3f) {
                    phase = 3;
                    timer = 0;
                    zapIdx = 0;
                }
                break;
            case 3: {
                int[] z = script.zaps.get(step);
                float gap = 0.32f / speed;
                while (zapIdx < z.length && timer >= zapIdx * gap) {
                    fire(z[zapIdx]);
                    zapIdx++;
                }
                if (zapIdx >= z.length && timer >= Math.max(S * 0.45f, z.length * gap + 0.35f)) {
                    step++;
                    phase = 0;
                    timer = 0;
                }
                break;
            }
        }
    }

    private void startMove(int f, int t) {
        int p = board.b[f];
        bp.animPiece = p;
        bp.animFrom = f;
        bp.animTo = t;
        bp.animT = 0;
        bp.hiA = f;
        bp.hiB = t;
        boolean cap = board.b[t] != 0;
        board.b[t] = p;
        board.b[f] = 0;
        if (f == bp.avatarSq) bp.avatarSq = t;
        // castling in a script: move the rook too
        if (Math.abs(p) == Chess.K && Math.abs(t - f) == 2) {
            int rf = t > f ? f + 3 : f - 4, rt = t > f ? f + 1 : f - 1;
            board.b[rt] = board.b[rf];
            board.b[rf] = 0;
        }
        // pawn reaching the last rank becomes a queen
        if (p == Chess.P && (t >> 3) == 7) board.b[t] = Chess.Q;
        Assets.play(cap ? Assets.sCapture : Assets.sMove, 0.8f);
    }

    private void fire(final int target) {
        if (bp.avatarSq < 0) return;
        bp.glow = 0.6f;
        bp.eyeGlow = 1.2f;
        Assets.play(Assets.sLaser, 1f);
        fx.eyeLasers(bp.eyes(bp.avatarSq), bp.cx(target), bp.cy(target), script.laserColor,
                0.42f / speed, 0.06f / speed, new Fx.Hit() {
                    @Override
                    public void onHit() {
                        if (board.b[target] != 0) {
                            board.b[target] = 0;
                            fx.zap(bp.cx(target), bp.cy(target), script.laserColor, bp.sq / 135f);
                        }
                    }
                });
    }

    @Override
    public void draw(Canvas c) {
        c.drawColor(0xFF000000);
        c.save();
        c.translate(fx.shakeX(), fx.shakeY());
        bp.drawSquares(c);
        bp.drawPieces(c, board.b);
        if (phase == 4 && bp.avatarSq >= 0) {
            // victory pulse of the face
            float k = 1 + 0.18f * (float) Math.abs(Math.sin(victoryT * 4)) * Math.max(0, 1 - victoryT / 3);
            bp.glow = 0.6f + 0.4f * (float) Math.sin(victoryT * 6);
            bp.drawFace(c, bp.cx(bp.avatarSq), bp.cy(bp.avatarSq), bp.sq, k);
        }
        fx.draw(c);
        c.restore();
        fx.drawOverlay(c, W, H);
    }

    @Override
    public boolean finished() {
        return done && !script.loop;
    }
}
