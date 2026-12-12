import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import com.trick.chessmemes.*;
import java.io.File;
import java.io.FileOutputStream;

public class RenderTest {
    static final int W = 1080, H = 2340;
    final File out = new File(System.getProperty("out.dir"));
    public float t;

    public void run(Scene s, float until) throws Exception {
        while (t < until) { s.update(1 / 30f); t += 1 / 30f; Thread.sleep(1); }
    }
    public void shot(Scene s, String name) throws Exception {
        Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        s.draw(new Canvas(bm));
        out.mkdirs();
        FileOutputStream fo = new FileOutputStream(new File(out, name + ".png"));
        bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
    }
    void tap(Scene s, String sq) {
        float size = Math.min(W, H * 0.6f), barH = Math.max(10, H * 0.016f);
        float y0 = H - Math.max(barH * 4, H * 0.06f) - size, q = size / 8;
        int f = sq.charAt(0) - 'a', r = sq.charAt(1) - '1';
        s.onTap((W - size) / 2 + (f + 0.5f) * q, y0 + (7 - r + 0.5f) * q);
    }

    public static void main(String[] a) throws Exception { new RenderTest().render(); System.out.println("sound plays: " + android.media.SoundPool.plays); }
    public void render() throws Exception {
        Context ctx = new Context();
        Assets.load(ctx);
        System.out.println("memes: " + MemeScript.all(ctx).size());

        Scene s = new ScriptScene(ctx, MemeScript.load(ctx, "asset:memes/01_levy_sorry.json"));
        s.resize(W, H); t = 0;
        run(s, 0.1f); shot(s, "levy_0_start");
        run(s, 1.05f); shot(s, "levy_1_laser");
        run(s, 7.6f); shot(s, "levy_2_mid");
        run(s, 26.2f); shot(s, "levy_3_end");

        s = new DragonScene(ctx); s.resize(W, H); t = 0;
        run(s, 1.6f); shot(s, "dragon_0_gather");
        run(s, 3.4f); shot(s, "dragon_1_formed");
        run(s, 4.9f); shot(s, "dragon_2_flap");
        run(s, 5.9f); shot(s, "dragon_3_roar");

        MemeScript mine = MemeScript.random(42, 0xFF2FA8FF, 2, 1f);
        System.out.println("mine steps: " + mine.moves.size());
        s = new ScriptScene(ctx, mine); s.resize(W, H); t = 0;
        run(s, 1.0f); shot(s, "mine_0");

        for (int kind = 0; kind < 2; kind++) {
            s = new BossScene(ctx, kind); s.resize(W, H); t = 0;
            String k = kind == 0 ? "boss_levy" : "boss_dragon";
            run(s, 2.0f); shot(s, k + "_0_start");
            tap(s, "e2"); shot(s, k + "_1_select"); tap(s, "e4");
            String[][] mv = {{"g1", "f3"}, {"f1", "c4"}, {"d2", "d3"}, {"b1", "c3"}, {"c1", "g5"}, {"h2", "h3"}};
            float base = t + 2.2f; run(s, base);
            boolean got = false;
            for (int i = 0; i < mv.length; i++) {
                tap(s, mv[i][0]); tap(s, mv[i][1]);
                base = t + 2.4f;
                int when = kind == 0 ? 2 : 3;
                if (i == when) { float t0 = t; for (int f = 0; f < 6; f++) { run(s, t0 + 1.4f + f * 0.12f); shot(s, k + "_2_attack" + f); } }
                run(s, base);
            }
            shot(s, k + "_3_later");
        }
    }
}
