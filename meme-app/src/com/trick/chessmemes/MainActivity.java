package com.trick.chessmemes;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

/** The meme menu: every meme, the boss fights, the Meme Maker and importing new memes. */
public final class MainActivity extends Activity {
    private static final int REQ_IMPORT = 1;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Assets.load(this);
        getWindow().setStatusBarColor(0xFF161512);
        getWindow().setNavigationBarColor(0xFF161512);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF161512);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        list.setPadding(p, dp(24), p, dp(32));
        sv.addView(list);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private void build() {
        list.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView face = new ImageView(this);
        face.setImageBitmap(Assets.face(this));
        face.setScaleType(ImageView.ScaleType.CENTER_CROP);
        head.addView(face, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView title = text("CHESS MEMES", 28, Color.WHITE, true);
        title.setPadding(dp(14), 0, 0, 0);
        head.addView(title);
        list.addView(head);

        section("PLAY THE MEMES  (you move the pieces)");
        list.addView(card(Assets.face(this), "Play: Levy, I'm Sorry", "Survive his eye lasers. Double-check him to win",
                0xFFFF2020, go(StageActivity.mode(this, "levyplay"))));
        list.addView(card(Assets.BLACK[Chess.N], "Play: Chess Dragon", "Hit it in its shadow before it smashes your army",
                0xFF7089A6, go(StageActivity.mode(this, "dragonplay"))));

        section("WATCH THE MEMES");
        List<MemeScript> memes = MemeScript.all(this);
        for (final MemeScript m : memes) {
            final boolean imported = !m.file.startsWith("asset:");
            View card = card(Assets.face(this), m.title, imported ? "Imported meme" : "Laser king vs. the white army",
                    m.laserColor, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            startActivity(StageActivity.script(MainActivity.this, m.file));
                        }
                    });
            if (imported) {
                card.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        confirmDelete(m);
                        return true;
                    }
                });
            }
            list.addView(card);
        }
        list.addView(card(Assets.BLACK[Chess.N], "Chess Dragon", "Black's army turns into a dragon", 0xFF7089A6,
                go(StageActivity.mode(this, "dragon"))));
        list.addView(card(Assets.WHITE[Chess.Q], "My Meme", "Your face, your laser, random carnage", 0xFFFFC21A,
                go(StageActivity.mode(this, "mine"))));

        section("BOSS FIGHTS  (full chess vs. their army)");
        list.addView(card(Assets.face(this), "Boss: Levy's Army", "Checkmate Levy before his lasers wipe you out",
                0xFFFF2020, go(StageActivity.boss(this, BossScene.LEVY))));
        list.addView(card(Assets.BLACK[Chess.K], "Boss: Dragon's Army", "Checkmate the dragon's army, dodge the fire",
                0xFFFF8A1A, go(StageActivity.boss(this, BossScene.DRAGON))));

        section("MAKE MORE");
        list.addView(card(Assets.WHITE[Chess.B], "Meme Maker", "Pick a face, laser colour, board and speed",
                0xFF39FF5A, go(new Intent(this, MakerActivity.class))));
        list.addView(card(Assets.WHITE[Chess.R], "Import meme script", "Load a .json meme file", 0xFF2FA8FF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.setType("*/*");
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        try {
                            startActivityForResult(Intent.createChooser(i, "Meme script"), REQ_IMPORT);
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "No file picker available", Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
        list.addView(card(Assets.WHITE[Chess.P], "Request a new meme", "How to get your next meme added", 0xFFB44CFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("New meme")
                                .setMessage("Send Claude the clip (video or screenshots) of the chess meme you want. "
                                        + "Each new meme becomes its own button in this menu.\n\n"
                                        + "You can also write a meme script (.json) and load it with "
                                        + "\"Import meme script\" — the format is in meme-app/README.md.")
                                .setPositiveButton("OK", null).show();
                    }
                }));
    }

    private View.OnClickListener go(final Intent i) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(i);
            }
        };
    }

    private void confirmDelete(final MemeScript m) {
        new AlertDialog.Builder(this).setTitle("Delete \"" + m.title + "\"?")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        new File(m.file).delete();
                        build();
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_IMPORT || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        try {
            String title = MemeScript.importJson(this, MemeScript.readAll(getContentResolver().openInputStream(u)));
            Toast.makeText(this, "Added: " + title, Toast.LENGTH_SHORT).show();
            build();
        } catch (Exception e) {
            Toast.makeText(this, "Not a valid meme script: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ ui helpers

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

    private void section(String s) {
        TextView t = text(s, 13, 0xFF9A958C, true);
        t.setPadding(dp(4), dp(22), 0, dp(8));
        t.setLetterSpacing(0.08f);
        list.addView(t);
    }

    private View card(Bitmap icon, String title, String sub, int accent, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF262421);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(2), (accent & 0x00FFFFFF) | 0x88000000);
        row.setBackground(bg);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(icon);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setColor(0xFF000000);
        ibg.setCornerRadius(dp(8));
        iv.setBackground(ibg);
        iv.setClipToOutline(true);
        row.addView(iv, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, 0, 0);
        col.addView(text(title, 18, Color.WHITE, true));
        col.addView(text(sub, 13, 0xFFB5B0A8, false));
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.setOnClickListener(click);
        row.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);
        return row;
    }
}
