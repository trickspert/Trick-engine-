"""Convert PGN files into compact training arrays.

    python -m trick_engine.preprocess --pgn-dir data/raw --out data/processed

Output (one directory per split, each array has N rows):
    boards.npy  uint8  (N, HISTORY, 32)  packed oriented boards, newest first
    aux.npy     uint8  (N, 4)            castling bits, ep file, side, halfmove clock
    move.npy    uint16 (N,)              policy index of the move actually played
    wdl.npy     uint8  (N,)              game result for the mover: 0 loss, 1 draw, 2 win
    elo.npy     uint16 (N, 2)            mover Elo, opponent Elo (0 = unknown)
    style.npy   uint8  (N,)              mover style id (0 = generic, see meta.json)
    ply.npy     uint16 (N,)              half-move number in the game
plus meta.json with style names and counts.

Games appearing in several files (e.g. Carlsen-Caruana in both players' files)
are deduplicated. The train/val split is by game, so no game leaks across it.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import tempfile
import time
from collections import Counter, deque
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import chess
import chess.pgn
import numpy as np

from .conditioning import name_key, parse_elo
from .encoding import HISTORY, PACKED_BYTES, absolute_codes, aux_features, move_to_index, orient, pack, stack_history

RESULT_WHITE_WDL = {"1-0": 2, "0-1": 0, "1/2-1/2": 1}
_TAG_RX = re.compile(r'^\[(White|Black) "(.*)"\]\s*$')
ARRAYS = ("boards", "aux", "move", "wdl", "elo", "style", "ply")


def find_pgns(root: Path) -> list[Path]:
    if root.is_file():
        return [root]
    return sorted(p for p in root.rglob("*") if p.suffix.lower() == ".pgn" and p.is_file())


def scan_styles(files: list[Path], min_share: float) -> tuple[dict[str, int], list[str]]:
    """A file whose dominant player appears in >= min_share of its games becomes a style."""
    names = ["Generic"]
    key_to_id: dict[str, int] = {}
    for path in files:
        counts: Counter[str] = Counter()
        games = 0
        with open(path, encoding="utf-8", errors="replace") as fh:
            for line in fh:
                if line.startswith("[Event "):
                    games += 1
                    continue
                m = _TAG_RX.match(line)
                if m:
                    key = name_key(m.group(2))
                    if key:
                        counts[key] += 1
        if not games or not counts:
            continue
        key, count = counts.most_common(1)[0]
        if count / games >= min_share and key not in key_to_id and len(names) < 255:
            key_to_id[key] = len(names)
            names.append(path.stem)
    return key_to_id, names


def game_key(game: chess.pgn.Game, moves: list[chess.Move]) -> int:
    h = game.headers
    text = "|".join([h.get("Date", ""), h.get("Result", ""), " ".join(m.uci() for m in moves)])
    return int.from_bytes(hashlib.blake2b(text.encode(), digest_size=8).digest(), "little")


def process_file(args: tuple[str, str, dict[str, int], int]) -> dict:
    path, tmp_path, key_to_id, min_ply = args
    cols: dict[str, list] = {k: [] for k in ARRAYS}
    keys: list[int] = []
    offsets = [0]
    stats = Counter()
    with open(path, encoding="utf-8", errors="replace") as fh:
        while True:
            pos = fh.tell()
            try:
                game = chess.pgn.read_game(fh)
            except Exception:  # malformed game: skip it, but never loop in place
                stats["parse_error"] += 1
                if fh.tell() == pos:
                    break
                continue
            if game is None:
                break
            h = game.headers
            if game.errors:
                stats["illegal"] += 1
                continue
            if h.get("Variant", "Standard").lower() not in ("standard", "chess", "from position", ""):
                stats["variant"] += 1
                continue
            white_wdl = RESULT_WHITE_WDL.get(h.get("Result", "*"))
            if white_wdl is None:
                stats["no_result"] += 1
                continue
            board = game.board()
            moves = list(game.mainline_moves())
            if len(moves) < min_ply:
                stats["short"] += 1
                continue
            elos = {chess.WHITE: parse_elo(h.get("WhiteElo")), chess.BLACK: parse_elo(h.get("BlackElo"))}
            styles = {
                chess.WHITE: key_to_id.get(name_key(h.get("White")) or "", 0),
                chess.BLACK: key_to_id.get(name_key(h.get("Black")) or "", 0),
            }
            g: dict[str, list] = {k: [] for k in ARRAYS}
            history: deque[np.ndarray] = deque(maxlen=HISTORY)
            history.appendleft(absolute_codes(board))
            ok = True
            for ply, move in enumerate(moves):
                turn = board.turn
                idx = move_to_index(move, turn)
                if idx < 0:
                    ok = False
                    break
                g["boards"].append(pack(orient(stack_history(history), turn)))
                g["aux"].append(aux_features(board))
                g["move"].append(idx)
                g["wdl"].append(white_wdl if turn == chess.WHITE else 2 - white_wdl)
                g["elo"].append((elos[turn], elos[not turn]))
                g["style"].append(styles[turn])
                g["ply"].append(min(ply, 65535))
                board.push(move)
                history.appendleft(absolute_codes(board))
            if not ok:
                stats["unencodable"] += 1
                continue
            for k in ARRAYS:
                cols[k].extend(g[k])
            keys.append(game_key(game, moves))
            offsets.append(offsets[-1] + len(moves))
            stats["games"] += 1
    n = offsets[-1]
    np.savez(
        tmp_path,
        boards=np.array(cols["boards"], dtype=np.uint8).reshape(n, HISTORY, PACKED_BYTES),
        aux=np.array(cols["aux"], dtype=np.uint8).reshape(n, 4),
        move=np.array(cols["move"], dtype=np.uint16),
        wdl=np.array(cols["wdl"], dtype=np.uint8),
        elo=np.array(cols["elo"], dtype=np.uint16).reshape(n, 2),
        style=np.array(cols["style"], dtype=np.uint8),
        ply=np.array(cols["ply"], dtype=np.uint16),
        keys=np.array(keys, dtype=np.uint64),
        offsets=np.array(offsets, dtype=np.int64),
    )
    return {"path": path, "tmp": tmp_path, "samples": n, "stats": dict(stats)}


def _open_split(out_dir: Path, n: int) -> dict[str, np.ndarray]:
    out_dir.mkdir(parents=True, exist_ok=True)
    shapes = {
        "boards": ((n, HISTORY, PACKED_BYTES), np.uint8),
        "aux": ((n, 4), np.uint8),
        "move": ((n,), np.uint16),
        "wdl": ((n,), np.uint8),
        "elo": ((n, 2), np.uint16),
        "style": ((n,), np.uint8),
        "ply": ((n,), np.uint16),
    }
    return {
        k: np.lib.format.open_memmap(out_dir / f"{k}.npy", mode="w+", dtype=dt, shape=shape)
        for k, (shape, dt) in shapes.items()
    }


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--pgn-dir", type=Path, required=True, help="PGN file or directory (searched recursively)")
    ap.add_argument("--out", type=Path, default=Path("data/processed"))
    ap.add_argument("--val-frac", type=float, default=0.02)
    ap.add_argument("--workers", type=int, default=os.cpu_count() or 1)
    ap.add_argument("--min-ply", type=int, default=10, help="skip games shorter than this many plies")
    ap.add_argument("--min-elo", type=int, default=0,
                    help="keep only moves by players rated >= this or by a style player (0 = keep all)")
    ap.add_argument("--style-share", type=float, default=0.5,
                    help="a file becomes a style when one player appears in this share of its games")
    ap.add_argument("--no-styles", action="store_true", help="do not create per-player styles")
    args = ap.parse_args(argv)

    files = find_pgns(args.pgn_dir)
    if not files:
        print(f"no .pgn files under {args.pgn_dir}", file=sys.stderr)
        return 1
    t0 = time.time()
    key_to_id, style_names = ({}, ["Generic"]) if args.no_styles else scan_styles(files, args.style_share)
    print(f"{len(files)} PGN files, {len(style_names) - 1} player styles: {', '.join(style_names[1:])}")

    args.out.mkdir(parents=True, exist_ok=True)
    tmp_dir = Path(tempfile.mkdtemp(prefix="tmp_", dir=args.out))
    jobs = [(str(p), str(tmp_dir / f"{i:05d}.npz"), key_to_id, args.min_ply) for i, p in enumerate(files)]
    results = []
    totals: Counter = Counter()
    with ProcessPoolExecutor(max_workers=max(1, args.workers)) as pool:
        for res in pool.map(process_file, jobs):
            results.append(res)
            totals.update(res["stats"])
            print(f"  {Path(res['path']).name}: {res['stats'].get('games', 0)} games, {res['samples']} positions")

    # Pass 1: dedupe games, assign splits, count rows.
    seen: set[int] = set()
    val_cut = int(args.val_frac * 10_000)
    plans = []
    counts = {"train": 0, "val": 0}
    dupes = 0
    for res in results:
        with np.load(res["tmp"]) as z:
            keys, offsets = z["keys"], z["offsets"]
            elo, style = z["elo"], z["style"]
        keep = np.zeros(offsets[-1], dtype=bool)
        split = np.zeros(offsets[-1], dtype=bool)  # True = val
        for gi, key in enumerate(keys.tolist()):
            if key in seen:
                dupes += 1
                continue
            seen.add(key)
            a, b = offsets[gi], offsets[gi + 1]
            keep[a:b] = True
            split[a:b] = (key % 10_000) < val_cut
        if args.min_elo > 0:
            keep &= (elo[:, 0] >= args.min_elo) | (style > 0)
        counts["val"] += int((keep & split).sum())
        counts["train"] += int((keep & ~split).sum())
        plans.append((res["tmp"], keep, split))

    # Pass 2: copy rows into the final memory-mapped arrays.
    outs = {s: _open_split(args.out / s, counts[s]) for s in ("train", "val")}
    cursor = {"train": 0, "val": 0}
    for tmp, keep, split in plans:
        with np.load(tmp) as z:
            data = {k: z[k] for k in ARRAYS}
        for name, mask in (("train", keep & ~split), ("val", keep & split)):
            m = int(mask.sum())
            if not m:
                continue
            c = cursor[name]
            for k in ARRAYS:
                outs[name][k][c : c + m] = data[k][mask]
            cursor[name] += m
        os.remove(tmp)
    for split_arrays in outs.values():
        for arr in split_arrays.values():
            arr.flush()
    tmp_dir.rmdir()

    style_counts = np.zeros(len(style_names), dtype=np.int64)
    if counts["train"]:
        style_counts = np.bincount(np.load(args.out / "train" / "style.npy", mmap_mode="r"), minlength=len(style_names))
    meta = {
        "history": HISTORY,
        "style_names": style_names,
        "style_train_positions": {n: int(c) for n, c in zip(style_names, style_counts)},
        "train_positions": counts["train"],
        "val_positions": counts["val"],
        "unique_games": len(seen),
        "duplicate_games": dupes,
        "skipped": {k: v for k, v in totals.items() if k != "games"},
        "min_elo": args.min_elo,
        "sources": [str(p) for p in files],
    }
    (args.out / "meta.json").write_text(json.dumps(meta, indent=2))
    print(
        f"done in {time.time() - t0:.0f}s: {len(seen)} unique games ({dupes} duplicates dropped), "
        f"{counts['train']} train / {counts['val']} val positions -> {args.out}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
