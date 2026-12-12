import android.content.Context;
import com.trick.chessmemes.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Frames of the two "you move the pieces" modes, including forced wins via reflection. */
public class PlayTest {
    static Object get(Object o, Class<?> c, String f) throws Exception { Field x = c.getDeclaredField(f); x.setAccessible(true); return x.get(o); }
    static void put(Object o, Class<?> c, String f, Object v) throws Exception { Field x = c.getDeclaredField(f); x.setAccessible(true); x.set(o, v); }
    static void moved(Object s, int m) throws Exception {
        Method mm = s.getClass().getDeclaredMethod("onPlayerMoved", int.class); mm.setAccessible(true); mm.invoke(s, m);
    }
    public static void main(String[] a) throws Exception {
        Context ctx = new Context();
        Assets.load(ctx);
        RenderTest r = new RenderTest();
        int W = RenderTest.W, H = RenderTest.H;

        // ---- Levy: play e2e4, watch the eye lasers
        LevyPlayScene lv = new LevyPlayScene(ctx);
        lv.resize(W, H); r.t = 0;
        BoardPainter bp = (BoardPainter) get(lv, PlayScene.class, "bp");
        r.run(lv, 1.0f);
        lv.onTap(bp.cx(12), bp.cy(12)); r.shot(lv, "lp_0_select");
        lv.onTap(bp.cx(28), bp.cy(28));
        r.run(lv, 1.35f); r.shot(lv, "lp_1_aim");
        r.run(lv, 1.6f); r.shot(lv, "lp_2_laser");
        r.run(lv, 2.6f); r.shot(lv, "lp_3_after");
        // forced double check: rook e1 + bishop b5 both hit e8
        Chess g = (Chess) get(lv, PlayScene.class, "game");
        g.setPlacement("4A3/8/8/1B6/8/8/8/K3R3");
        moved(lv, 0);
        r.run(lv, 2.75f); r.shot(lv, "lp_4_doublecheck_zap");
        r.run(lv, 3.5f); r.shot(lv, "lp_5_face_falls");
        r.run(lv, 5.5f); r.shot(lv, "lp_6_win");
        System.out.println("levy finished=" + lv.finished());

        // ---- Dragon: two moves -> swoop
        DragonPlayScene dg = new DragonPlayScene(ctx);
        dg.resize(W, H); r.t = 0;
        bp = (BoardPainter) get(dg, PlayScene.class, "bp");
        r.run(dg, 1.6f); r.shot(dg, "dp_0_start");
        dg.onTap(bp.cx(12), bp.cy(12)); dg.onTap(bp.cx(28), bp.cy(28));
        r.run(dg, 2.5f);
        dg.onTap(bp.cx(11), bp.cy(11)); dg.onTap(bp.cx(27), bp.cy(27));
        float t0 = r.t + 0.25f + 0.3f;
        String[] nm = {"roar", "flyoff", "fall", "fall2", "impact", "rise"};
        float[] at = {0.3f, 0.85f, 1.45f, 1.65f, 1.85f, 2.3f};
        for (int i = 0; i < nm.length; i++) { r.run(dg, t0 + at[i]); r.shot(dg, "dp_" + (i + 1) + "_" + nm[i]); }
        r.run(dg, t0 + 3.2f);
        // forced killing blow: a pawn lands in the shadow
        g = (Chess) get(dg, PlayScene.class, "game");
        int lair = (Integer) get(dg, DragonPlayScene.class, "lair");
        g.b[lair] = Chess.P;
        put(dg, DragonPlayScene.class, "hp", 1);
        put(dg, PlayScene.class, "playerTurn", false);
        moved(dg, lair << 6);
        float t1 = r.t;
        r.run(dg, t1 + 0.2f); r.shot(dg, "dp_7_hit");
        r.run(dg, t1 + 1.3f); r.shot(dg, "dp_8_falling_apart");
        r.run(dg, t1 + 3.4f); r.shot(dg, "dp_9_win");
        System.out.println("dragon finished=" + dg.finished());
    }
}
