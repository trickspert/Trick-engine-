package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Base for the "play the clip" modes: you move white's pieces by real chess rules while the
 * meme villain (who never moves) attacks them. Handles selection, legal-move dots and move animation.
 */
public abstract class PlayScene extends Scene {
    protected final BoardPainter bp = new BoardPainter();
    protected final Chess game = new Chess();
    protected final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] legal = new int[256];
    private int legalN;
    protected boolean playerTurn;
    private boolean animating;
    private float animTime;
    private int pending;

    protected PlayScene(Context ctx) {
        super(ctx);
    }

    /** Hand the move to the player (the villain never moves, so it is always white's turn). */
    protected void beginTurn() {
        game.side = Chess.WHITE;
        game.ep = -1;
        legalN = game.legal(legal);
        bp.selected = -1;
        bp.targets = 0;
        playerTurn = legalN > 0;
        if (!playerTurn) onPlayerMoved(0); // boxed in: the villain just goes again
    }

    protected void endTurn() {
        playerTurn = false;
        bp.selected = -1;
        bp.targets = 0;
    }

    /** Called once the player's move has finished animating (m == 0: no legal move). */
    protected abstract void onPlayerMoved(int m);

    protected void updateMoveAnim(float dt) {
        if (!animating) return;
        animTime += dt;
        bp.animT = Math.min(1, animTime / 0.22f);
        if (bp.animT >= 1) {
            animating = false;
            onPlayerMoved(pending);
        }
    }

    @Override
    public boolean onTap(float x, float y) {
        int s = bp.hit(x, y);
        if (s < 0) return false;
        if (!playerTurn) return true;
        if (bp.selected >= 0 && (bp.targets >> s & 1) != 0) {
            for (int i = 0; i < legalN; i++) {
                if (Chess.from(legal[i]) == bp.selected && Chess.to(legal[i]) == s) {
                    play(legal[i]);
                    return true;
                }
            }
        }
        if (game.b[s] > 0 && s != bp.selected) {
            bp.selected = s;
            bp.targets = 0;
            for (int i = 0; i < legalN; i++) if (Chess.from(legal[i]) == s) bp.targets |= 1L << Chess.to(legal[i]);
            Assets.play(Assets.sMove, 0.3f, 1.5f);
        } else {
            bp.selected = -1;
            bp.targets = 0;
        }
        return true;
    }

    private void play(int m) {
        int f = Chess.from(m), t = Chess.to(m);
        bp.animPiece = game.b[f];
        bp.animCaptured = 0;
        bp.animFrom = f;
        bp.animTo = t;
        bp.animT = 0;
        bp.hiA = f;
        bp.hiB = t;
        game.make(m);
        if (Chess.promo(m) != 0) bp.animPiece = game.b[t];
        Assets.play(Assets.sMove, 0.9f);
        endTurn();
        animating = true;
        animTime = 0;
        pending = m;
    }

    protected void resetBoardState() {
        playerTurn = false;
        animating = false;
        bp.hiA = bp.hiB = -1;
        bp.selected = -1;
        bp.targets = 0;
        bp.animT = 1;
        bp.checkSq = -1;
        fx.clear();
    }

    /** Pick a white piece to destroy: preferred if given and not the king, else weighted random; king last. */
    protected int pickVictim(int preferred, float preferChance) {
        if (preferred >= 0 && game.b[preferred] > 0 && game.b[preferred] != Chess.K && fx.rnd.nextFloat() < preferChance)
            return preferred;
        int[] w = {0, 3, 4, 4, 5, 6, 0};
        int total = 0, king = -1;
        for (int s = 0; s < 64; s++) {
            int p = game.b[s];
            if (p > 0 && p != Chess.K) total += w[p];
            if (p == Chess.K) king = s;
        }
        if (total == 0) return king;
        int r = fx.rnd.nextInt(total);
        for (int s = 0; s < 64; s++) {
            int p = game.b[s];
            if (p > 0 && p != Chess.K) {
                r -= w[p];
                if (r < 0) return s;
            }
        }
        return king;
    }

    protected boolean whiteLeft() {
        for (int p : game.b) if (p > 0) return true;
        return false;
    }

    /** Victory screen: golden rays and a giant white king. */
    protected void drawTrophy(Canvas c, float cx, float cy, float s, float t) {
        float k = Math.min(1, t / 0.8f);
        s *= BoardPainter.ease(k);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFD34A);
        c.save();
        c.rotate(t * 30, cx, cy);
        for (int i = 0; i < 12; i++) {
            paint.setAlpha((int) (90 * k));
            c.rotate(30, cx, cy);
            c.drawRect(cx - s * 0.06f, cy - s * 1.1f, cx + s * 0.06f, cy, paint);
        }
        c.restore();
        paint.setAlpha(255);
        bp.drawPiece(c, Chess.K, cx, cy, s * 1.2f, (float) Math.sin(t * 3) * 6, 255);
    }
}
