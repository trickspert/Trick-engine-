import android.content.Context;
import com.trick.chessmemes.*;
import java.lang.reflect.Method;
public class EndTest {
    public static void main(String[] a) throws Exception {
        Context ctx = new Context();
        Assets.load(ctx);
        RenderTest r = new RenderTest();
        String[] names = {"draw", "win", "lose"};
        for (int kind = 0; kind < 2; kind++)
            for (int res = -1; res <= 1; res++) {
                BossScene s = new BossScene(ctx, kind);
                s.resize(RenderTest.W, RenderTest.H);
                r.t = 0;
                r.run(s, 2f);
                Method m = BossScene.class.getDeclaredMethod("finish", int.class);
                m.setAccessible(true);
                m.invoke(s, res);
                String n = (kind == 0 ? "levy_" : "dragon_") + names[res == 0 ? 0 : res == 1 ? 1 : 2];
                r.run(s, 2.4f); r.shot(s, "end_" + n + "_a");
                r.run(s, 4.5f); r.shot(s, "end_" + n + "_b");
                System.out.println(n + " finished=" + s.finished());
            }
        Scene s = new ScriptScene(ctx, MemeScript.load(ctx, "asset:memes/02_levy_rage.json"));
        s.resize(RenderTest.W, RenderTest.H); r.t = 0; r.run(s, 1.2f); r.shot(s, "rage_1");
    }
}
