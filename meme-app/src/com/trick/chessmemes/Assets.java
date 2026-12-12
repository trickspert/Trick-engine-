package com.trick.chessmemes;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;

/** Bitmaps, sounds and user settings shared by every screen. */
public final class Assets {
    private Assets() {}

    public static final Bitmap[] WHITE = new Bitmap[7], BLACK = new Bitmap[7];
    public static Bitmap levyFace;
    private static Bitmap customFace;
    private static long customStamp = -1;

    private static SoundPool pool;
    public static int sLaser, sBoom, sMove, sCapture, sRoar, sFlap, sFire, sWin, sLose, sCharge;

    public static final String PREFS = "chessmemes";
    public static final int[] LASER_COLORS = {0xFFFF2020, 0xFF2FA8FF, 0xFF39FF5A, 0xFFB44CFF, 0xFFFFC21A, 0xFFFFFFFF};

    public static synchronized void load(Context c) {
        if (WHITE[1] != null) return;
        Context a = c.getApplicationContext();
        int[] w = {0, R.drawable.wp, R.drawable.wn, R.drawable.wb, R.drawable.wr, R.drawable.wq, R.drawable.wk};
        int[] bl = {0, R.drawable.bp, R.drawable.bn, R.drawable.bb, R.drawable.br, R.drawable.bq, R.drawable.bk};
        for (int i = 1; i <= 6; i++) {
            WHITE[i] = BitmapFactory.decodeResource(a.getResources(), w[i]);
            BLACK[i] = BitmapFactory.decodeResource(a.getResources(), bl[i]);
        }
        levyFace = BitmapFactory.decodeResource(a.getResources(), R.drawable.avatar_levy);

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        pool = new SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attrs).build();
        sLaser = pool.load(a, R.raw.laser, 1);
        sBoom = pool.load(a, R.raw.boom, 1);
        sMove = pool.load(a, R.raw.move, 1);
        sCapture = pool.load(a, R.raw.capture, 1);
        sRoar = pool.load(a, R.raw.roar, 1);
        sFlap = pool.load(a, R.raw.flap, 1);
        sFire = pool.load(a, R.raw.fire, 1);
        sWin = pool.load(a, R.raw.win, 1);
        sLose = pool.load(a, R.raw.lose, 1);
        sCharge = pool.load(a, R.raw.charge, 1);
    }

    public static void play(int id, float vol) {
        play(id, vol, 1f);
    }

    public static void play(int id, float vol, float rate) {
        if (pool != null && id != 0) pool.play(id, vol, vol, 1, 0, rate);
    }

    public static Bitmap piece(int p) {
        if (p == 0) return null;
        return p > 0 ? WHITE[p] : BLACK[-p];
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static File customFaceFile(Context c) {
        return new File(c.getFilesDir(), "custom_face.png");
    }

    /** Face used for the avatar king: the Meme Maker face when enabled, else Levy. */
    public static Bitmap face(Context c) {
        if (prefs(c).getBoolean("useCustomFace", false)) {
            File f = customFaceFile(c);
            if (f.exists()) {
                if (customFace == null || customStamp != f.lastModified()) {
                    customFace = BitmapFactory.decodeFile(f.getAbsolutePath());
                    customStamp = f.lastModified();
                }
                if (customFace != null) return customFace;
            }
        }
        return levyFace;
    }

    public static boolean isLevyFace(Context c) {
        return face(c) == levyFace;
    }

    public static int laserColor(Context c, int fallback) {
        return prefs(c).getInt("laserColor", fallback);
    }

    public static float speed(Context c) {
        return prefs(c).getFloat("speed", 1f);
    }
}
