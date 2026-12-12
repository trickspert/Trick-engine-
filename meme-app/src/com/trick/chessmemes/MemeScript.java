package com.trick.chessmemes;

import android.content.Context;
import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A scripted laser meme. JSON format (see meme-app/README.md):
 * <pre>
 * { "title": "...", "theme": "brown|blue|green", "setup": "4A3/8/8/8/8/8/PPPPPPPP/RNBQKBNR",
 *   "laserColor": "#FF2020", "stepMs": 1500, "loop": true,
 *   "steps": [ {"move": "e2e4", "zap": ["e4"]}, {"zap": ["a2", "b2"]} ] }
 * </pre>
 * 'A' in setup is the avatar king (the face). No text is ever drawn on the board.
 */
public final class MemeScript {
    public String title = "Meme";
    public int theme;
    public String setup = "4A3/8/8/8/8/8/PPPPPPPP/RNBQKBNR";
    public int laserColor = 0xFFFF2020;
    public int stepMs = 1500;
    public boolean loop = true;
    public final List<int[]> moves = new ArrayList<>(); // per step: {from, to} or null
    public final List<int[]> zaps = new ArrayList<>();  // per step: squares
    public String file; // where it came from (asset path or file path)

    public static MemeScript parse(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        MemeScript m = new MemeScript();
        m.title = o.optString("title", "Meme");
        String th = o.optString("theme", "brown");
        m.theme = "blue".equals(th) ? 1 : "green".equals(th) ? 2 : 0;
        m.setup = o.optString("setup", m.setup);
        try {
            m.laserColor = Color.parseColor(o.optString("laserColor", "#FF2020"));
        } catch (IllegalArgumentException e) {
            m.laserColor = 0xFFFF2020;
        }
        m.stepMs = Math.max(300, Math.min(6000, o.optInt("stepMs", 1500)));
        m.loop = o.optBoolean("loop", true);
        JSONArray steps = o.optJSONArray("steps");
        if (steps == null) throw new JSONException("missing steps");
        for (int i = 0; i < steps.length(); i++) {
            JSONObject s = steps.getJSONObject(i);
            String mv = s.optString("move", "");
            int[] move = null;
            if (mv.length() >= 4) {
                int f = Chess.sq(mv.substring(0, 2)), t = Chess.sq(mv.substring(2, 4));
                if (f >= 0 && t >= 0) move = new int[]{f, t};
            }
            JSONArray z = s.optJSONArray("zap");
            int[] zs = new int[z == null ? 0 : z.length()];
            int n = 0;
            for (int k = 0; k < zs.length; k++) {
                int q = Chess.sq(z.getString(k));
                if (q >= 0) zs[n++] = q;
            }
            int[] zz = new int[n];
            System.arraycopy(zs, 0, zz, 0, n);
            m.moves.add(move);
            m.zaps.add(zz);
        }
        return m;
    }

    /** "My meme" from the Meme Maker: white plays random legal moves, the face zaps them all. */
    public static MemeScript random(long seed, int laserColor, int theme, float speed) {
        MemeScript m = new MemeScript();
        m.title = "My Meme";
        m.laserColor = laserColor;
        m.theme = theme;
        m.stepMs = (int) (1500 / Math.max(0.3f, speed));
        Chess c = new Chess();
        c.setPlacement(m.setup);
        Random r = new Random(seed);
        int[] buf = new int[256];
        for (int guard = 0; guard < 40; guard++) {
            c.side = Chess.WHITE;
            c.ep = -1;
            int n = c.legal(buf);
            int[] move = null;
            if (n > 0) {
                int mv = buf[r.nextInt(n)];
                int f = Chess.from(mv), t = Chess.to(mv);
                if (Math.abs(c.b[t]) == Chess.K) n = 0;
                else {
                    move = new int[]{f, t};
                    c.make(mv);
                }
            }
            // pick something white to zap; the king goes last
            List<Integer> cand = new ArrayList<>();
            int wk = -1;
            for (int s = 0; s < 64; s++) {
                if (c.b[s] > 0 && c.b[s] != Chess.K) cand.add(s);
                if (c.b[s] == Chess.K) wk = s;
            }
            int target;
            if (cand.isEmpty()) target = wk;
            else if (move != null && c.b[move[1]] > 0 && c.b[move[1]] != Chess.K && r.nextFloat() < 0.6f) target = move[1];
            else target = cand.get(r.nextInt(cand.size()));
            if (target < 0) break;
            m.moves.add(move);
            m.zaps.add(new int[]{target});
            c.removePiece(target);
            if (target == wk) break;
        }
        return m;
    }

    // ------------------------------------------------------------------ storage

    public static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > 512 * 1024) throw new IOException("file too big");
        }
        in.close();
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    public static File importedDir(Context c) {
        File d = new File(c.getFilesDir(), "memes");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Built-in memes (assets/memes/*.json) followed by imported ones. */
    public static List<MemeScript> all(Context c) {
        List<MemeScript> out = new ArrayList<>();
        try {
            String[] names = c.getAssets().list("memes");
            if (names != null) {
                java.util.Arrays.sort(names);
                for (String n : names) {
                    if (!n.endsWith(".json")) continue;
                    try {
                        MemeScript m = parse(readAll(c.getAssets().open("memes/" + n)));
                        m.file = "asset:memes/" + n;
                        out.add(m);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (IOException ignored) {
        }
        File[] files = importedDir(c).listFiles();
        if (files != null) {
            java.util.Arrays.sort(files);
            for (File f : files) {
                try {
                    MemeScript m = parse(readAll(new FileInputStream(f)));
                    m.file = f.getAbsolutePath();
                    out.add(m);
                } catch (Exception ignored) {
                }
            }
        }
        return out;
    }

    public static MemeScript load(Context c, String file) throws Exception {
        MemeScript m;
        if (file.startsWith("asset:")) m = parse(readAll(c.getAssets().open(file.substring(6))));
        else m = parse(readAll(new FileInputStream(file)));
        m.file = file;
        return m;
    }

    /** Validate then store an imported script. Returns its title. */
    public static String importJson(Context c, String json) throws Exception {
        MemeScript m = parse(json);
        if (m.moves.isEmpty()) throw new JSONException("no steps");
        File f = new File(importedDir(c), "imported_" + System.currentTimeMillis() + ".json");
        FileOutputStream fo = new FileOutputStream(f);
        fo.write(json.getBytes(StandardCharsets.UTF_8));
        fo.close();
        return m.title;
    }
}
