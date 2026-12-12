package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Canvas;

/**
 * "Levy, I'm Sorry" as a game: the board from the clip (Levy alone on e8, white's full army),
 * but you move white. After every move Levy fires two eye lasers and deletes a piece, usually
 * the one you just moved. Levy never moves, so if you give check he lasers the checking piece.
 * The only way to beat him is to still have him in check after his laser (double check, or a
 * battery behind the checking piece). Lose when he has lasered your whole army.
 */
public final class LevyPlayScene extends PlayScene {
    private static final int INTRO = 0, PLAYER = 1, AIM = 2, ZAP = 3, WIN = 4, LOSE = 5;
    private static final String SETUP = "4A3/8/8/8/8/8/PPPPPPPP/RNBQKBNR";

    private final int laserColor;
    private int state;
    private float st;
    private int lastTo = -1;
    private int levySq = 60;
    private final int[] att = new int[16];
    // falling face on defeat
    private float faceX, faceY, faceVX, faceVY, faceRot;

    public LevyPlayScene(Context ctx) {
        super(ctx);
        laserColor = Assets.laserColor(ctx, 0xFFFF1A1A);
        bp.setTheme(0);
        bp.face = Assets.face(ctx);
        bp.eyeUV = Assets.isLevyFace(ctx) ? BoardPainter.LEVY_EYES : BoardPainter.GENERIC_EYES;
        bp.eyeColor = laserColor;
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
        resetBoardState();
        game.setPlacement(SETUP);
        levySq = 60;
        bp.avatarSq = levySq;
        lastTo = -1;
        state = INTRO;
        st = 0;
    }

    private void set(int s) {
        state = s;
        st = 0;
    }

    @Override
    protected void onPlayerMoved(int m) {
        lastTo = m == 0 ? -1 : Chess.to(m);
        set(AIM);
        Assets.play(Assets.sCharge, 0.35f, 1.6f);
    }

    @Override
    public void update(float dt) {
        st += dt;
        fx.update(dt);
        updateMoveAnim(dt);
        bp.glow = Math.max(0, bp.glow - dt * 2f);
        if (state != AIM) bp.eyeGlow = Math.max(0, bp.eyeGlow - dt * 2.5f);
        bp.checkSq = state == PLAYER || state == AIM ? (game.attackers(levySq, Chess.WHITE, att) > 0 ? levySq : -1) : -1;
        switch (state) {
            case INTRO:
                bp.eyeGlow = st < 0.6f ? (float) Math.sin(st / 0.6f * Math.PI) : 0;
                if (st > 0.7f) {
                    set(PLAYER);
                    beginTurn();
                }
                break;
            case AIM:
                bp.eyeGlow = Math.min(1.2f, st / 0.3f);
                if (st > 0.3f) fire();
                break;
            case ZAP:
                if (st > 0.55f && !fx.busy()) judge();
                break;
            case WIN:
                faceVY += 2600 * fx.unit * dt;
                faceX += faceVX * dt;
                faceY += faceVY * dt;
                faceRot += 420 * dt;
                if (st > 0.9f && st - dt <= 0.9f) {
                    fx.explode(faceX, Math.min(faceY, H - bp.sq), laserColor, fx.unit * 2f);
                    Assets.play(Assets.sBoom, 1f, 0.7f);
                    Assets.play(Assets.sWin, 0.9f);
                }
                break;
            case LOSE:
                bp.glow = 0.6f + 0.4f * (float) Math.sin(st * 6);
                break;
        }
    }

    private int pendingTarget = -1;

    private void fire() {
        int n = game.attackers(levySq, Chess.WHITE, att);
        int target;
        if (n > 0) {
            // in check: laser the strongest checker
            target = att[0];
            for (int i = 1; i < n; i++) if (Math.abs(game.b[att[i]]) > Math.abs(game.b[target])) target = att[i];
        } else {
            target = pickVictim(lastTo, 0.7f);
        }
        set(ZAP);
        pendingTarget = target;
        if (target < 0) return;
        final int t = target;
        bp.glow = 0.7f;
        bp.eyeGlow = 1.3f;
        Assets.play(Assets.sLaser, 1f);
        fx.eyeLasers(bp.eyes(levySq), bp.cx(t), bp.cy(t), laserColor, 0.42f, 0.06f, new Fx.Hit() {
            @Override
            public void onHit() {
                if (game.b[t] != 0) {
                    game.removePiece(t);
                    fx.zap(bp.cx(t), bp.cy(t), laserColor, bp.sq / 135f);
                }
            }
        });
    }

    private void judge() {
        if (game.attackers(levySq, Chess.WHITE, att) > 0) {
            // still in check after his laser: Levy is done
            set(WIN);
            bp.avatarSq = -1;
            faceX = bp.cx(levySq);
            faceY = bp.cy(levySq);
            faceVX = (fx.rnd.nextFloat() - 0.5f) * 500 * fx.unit;
            faceVY = -1300 * fx.unit;
            faceRot = 0;
            game.b[levySq] = 0;
            fx.explode(faceX, faceY, 0xFFFFFFFF, fx.unit * 1.2f);
            Assets.play(Assets.sLaser, 1f, 0.55f);
            endTurn();
            return;
        }
        if (!whiteLeft()) {
            set(LOSE);
            Assets.play(Assets.sLose, 0.9f);
            endTurn();
            return;
        }
        set(PLAYER);
        beginTurn();
    }

    @Override
    public void draw(Canvas c) {
        c.drawColor(0xFF000000);
        c.save();
        c.translate(fx.shakeX(), fx.shakeY());
        bp.drawSquares(c);
        bp.drawTargets(c, game.b);
        bp.drawPieces(c, game.b);
        if (state == LOSE) {
            float k = 1 + 0.18f * (float) Math.abs(Math.sin(st * 4)) * Math.max(0, 1 - st / 3);
            bp.drawFace(c, bp.cx(levySq), bp.cy(levySq), bp.sq, k);
        }
        if (state == WIN && st < 0.9f) {
            c.save();
            c.rotate(faceRot, faceX, faceY);
            bp.drawFace(c, faceX, faceY, bp.sq, 1.15f);
            c.restore();
        }
        fx.draw(c);
        c.restore();
        fx.drawOverlay(c, W, H);
        if (state == WIN && st > 1.0f) drawTrophy(c, W / 2f, bp.y0 + bp.sq * 4, bp.sq * 3, st - 1.0f);
    }

    @Override
    public boolean finished() {
        return (state == WIN && st > 2.2f) || (state == LOSE && st > 2.4f);
    }
}
