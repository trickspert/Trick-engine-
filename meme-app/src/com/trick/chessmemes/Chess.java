package com.trick.chessmemes;

import java.util.Random;

/**
 * Full chess rules (castling, en passant, promotion, check, mate, stalemate) plus a small
 * alpha-beta engine for the bosses. Squares are 0..63, a1 = 0, h1 = 7, a8 = 56.
 * Pieces: positive = white, negative = black; |p| = P N B R Q K.
 *
 * Move encoding: from | to << 6 | promoType << 12 | flag << 16 (flag 1 = en passant,
 * 2 = castle, 4 = double pawn push).
 */
public final class Chess {
    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    public static final int WHITE = 1, BLACK = -1;
    static final int F_EP = 1, F_CASTLE = 2, F_DOUBLE = 4;
    static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};

    public final int[] b = new int[64];
    public int side = WHITE;
    public int castle; // 1 = white O-O, 2 = white O-O-O, 4 = black O-O, 8 = black O-O-O
    public int ep = -1;
    public int ply;

    private static final int MAXU = 1024;
    private final int[] uMove = new int[MAXU], uCap = new int[MAXU], uCastle = new int[MAXU], uEp = new int[MAXU];
    private int usp;

    private static final int[] CASTLE_MASK = new int[64];
    private static final int[][] KN = new int[64][], KG = new int[64][];
    private static final int[][] DIAG = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[][] ORTH = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    static {
        for (int i = 0; i < 64; i++) CASTLE_MASK[i] = 15;
        CASTLE_MASK[0] = 15 & ~2;
        CASTLE_MASK[4] = 15 & ~3;
        CASTLE_MASK[7] = 15 & ~1;
        CASTLE_MASK[56] = 15 & ~8;
        CASTLE_MASK[60] = 15 & ~12;
        CASTLE_MASK[63] = 15 & ~4;
        int[][] kn = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
        int[][] kg = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
        for (int s = 0; s < 64; s++) {
            KN[s] = jumps(s, kn);
            KG[s] = jumps(s, kg);
        }
    }

    private static int[] jumps(int s, int[][] d) {
        int[] tmp = new int[8];
        int n = 0;
        int f = s & 7, r = s >> 3;
        for (int[] x : d) {
            int nf = f + x[0], nr = r + x[1];
            if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) tmp[n++] = nr * 8 + nf;
        }
        int[] out = new int[n];
        System.arraycopy(tmp, 0, out, 0, n);
        return out;
    }

    public static int sq(String s) {
        if (s == null || s.length() < 2) return -1;
        int f = s.charAt(0) - 'a', r = s.charAt(1) - '1';
        if (f < 0 || f > 7 || r < 0 || r > 7) return -1;
        return r * 8 + f;
    }

    public static int from(int m) { return m & 63; }
    public static int to(int m) { return (m >> 6) & 63; }
    public static int promo(int m) { return (m >> 12) & 7; }
    public static int flag(int m) { return m >> 16; }

    public void setStart() {
        java.util.Arrays.fill(b, 0);
        int[] back = {R, N, B, Q, K, B, N, R};
        for (int f = 0; f < 8; f++) {
            b[f] = back[f];
            b[8 + f] = P;
            b[48 + f] = -P;
            b[56 + f] = -back[f];
        }
        side = WHITE;
        castle = 15;
        ep = -1;
        ply = 0;
        usp = 0;
    }

    /** Board part of a FEN; 'A' is read as a black king (the avatar). */
    public void setPlacement(String fen) {
        java.util.Arrays.fill(b, 0);
        int r = 7, f = 0;
        for (int i = 0; i < fen.length(); i++) {
            char c = fen.charAt(i);
            if (c == ' ') break;
            if (c == '/') { r--; f = 0; continue; }
            if (c >= '1' && c <= '8') { f += c - '0'; continue; }
            int t;
            switch (Character.toLowerCase(c)) {
                case 'p': t = P; break;
                case 'n': t = N; break;
                case 'b': t = B; break;
                case 'r': t = R; break;
                case 'q': t = Q; break;
                case 'k': case 'a': t = K; break;
                default: t = 0;
            }
            if (r >= 0 && f < 8 && t != 0) b[r * 8 + f] = (Character.isUpperCase(c) && c != 'A') ? t : -t;
            f++;
        }
        side = WHITE;
        castle = 0;
        if (b[4] == K && b[7] == R) castle |= 1;
        if (b[4] == K && b[0] == R) castle |= 2;
        if (b[60] == -K && b[63] == -R) castle |= 4;
        if (b[60] == -K && b[56] == -R) castle |= 8;
        ep = -1;
        ply = 0;
        usp = 0;
    }

    public Chess copy() {
        Chess c = new Chess();
        System.arraycopy(b, 0, c.b, 0, 64);
        c.side = side;
        c.castle = castle;
        c.ep = ep;
        c.ply = ply;
        return c;
    }

    /** Laser / fire: delete a piece outside normal rules. */
    public void removePiece(int s) {
        b[s] = 0;
        castle &= CASTLE_MASK[s];
        if (s == ep) ep = -1;
        usp = 0; // history before an out-of-rules edit cannot be unmade
    }

    public int kingSq(int color) {
        int k = K * color;
        for (int s = 0; s < 64; s++) if (b[s] == k) return s;
        return -1;
    }

    public boolean attacked(int s, int by) {
        int f = s & 7, r = s >> 3;
        // pawns
        int pr = r - by; // white pawns attack from rank below
        if (pr >= 0 && pr < 8) {
            if (f > 0 && b[pr * 8 + f - 1] == P * by) return true;
            if (f < 7 && b[pr * 8 + f + 1] == P * by) return true;
        }
        for (int t : KN[s]) if (b[t] == N * by) return true;
        for (int t : KG[s]) if (b[t] == K * by) return true;
        for (int[] d : DIAG) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int p = b[nr * 8 + nf];
                if (p != 0) {
                    if (p == B * by || p == Q * by) return true;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        for (int[] d : ORTH) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int p = b[nr * 8 + nf];
                if (p != 0) {
                    if (p == R * by || p == Q * by) return true;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        return false;
    }

    public boolean inCheck(int color) {
        int k = kingSq(color);
        return k >= 0 && attacked(k, -color);
    }

    /** Pseudo-legal moves for the side to move. Returns count. */
    public int genPseudo(int[] out, boolean capturesOnly) {
        int n = 0;
        int s0 = side;
        for (int s = 0; s < 64; s++) {
            int p = b[s];
            if (p == 0 || (p > 0 ? 1 : -1) != s0) continue;
            int t = p * s0;
            int f = s & 7, r = s >> 3;
            switch (t) {
                case P: {
                    int dir = 8 * s0;
                    int startR = s0 == WHITE ? 1 : 6, lastR = s0 == WHITE ? 7 : 0;
                    int one = s + dir;
                    if (!capturesOnly && one >= 0 && one < 64 && b[one] == 0) {
                        if ((one >> 3) == lastR) out[n++] = s | one << 6 | Q << 12;
                        else {
                            out[n++] = s | one << 6;
                            int two = one + dir;
                            if (r == startR && b[two] == 0) out[n++] = s | two << 6 | F_DOUBLE << 16;
                        }
                    }
                    for (int df = -1; df <= 1; df += 2) {
                        int nf = f + df;
                        if (nf < 0 || nf > 7) continue;
                        int c = one + df;
                        if (c < 0 || c > 63) continue;
                        if (b[c] != 0 && (b[c] > 0 ? 1 : -1) == -s0) {
                            if ((c >> 3) == lastR) out[n++] = s | c << 6 | Q << 12;
                            else out[n++] = s | c << 6;
                        } else if (c == ep) {
                            out[n++] = s | c << 6 | F_EP << 16;
                        }
                    }
                    break;
                }
                case N:
                    for (int x : KN[s]) if (b[x] == 0 ? !capturesOnly : (b[x] > 0 ? 1 : -1) == -s0) out[n++] = s | x << 6;
                    break;
                case K:
                    for (int x : KG[s]) if (b[x] == 0 ? !capturesOnly : (b[x] > 0 ? 1 : -1) == -s0) out[n++] = s | x << 6;
                    if (!capturesOnly) n = genCastle(s, out, n);
                    break;
                default: {
                    if (t == B || t == Q) n = slide(s, DIAG, out, n, capturesOnly);
                    if (t == R || t == Q) n = slide(s, ORTH, out, n, capturesOnly);
                }
            }
        }
        return n;
    }

    private int slide(int s, int[][] dirs, int[] out, int n, boolean capturesOnly) {
        int f = s & 7, r = s >> 3;
        for (int[] d : dirs) {
            int nf = f + d[0], nr = r + d[1];
            while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
                int x = nr * 8 + nf;
                if (b[x] == 0) {
                    if (!capturesOnly) out[n++] = s | x << 6;
                } else {
                    if ((b[x] > 0 ? 1 : -1) == -side) out[n++] = s | x << 6;
                    break;
                }
                nf += d[0];
                nr += d[1];
            }
        }
        return n;
    }

    private int genCastle(int s, int[] out, int n) {
        if (side == WHITE && s == 4) {
            if ((castle & 1) != 0 && b[7] == R && b[5] == 0 && b[6] == 0
                    && !attacked(4, BLACK) && !attacked(5, BLACK) && !attacked(6, BLACK))
                out[n++] = 4 | 6 << 6 | F_CASTLE << 16;
            if ((castle & 2) != 0 && b[0] == R && b[1] == 0 && b[2] == 0 && b[3] == 0
                    && !attacked(4, BLACK) && !attacked(3, BLACK) && !attacked(2, BLACK))
                out[n++] = 4 | 2 << 6 | F_CASTLE << 16;
        } else if (side == BLACK && s == 60) {
            if ((castle & 4) != 0 && b[63] == -R && b[61] == 0 && b[62] == 0
                    && !attacked(60, WHITE) && !attacked(61, WHITE) && !attacked(62, WHITE))
                out[n++] = 60 | 62 << 6 | F_CASTLE << 16;
            if ((castle & 8) != 0 && b[56] == -R && b[57] == 0 && b[58] == 0 && b[59] == 0
                    && !attacked(60, WHITE) && !attacked(59, WHITE) && !attacked(58, WHITE))
                out[n++] = 60 | 58 << 6 | F_CASTLE << 16;
        }
        return n;
    }

    public void make(int m) {
        int f = from(m), t = to(m), pr = promo(m), fl = flag(m);
        int pc = b[f];
        int cap = b[t];
        if (fl == F_EP) {
            int cs = t - 8 * side;
            cap = b[cs];
            b[cs] = 0;
        }
        if (usp >= MAXU) usp = 0;
        uMove[usp] = m;
        uCap[usp] = cap;
        uCastle[usp] = castle;
        uEp[usp] = ep;
        usp++;
        b[t] = pr != 0 ? pr * side : pc;
        b[f] = 0;
        if (fl == F_CASTLE) {
            if (t == f + 2) { b[f + 1] = b[f + 3]; b[f + 3] = 0; }
            else { b[f - 1] = b[f - 4]; b[f - 4] = 0; }
        }
        ep = fl == F_DOUBLE ? (f + t) / 2 : -1;
        castle &= CASTLE_MASK[f] & CASTLE_MASK[t];
        side = -side;
        ply++;
    }

    public void unmake() {
        usp--;
        int m = uMove[usp];
        int f = from(m), t = to(m), pr = promo(m), fl = flag(m);
        side = -side;
        ply--;
        b[f] = pr != 0 ? P * side : b[t];
        if (fl == F_EP) {
            b[t] = 0;
            b[t - 8 * side] = uCap[usp];
        } else {
            b[t] = uCap[usp];
        }
        if (fl == F_CASTLE) {
            if (t == f + 2) { b[f + 3] = b[f + 1]; b[f + 1] = 0; }
            else { b[f - 4] = b[f - 1]; b[f - 1] = 0; }
        }
        castle = uCastle[usp];
        ep = uEp[usp];
    }

    /** Legal moves for side to move. */
    public int legal(int[] out) {
        int[] tmp = new int[256];
        int n = genPseudo(tmp, false), k = 0;
        int me = side;
        for (int i = 0; i < n; i++) {
            make(tmp[i]);
            if (!inCheck(me)) out[k++] = tmp[i];
            unmake();
        }
        return k;
    }

    /** Squares of `by` pieces that attack square sq (sq must hold an enemy piece of `by`). */
    public int attackers(int sq, int by, int[] out) {
        int saveSide = side, saveEp = ep;
        side = by;
        ep = -1;
        int[] tmp = new int[256];
        int n = genPseudo(tmp, true), k = 0;
        for (int i = 0; i < n; i++) {
            if (to(tmp[i]) != sq) continue;
            int f = from(tmp[i]);
            boolean dup = false;
            for (int j = 0; j < k; j++) if (out[j] == f) dup = true;
            if (!dup) out[k++] = f;
        }
        side = saveSide;
        ep = saveEp;
        return k;
    }

    public int material(int color) {
        int s = 0;
        for (int p : b) if (p != 0 && (p > 0 ? 1 : -1) == color) s += VALUE[Math.abs(p)];
        return s;
    }

    public boolean insufficient() {
        int minor = 0;
        for (int p : b) {
            int t = Math.abs(p);
            if (t == P || t == R || t == Q) return false;
            if (t == N || t == B) minor++;
        }
        return minor <= 1;
    }

    // ------------------------------------------------------------------ engine

    private static final int MATE = 100000;
    private static final int[] PST_P = {
            0, 0, 0, 0, 0, 0, 0, 0,
            5, 10, 10, -20, -20, 10, 10, 5,
            5, -5, -10, 0, 0, -10, -5, 5,
            0, 0, 0, 20, 20, 0, 0, 0,
            5, 5, 10, 25, 25, 10, 5, 5,
            10, 10, 20, 30, 30, 20, 10, 10,
            50, 50, 50, 50, 50, 50, 50, 50,
            0, 0, 0, 0, 0, 0, 0, 0};
    private static final int[] PST_N = {
            -50, -40, -30, -30, -30, -30, -40, -50,
            -40, -20, 0, 5, 5, 0, -20, -40,
            -30, 5, 10, 15, 15, 10, 5, -30,
            -30, 0, 15, 20, 20, 15, 0, -30,
            -30, 5, 15, 20, 20, 15, 5, -30,
            -30, 0, 10, 15, 15, 10, 0, -30,
            -40, -20, 0, 0, 0, 0, -20, -40,
            -50, -40, -30, -30, -30, -30, -40, -50};
    private static final int[] PST_K = {
            20, 30, 10, 0, 0, 10, 30, 20,
            20, 20, 0, 0, 0, 0, 20, 20,
            -10, -20, -20, -20, -20, -20, -20, -10,
            -20, -30, -30, -40, -40, -30, -30, -20,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30,
            -30, -40, -40, -50, -50, -40, -40, -30};

    private int evalWhite() {
        int sc = 0;
        for (int s = 0; s < 64; s++) {
            int p = b[s];
            if (p == 0) continue;
            int t = Math.abs(p);
            int rs = p > 0 ? s : (s ^ 56); // mirror for black
            int v = VALUE[t];
            if (t == P) v += PST_P[rs];
            else if (t == N || t == B) v += PST_N[rs] / (t == B ? 2 : 1);
            else if (t == K) v += PST_K[rs];
            sc += p > 0 ? v : -v;
        }
        return sc;
    }

    private int eval() { return evalWhite() * side; }

    private final int[][] mbuf = new int[16][256];
    private final int[][] obuf = new int[16][256];
    private int nodes;
    private static final int NODE_LIMIT = 400000;

    private int order(int ply, int n) {
        int[] m = mbuf[ply], o = obuf[ply];
        for (int i = 0; i < n; i++) {
            int t = to(m[i]);
            int cap = Math.abs(b[t]);
            int att = Math.abs(b[from(m[i])]);
            o[i] = (cap != 0 ? 10 * VALUE[cap] - att : 0) + (promo(m[i]) != 0 ? 800 : 0);
        }
        // insertion sort, descending
        for (int i = 1; i < n; i++) {
            int mv = m[i], ov = o[i], j = i - 1;
            while (j >= 0 && o[j] < ov) { m[j + 1] = m[j]; o[j + 1] = o[j]; j--; }
            m[j + 1] = mv;
            o[j + 1] = ov;
        }
        return n;
    }

    private int quiesce(int alpha, int beta, int ply) {
        nodes++;
        int stand = eval();
        if (stand >= beta) return beta;
        if (stand > alpha) alpha = stand;
        if (ply >= 15 || nodes > NODE_LIMIT) return alpha;
        int n = order(ply, genPseudo(mbuf[ply], true));
        int me = side;
        for (int i = 0; i < n; i++) {
            int m = mbuf[ply][i];
            if (Math.abs(b[to(m)]) == K) return MATE; // king capturable: previous move was illegal
            make(m);
            if (inCheck(me)) { unmake(); continue; }
            int sc = -quiesce(-beta, -alpha, ply + 1);
            unmake();
            if (sc >= beta) return beta;
            if (sc > alpha) alpha = sc;
        }
        return alpha;
    }

    private int search(int depth, int alpha, int beta, int ply) {
        if (depth <= 0) return quiesce(alpha, beta, ply);
        nodes++;
        int n = order(ply, genPseudo(mbuf[ply], false));
        int me = side, legalCount = 0;
        for (int i = 0; i < n; i++) {
            int m = mbuf[ply][i];
            make(m);
            if (inCheck(me)) { unmake(); continue; }
            legalCount++;
            int sc = -search(depth - 1, -beta, -alpha, ply + 1);
            unmake();
            if (sc >= beta) return beta;
            if (sc > alpha) alpha = sc;
        }
        if (legalCount == 0) return inCheck(me) ? -MATE + ply : 0;
        return alpha;
    }

    /** Best move for side to move, or 0 if none. Ties within `slack` centipawns are randomized. */
    public int think(int depth, Random rnd, int slack) {
        int[] moves = new int[256];
        int n = legal(moves);
        if (n == 0) return 0;
        nodes = 0;
        int[] scores = new int[n];
        int best = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            make(moves[i]);
            scores[i] = -search(depth - 1, -MATE - 1, MATE + 1, 1);
            unmake();
            if (scores[i] > best) best = scores[i];
        }
        int cnt = 0;
        for (int i = 0; i < n; i++) if (scores[i] >= best - slack) cnt++;
        int pick = rnd.nextInt(cnt);
        for (int i = 0; i < n; i++) if (scores[i] >= best - slack && pick-- == 0) return moves[i];
        return moves[0];
    }
}
