"""Move-matching evaluation on held-out games (the metric Maia reports).

    python -m trick_engine.evaluate --weights weights/trick.pt --data data/processed/val

Reports top-1 / top-3 agreement with the human move, per mover rating bucket and
per player style, and how much the style conditioning helps: the same positions
are scored once with the true player's style and once with "Generic".
"""
from __future__ import annotations

import argparse
import json
from collections import defaultdict
from pathlib import Path

import numpy as np
import torch

from .conditioning import GENERIC_STYLE, bucket_label
from .data import PositionArrays
from .model import load_model


@torch.no_grad()
def run(weights: Path, data: Path, max_positions: int, batch_size: int, min_ply: int) -> dict:
    model, ckpt = load_model(weights)
    arrays = PositionArrays(data)
    ply = np.asarray(arrays.ply)
    candidates = np.nonzero(ply >= min_ply)[0]
    idx_all = np.sort(np.random.default_rng(0).permutation(candidates)[:max_positions])
    acc = defaultdict(lambda: np.zeros(3))  # hits top1, hits top3, count
    for start in range(0, len(idx_all), batch_size):
        b = arrays.batch(idx_all[start : start + batch_size])
        policy, _ = model(b["planes"], b["elo_self"], b["elo_opp"], b["style"])
        top3 = policy.topk(3, dim=1).indices
        hit1 = (top3[:, 0] == b["move"]).numpy()
        hit3 = (top3 == b["move"][:, None]).any(dim=1).numpy()
        styled = b["style"] != GENERIC_STYLE
        generic_hit1 = hit1.copy()
        if styled.any():
            sub = {k: v[styled] for k, v in b.items()}
            gp, _ = model(sub["planes"], sub["elo_self"], sub["elo_opp"], torch.zeros_like(sub["style"]))
            generic_hit1[styled.numpy()] = (gp.argmax(1) == sub["move"]).numpy()
        for i in range(len(hit1)):
            for key in ("all", f"elo {bucket_label(int(b['elo_self'][i]))}",
                        f"style {model.cfg.style_names[int(b['style'][i])]}"):
                acc[key] += (hit1[i], hit3[i], 1)
            if styled[i]:
                acc["styled: with style"] += (hit1[i], hit3[i], 1)
                acc["styled: as Generic"] += (generic_hit1[i], 0, 1)
    return {
        "weights": str(weights),
        "step": ckpt.get("step"),
        "positions": int(len(idx_all)),
        "results": {k: {"top1": v[0] / v[2], "top3": v[1] / v[2], "n": int(v[2])} for k, v in sorted(acc.items())},
    }


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--weights", type=Path, default=Path("weights/trick.pt"))
    ap.add_argument("--data", type=Path, default=Path("data/processed/val"))
    ap.add_argument("--positions", type=int, default=100000)
    ap.add_argument("--batch-size", type=int, default=1024)
    ap.add_argument("--min-ply", type=int, default=0, help="ignore opening plies below this")
    ap.add_argument("--json", type=Path, help="also write results here")
    args = ap.parse_args(argv)
    report = run(args.weights, args.data, args.positions, args.batch_size, args.min_ply)
    print(f"{report['weights']} (step {report['step']}), {report['positions']} positions")
    print(f"{'group':32s} {'top1':>7s} {'top3':>7s} {'n':>8s}")
    for k, r in report["results"].items():
        top3 = f"{r['top3'] * 100:6.1f}%" if not k.endswith("as Generic") else "      -"
        print(f"{k:32s} {r['top1'] * 100:6.1f}% {top3} {r['n']:8d}")
    if args.json:
        args.json.write_text(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
