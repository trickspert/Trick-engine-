package com.trick.chessmemes;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

/** Full-screen host for one scene. Extras: mode (script|dragon|boss|mine), file, boss. */
public final class StageActivity extends Activity {
    private StageView view;

    public static Intent script(Context c, String file) {
        return new Intent(c, StageActivity.class).putExtra("mode", "script").putExtra("file", file);
    }

    public static Intent mode(Context c, String mode) {
        return new Intent(c, StageActivity.class).putExtra("mode", mode);
    }

    public static Intent boss(Context c, int kind) {
        return new Intent(c, StageActivity.class).putExtra("mode", "boss").putExtra("boss", kind);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        Assets.load(this);
        Scene scene;
        String mode = getIntent().getStringExtra("mode");
        try {
            if ("dragon".equals(mode)) scene = new DragonScene(this);
            else if ("levyplay".equals(mode)) scene = new LevyPlayScene(this);
            else if ("dragonplay".equals(mode)) scene = new DragonPlayScene(this);
            else if ("boss".equals(mode)) scene = new BossScene(this, getIntent().getIntExtra("boss", BossScene.LEVY));
            else if ("mine".equals(mode)) {
                android.content.SharedPreferences p = Assets.prefs(this);
                scene = new ScriptScene(this, MemeScript.random(System.nanoTime(), p.getInt("laserColor", 0xFFFF2020),
                        p.getInt("theme", 0), p.getFloat("speed", 1f)));
            } else scene = new ScriptScene(this, MemeScript.load(this, getIntent().getStringExtra("file")));
        } catch (Exception e) {
            Toast.makeText(this, "Could not open meme: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        view = new StageView(this, scene);
        setContentView(view);
        immersive();
    }

    @SuppressWarnings("deprecation")
    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
    }

    @Override
    protected void onDestroy() {
        if (view != null) view.dispose();
        super.onDestroy();
    }
}
