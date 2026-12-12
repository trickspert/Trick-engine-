import com.trick.chessmemes.Chess;
import java.util.Random;

/** Perft against known node counts + a short engine self-play smoke test. */
public class PerftTest {
    static long perft(Chess c, int d) {
        if (d == 0) return 1;
        int[] m = new int[256];
        int n = c.legal(m);
        if (d == 1) return n;
        long s = 0;
        for (int i = 0; i < n; i++) { c.make(m[i]); s += perft(c, d - 1); c.unmake(); }
        return s;
    }
    static void setFen(Chess c, String fen) {
        String[] p = fen.split(" ");
        c.setPlacement(p[0]);
        c.side = p[1].equals("w") ? 1 : -1;
        c.castle = 0;
        if (p[2].contains("K")) c.castle |= 1; if (p[2].contains("Q")) c.castle |= 2;
        if (p[2].contains("k")) c.castle |= 4; if (p[2].contains("q")) c.castle |= 8;
        c.ep = p[3].equals("-") ? -1 : Chess.sq(p[3]);
    }
    public static void main(String[] a) {
        boolean ok = true;
        Object[][] cases = {
            {"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -", 4, 197281L},
            {"r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -", 3, 97862L},
            {"8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -", 5, 674624L},
        };
        for (Object[] cs : cases) {
            Chess c = new Chess();
            setFen(c, (String) cs[0]);
            long got = perft(c, (Integer) cs[1]);
            boolean pass = got == (Long) cs[2];
            ok &= pass;
            System.out.println((pass ? "PASS " : "FAIL ") + "perft " + cs[1] + " = " + got + " (want " + cs[2] + ")");
        }
        // note: engine only promotes to queen, so perft positions avoid underpromotion counts
        Chess g = new Chess(); g.setStart();
        Random r = new Random(1);
        int[] m = new int[256];
        long t0 = System.currentTimeMillis(); int plies = 0; long worst = 0;
        while (plies < 120) {
            if (g.legal(m) == 0 || g.insufficient()) break;
            long t = System.currentTimeMillis();
            int mv = g.think(2, r, 18);
            worst = Math.max(worst, System.currentTimeMillis() - t);
            g.make(mv); plies++;
        }
        System.out.println("selfplay plies=" + plies + " worstMoveMs=" + worst + " total=" + (System.currentTimeMillis() - t0) + "ms");
        System.exit(ok ? 0 : 1);
    }
}
