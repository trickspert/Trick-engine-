package com.trick.chessmemes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

/** Draws an 8x8 board (white at the bottom), pieces, highlights and the avatar king. */
public final class BoardPainter {
    public static final int[][] THEMES = {
            {0xFFEBD1A8, 0xFFA87B57}, // brown (clip 1)
            {0xFFE4E3D2, 0xFF7089A6}, // blue (clip 2)
            {0xFFEEEED2, 0xFF769656}, // green
    };

    public float x0, y0, sq;
    public int light, dark;
    public Bitmap face;
    /** Square holding the avatar (face) king, or -1. */
    public int avatarSq = -1;
    /** Highlighted squares (last move), -1 = none. */
    public int hiA = -1, hiB = -1;
    public int selected = -1;
    public long targets; // bitmask of legal destinations
    public int checkSq = -1;
    public float glow; // red glow around the avatar 0..1
    /** Glowing eyes on the face tile, 0..1, in {@link #eyeColor}. */
    public float eyeGlow;
    public int eyeColor = 0xFFFF2020;
    /** Eye positions inside the face image (u1, v1, u2, v2); defaults fit the Levy cartoon. */
    public float[] eyeUV = LEVY_EYES;
    public static final float[] LEVY_EYES = {0.405f, 0.364f, 0.609f, 0.364f};
    public static final float[] GENERIC_EYES = {0.37f, 0.40f, 0.63f, 0.40f};

    // one piece in flight
    public int animPiece, animFrom = -1, animTo = -1, animCaptured;
    public float animT = 1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();

    public void setTheme(int idx) {
        int[] t = THEMES[Math.max(0, Math.min(THEMES.length - 1, idx))];
        light = t[0];
        dark = t[1];
    }

    public void layout(float x0, float y0, float size) {
        this.x0 = x0;
        this.y0 = y0;
        this.sq = size / 8f;
    }

    public float cx(int s) { return x0 + ((s & 7) + 0.5f) * sq; }
    public float cy(int s) { return y0 + (7 - (s >> 3) + 0.5f) * sq; }

    public int hit(float x, float y) {
        int f = (int) Math.floor((x - x0) / sq), r = 7 - (int) Math.floor((y - y0) / sq);
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    /** Fill an area outside the board with the same checker pattern (clip 2 look). */
    public void drawTiles(Canvas c, int w, int h) {
        paint.setStyle(Paint.Style.FILL);
        int f0 = (int) Math.floor(-x0 / sq) - 1, f1 = (int) Math.ceil((w - x0) / sq) + 1;
        int r0 = (int) Math.floor(-y0 / sq) - 1, r1 = (int) Math.ceil((h - y0) / sq) + 1;
        for (int r = r0; r < r1; r++)
            for (int f = f0; f < f1; f++) {
                paint.setColor(((f + r) & 1) == 0 ? light : dark);
                c.drawRect(x0 + f * sq, y0 + r * sq, x0 + (f + 1) * sq + 1, y0 + (r + 1) * sq + 1, paint);
            }
    }

    public void drawSquares(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        for (int s = 0; s < 64; s++) {
            int f = s & 7, r = s >> 3;
            paint.setColor(((f + r) & 1) == 1 ? light : dark);
            float x = x0 + f * sq, y = y0 + (7 - r) * sq;
            c.drawRect(x, y, x + sq + 0.5f, y + sq + 0.5f, paint);
            if (s == hiA || s == hiB) {
                paint.setColor(0x9A6E8B3D);
                c.drawRect(x, y, x + sq + 0.5f, y + sq + 0.5f, paint);
            }
            if (s == selected) {
                paint.setColor(0x8848A0FF);
                c.drawRect(x, y, x + sq + 0.5f, y + sq + 0.5f, paint);
            }
        }
        if (checkSq >= 0) {
            paint.setColor(0xFFFF2020);
            for (int i = 4; i >= 1; i--) {
                paint.setAlpha(40 * i);
                c.drawCircle(cx(checkSq), cy(checkSq), sq * 0.15f * (5 - i) + sq * 0.12f, paint);
            }
            paint.setAlpha(255);
        }
    }

    public void drawTargets(Canvas c, int[] board) {
        if (targets == 0) return;
        paint.setColor(0x55000000);
        for (int s = 0; s < 64; s++) {
            if ((targets >> s & 1) == 0) continue;
            if (board[s] != 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sq * 0.09f);
                c.drawCircle(cx(s), cy(s), sq * 0.44f, paint);
                paint.setStyle(Paint.Style.FILL);
            } else {
                c.drawCircle(cx(s), cy(s), sq * 0.16f, paint);
            }
        }
    }

    public void drawPieces(Canvas c, int[] board) {
        for (int s = 0; s < 64; s++) {
            int p = board[s];
            if (p == 0) continue;
            if (animT < 1 && s == animTo) continue;
            if (s == avatarSq) drawFace(c, cx(s), cy(s), sq, 1f);
            else drawPiece(c, p, cx(s), cy(s), sq, 0, 255);
        }
        if (animT < 1 && animFrom >= 0) {
            if (animCaptured != 0) drawPiece(c, animCaptured, cx(animTo), cy(animTo), sq, 0, 255);
            float e = ease(animT);
            float x = cx(animFrom) + (cx(animTo) - cx(animFrom)) * e;
            float y = cy(animFrom) + (cy(animTo) - cy(animFrom)) * e;
            if (animTo == avatarSq) drawFace(c, x, y, sq, 1f);
            else drawPiece(c, animPiece, x, y, sq * (1 + 0.12f * (float) Math.sin(Math.PI * e)), 0, 255);
        }
    }

    public static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        return t < 0.5f ? 2 * t * t : 1 - (float) Math.pow(-2 * t + 2, 2) / 2;
    }

    public void drawPiece(Canvas c, int p, float x, float y, float size, float rotDeg, int alpha) {
        Bitmap bm = Assets.piece(p);
        if (bm == null) return;
        drawBitmap(c, bm, x, y, size, size, rotDeg, alpha);
    }

    public void drawBitmap(Canvas c, Bitmap bm, float x, float y, float w, float h, float rotDeg, int alpha) {
        src.set(0, 0, bm.getWidth(), bm.getHeight());
        dst.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2);
        paint.setAlpha(alpha);
        if (rotDeg != 0) {
            c.save();
            c.rotate(rotDeg, x, y);
            c.drawBitmap(bm, src, dst, paint);
            c.restore();
        } else {
            c.drawBitmap(bm, src, dst, paint);
        }
        paint.setAlpha(255);
    }

    /** Screen positions of the two eyes of a face tile drawn at (x, y) with this size. */
    public float[] eyes(float x, float y, float size) {
        return new float[]{x + (eyeUV[0] - 0.5f) * size, y + (eyeUV[1] - 0.5f) * size,
                x + (eyeUV[2] - 0.5f) * size, y + (eyeUV[3] - 0.5f) * size};
    }

    /** Eyes of the face king on its square. */
    public float[] eyes(int sqr) {
        return eyes(cx(sqr), cy(sqr), sq);
    }

    /** The avatar king: a black tile with the face, like in the clip. */
    public void drawFace(Canvas c, float x, float y, float size, float scale) {
        float h = size * scale / 2;
        if (glow > 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFF1A1A);
            for (int i = 4; i >= 1; i--) {
                paint.setAlpha((int) (35 * i * glow));
                c.drawRect(x - h - i * size * 0.06f, y - h - i * size * 0.06f, x + h + i * size * 0.06f, y + h + i * size * 0.06f, paint);
            }
            paint.setAlpha(255);
        }
        paint.setColor(0xFF000000);
        c.drawRect(x - h, y - h, x + h, y + h, paint);
        if (face != null) {
            src.set(0, 0, face.getWidth(), face.getHeight());
            dst.set(x - h, y - h, x + h, y + h);
            c.drawBitmap(face, src, dst, paint);
        }
        if (eyeGlow > 0) {
            float[] e = eyes(x, y, size * scale);
            paint.setStyle(Paint.Style.FILL);
            for (int k = 0; k < 4; k += 2) {
                paint.setColor(eyeColor);
                for (int i = 4; i >= 1; i--) {
                    paint.setAlpha((int) (55 * i * Math.min(1, eyeGlow)));
                    c.drawCircle(e[k], e[k + 1], size * 0.022f * (5 - i) * (0.6f + 0.6f * eyeGlow), paint);
                }
                paint.setColor(0xFFFFFFFF);
                paint.setAlpha((int) (255 * Math.min(1, eyeGlow)));
                c.drawCircle(e[k], e[k + 1], size * 0.03f, paint);
            }
            paint.setAlpha(255);
        }
    }
}
