package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Canvas;

/** One full-screen experience (a scripted meme, the dragon clip or a boss fight). */
public abstract class Scene {
    protected final Context ctx;
    protected final Fx fx = new Fx();
    protected int W, H;

    protected Scene(Context ctx) {
        this.ctx = ctx;
    }

    public void resize(int w, int h) {
        W = w;
        H = h;
        layout();
    }

    protected abstract void layout();

    public abstract void restart();

    public abstract void update(float dt);

    public abstract void draw(Canvas c);

    /** Return true if the tap was consumed by the scene (otherwise it toggles the controls). */
    public boolean onTap(float x, float y) {
        return false;
    }

    /** Controls (replay / exit) are shown permanently once this is true. */
    public boolean finished() {
        return false;
    }

    public void dispose() {}
}
