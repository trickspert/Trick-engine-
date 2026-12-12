package com.trick.chessmemes;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.FileOutputStream;
import java.io.InputStream;

/** Meme Maker: custom face (from the gallery), laser colour, board theme and speed. */
public final class MakerActivity extends Activity {
    private static final int REQ_FACE = 2;
    private LinearLayout root;
    private ImageView preview;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Assets.load(this);
        getWindow().setStatusBarColor(0xFF161512);
        getWindow().setNavigationBarColor(0xFF161512);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF161512);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(32));
        sv.addView(root);
        setContentView(sv);
        build();
    }

    private void build() {
        root.removeAllViews();
        final SharedPreferences p = Assets.prefs(this);
        root.addView(text("MEME MAKER", 26, Color.WHITE, true));

        label("FACE");
        LinearLayout faceRow = new LinearLayout(this);
        faceRow.setGravity(Gravity.CENTER_VERTICAL);
        preview = new ImageView(this);
        preview.setImageBitmap(Assets.face(this));
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        faceRow.addView(preview, new LinearLayout.LayoutParams(dp(96), dp(96)));
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.VERTICAL);
        btns.setPadding(dp(14), 0, 0, 0);
        btns.addView(button("Pick from gallery", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("image/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    startActivityForResult(Intent.createChooser(i, "Face"), REQ_FACE);
                } catch (Exception e) {
                    Toast.makeText(MakerActivity.this, "No gallery app available", Toast.LENGTH_SHORT).show();
                }
            }
        }));
        btns.addView(button("Use Levy", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                p.edit().putBoolean("useCustomFace", false).apply();
                build();
            }
        }));
        faceRow.addView(btns);
        root.addView(faceRow);

        label("LASER COLOUR");
        LinearLayout colors = new LinearLayout(this);
        int cur = p.getInt("laserColor", 0xFFFF2020);
        for (final int col : Assets.LASER_COLORS) {
            View sw = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(col);
            d.setStroke(dp(col == cur ? 4 : 1), col == cur ? Color.WHITE : 0xFF555555);
            sw.setBackground(d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
            lp.rightMargin = dp(10);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    p.edit().putInt("laserColor", col).apply();
                    build();
                }
            });
            colors.addView(sw, lp);
        }
        root.addView(colors);

        label("BOARD");
        LinearLayout themes = new LinearLayout(this);
        int th = p.getInt("theme", 0);
        for (int i = 0; i < BoardPainter.THEMES.length; i++) {
            final int idx = i;
            LinearLayout box = new LinearLayout(this);
            GradientDrawable d = new GradientDrawable();
            d.setColor(BoardPainter.THEMES[i][1]);
            d.setCornerRadius(dp(8));
            d.setStroke(dp(i == th ? 4 : 1), i == th ? Color.WHITE : 0xFF555555);
            box.setBackground(d);
            View inner = new View(this);
            inner.setBackgroundColor(BoardPainter.THEMES[i][0]);
            box.setPadding(dp(14), dp(14), dp(14), dp(14));
            box.addView(inner, new LinearLayout.LayoutParams(dp(28), dp(28)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(12);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    p.edit().putInt("theme", idx).apply();
                    build();
                }
            });
            themes.addView(box, lp);
        }
        root.addView(themes);

        label("SPEED");
        LinearLayout speeds = new LinearLayout(this);
        float sp = p.getFloat("speed", 1f);
        String[] names = {"Slow", "Normal", "Fast", "Insane"};
        float[] vals = {0.6f, 1f, 1.6f, 2.6f};
        for (int i = 0; i < names.length; i++) {
            final float v = vals[i];
            Button bt = button(names[i], new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    p.edit().putFloat("speed", v).apply();
                    build();
                }
            });
            if (Math.abs(sp - v) < 0.01f) bt.setTextColor(0xFFFFC21A);
            speeds.addView(bt);
        }
        root.addView(speeds);

        TextView hint = text("Face and laser colour are also used by \"Boss: Levy\".", 13, 0xFF9A958C, false);
        hint.setPadding(0, dp(18), 0, dp(8));
        root.addView(hint);
        Button play = button("PLAY MY MEME", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(StageActivity.mode(MakerActivity.this, "mine"));
            }
        });
        play.setTextSize(20);
        play.setTextColor(0xFF161512);
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(0xFFFFC21A);
        pb.setCornerRadius(dp(14));
        play.setBackground(pb);
        root.addView(play, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FACE || res != RESULT_OK || data == null || data.getData() == null) return;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = getContentResolver().openInputStream(data.getData());
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 384) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            in = getContentResolver().openInputStream(data.getData());
            Bitmap src = BitmapFactory.decodeStream(in, null, o);
            in.close();
            if (src == null) throw new IllegalArgumentException("unreadable image");
            int s = Math.min(src.getWidth(), src.getHeight());
            Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - s) / 2, (src.getHeight() - s) / 2, s, s);
            Bitmap out = Bitmap.createScaledBitmap(sq, 256, 256, true);
            FileOutputStream fo = new FileOutputStream(Assets.customFaceFile(this));
            out.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            Assets.prefs(this).edit().putBoolean("useCustomFace", true).apply();
            build();
        } catch (Exception e) {
            Toast.makeText(this, "Could not load that image: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void label(String s) {
        TextView t = text(s, 13, 0xFF9A958C, true);
        t.setPadding(0, dp(20), 0, dp(8));
        root.addView(t);
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xFF262421);
        d.setCornerRadius(dp(10));
        b.setBackground(d);
        b.setOnClickListener(l);
        b.setPadding(dp(12), 0, dp(12), 0);
        return b;
    }
}
