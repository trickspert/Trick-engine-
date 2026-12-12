package com.trick.chessmemes;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/** Runs a {@link Scene} every frame and draws the icon-only replay / exit controls. */
public final class StageView extends View {
    private final Scene scene;
    private long last;
    private float controls; // seconds the controls stay visible after a tap
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private float bx1, bx2, by, br;

    public StageView(Context c, Scene scene) {
        super(c);
        this.scene = scene;
        setKeepScreenOn(true);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        scene.resize(w, h);
        br = Math.min(w, h) * 0.075f;
        by = h - br * 1.6f;
        bx1 = w / 2f - br * 1.4f;
        bx2 = w / 2f + br * 1.4f;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1000f);
        last = now;
        scene.update(dt);
        scene.draw(c);
        controls = Math.max(0, controls - dt);
        if (scene.finished() || controls > 0) drawControls(c, scene.finished() ? 1 : Math.min(1, controls * 2));
        postInvalidateOnAnimation();
    }

    private void drawControls(Canvas c, float a) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCC000000);
        paint.setAlpha((int) (200 * a));
        c.drawCircle(bx1, by, br, paint);
        c.drawCircle(bx2, by, br, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha((int) (255 * a));
        // replay: circular arrow
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(br * 0.14f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float r = br * 0.45f;
        rf.set(bx1 - r, by - r, bx1 + r, by + r);
        c.drawArc(rf, -60, 290, false, paint);
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        float ax = bx1 + r * (float) Math.cos(Math.toRadians(-60)), ay = by + r * (float) Math.sin(Math.toRadians(-60));
        path.moveTo(ax + br * 0.2f, ay - br * 0.05f);
        path.lineTo(ax - br * 0.12f, ay - br * 0.22f);
        path.lineTo(ax - br * 0.05f, ay + br * 0.2f);
        path.close();
        c.drawPath(path, paint);
        // exit: X
        paint.setStyle(Paint.Style.STROKE);
        float x = br * 0.32f;
        c.drawLine(bx2 - x, by - x, bx2 + x, by + x, paint);
        c.drawLine(bx2 - x, by + x, bx2 + x, by - x, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
        float x = e.getX(), y = e.getY();
        boolean shown = scene.finished() || controls > 0;
        if (shown) {
            if (Math.hypot(x - bx1, y - by) < br * 1.1f) {
                scene.restart();
                controls = 0;
                return true;
            }
            if (Math.hypot(x - bx2, y - by) < br * 1.1f) {
                ((Activity) getContext()).finish();
                return true;
            }
        }
        if (!scene.onTap(x, y)) controls = controls > 0 ? 0 : 3f;
        return true;
    }

    public void dispose() {
        scene.dispose();
    }
}
