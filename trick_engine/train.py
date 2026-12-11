"""Train the human-move prediction network.

    python -m trick_engine.train --data data/processed --out runs/gm --steps 50000

The policy head learns to predict the move the human actually played (the Maia
objective: imitate, not maximise strength); the value head learns the game
result. Conditioning dropout trains the "Generic" style and "unknown" rating
paths so every combination works at inference.
"""
from __future__ import annotations

import argparse
import json
import math
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn.functional as F

from .conditioning import GENERIC_STYLE
from .data import PositionArrays, make_loader
from .model import ModelConfig, TrickNet, save_checkpoint


def lr_at(step: int, total: int, base: float, warmup: int) -> float:
    if step < warmup:
        return base * (step + 1) / warmup
    progress = min(1.0, (step - warmup) / max(1, total - warmup))
    return base * (0.02 + 0.98 * 0.5 * (1 + math.cos(math.pi * progress)))


def drop_conditioning(batch: dict, p_style: float, p_elo: float, gen: torch.Generator) -> None:
    n = batch["style"].shape[0]
    if p_style > 0:
        mask = torch.rand(n, generator=gen) < p_style
        batch["style"] = torch.where(mask, torch.full_like(batch["style"], GENERIC_STYLE), batch["style"])
    if p_elo > 0:
        for key in ("elo_self", "elo_opp"):
            mask = torch.rand(n, generator=gen) < p_elo
            batch[key] = torch.where(mask, torch.zeros_like(batch[key]), batch[key])


@torch.no_grad()
def evaluate(model: TrickNet, arrays: PositionArrays, batch_size: int, max_positions: int, device: str) -> dict:
    model.eval()
    n = min(len(arrays), max_positions)
    idx_all = np.random.default_rng(1234).permutation(len(arrays))[:n]
    tot = {"policy_loss": 0.0, "value_loss": 0.0, "top1": 0.0, "top3": 0.0, "value_acc": 0.0}
    seen = 0
    for start in range(0, n, batch_size):
        b = arrays.batch(idx_all[start : start + batch_size])
        b = {k: v.to(device) for k, v in b.items()}
        policy, value = model(b["planes"], b["elo_self"], b["elo_opp"], b["style"])
        m = b["move"].shape[0]
        tot["policy_loss"] += F.cross_entropy(policy, b["move"], reduction="sum").item()
        tot["value_loss"] += F.cross_entropy(value, b["wdl"], reduction="sum").item()
        top3 = policy.topk(3, dim=1).indices
        tot["top1"] += (top3[:, 0] == b["move"]).sum().item()
        tot["top3"] += (top3 == b["move"][:, None]).any(dim=1).sum().item()
        tot["value_acc"] += (value.argmax(1) == b["wdl"]).sum().item()
        seen += m
    model.train()
    return {k: v / max(1, seen) for k, v in tot.items()}


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--data", type=Path, default=Path("data/processed"))
    ap.add_argument("--out", type=Path, default=Path("runs/gm"))
    ap.add_argument("--blocks", type=int, default=6)
    ap.add_argument("--channels", type=int, default=64)
    ap.add_argument("--cond-dim", type=int, default=64)
    ap.add_argument("--batch-size", type=int, default=512)
    ap.add_argument("--steps", type=int, default=20000)
    ap.add_argument("--lr", type=float, default=2e-3)
    ap.add_argument("--weight-decay", type=float, default=1e-4)
    ap.add_argument("--warmup", type=int, default=500)
    ap.add_argument("--value-weight", type=float, default=0.5)
    ap.add_argument("--style-dropout", type=float, default=0.3)
    ap.add_argument("--elo-dropout", type=float, default=0.1)
    ap.add_argument("--eval-every", type=int, default=1000)
    ap.add_argument("--eval-positions", type=int, default=50000)
    ap.add_argument("--workers", type=int, default=2, help="data loader processes")
    ap.add_argument("--threads", type=int, default=0, help="torch CPU threads (0 = default)")
    ap.add_argument("--device", default="cuda" if torch.cuda.is_available() else "cpu")
    ap.add_argument("--resume", type=Path, help="checkpoint to continue from")
    ap.add_argument("--seed", type=int, default=0)
    args = ap.parse_args(argv)

    if args.threads:
        torch.set_num_threads(args.threads)
    torch.manual_seed(args.seed)
    meta = json.loads((args.data / "meta.json").read_text())
    style_names = meta["style_names"]
    args.out.mkdir(parents=True, exist_ok=True)

    start_step = 0
    if args.resume:
        ckpt = torch.load(args.resume, map_location=args.device, weights_only=True)
        cfg = ModelConfig(**ckpt["config"])
        model = TrickNet(cfg).to(args.device)
        model.load_state_dict(ckpt["state_dict"])
        start_step = int(ckpt.get("step", 0))
    else:
        cfg = ModelConfig(blocks=args.blocks, channels=args.channels, cond_dim=args.cond_dim,
                          num_styles=len(style_names), style_names=style_names)
        model = TrickNet(cfg).to(args.device)
    params = sum(p.numel() for p in model.parameters())
    print(f"model {cfg.blocks}x{cfg.channels}, {params / 1e6:.2f}M params, {len(style_names)} styles, "
          f"train {meta['train_positions']} / val {meta['val_positions']} positions, device {args.device}")

    decay = [p for n, p in model.named_parameters() if p.ndim > 1 and "cond." not in n]
    no_decay = [p for n, p in model.named_parameters() if not (p.ndim > 1 and "cond." not in n)]
    opt = torch.optim.AdamW([{"params": decay, "weight_decay": args.weight_decay},
                             {"params": no_decay, "weight_decay": 0.0}], lr=args.lr)
    if args.resume and "optimizer" in ckpt:
        opt.load_state_dict(ckpt["optimizer"])

    loader = make_loader(args.data / "train", args.batch_size, seed=args.seed + start_step, workers=args.workers)
    val = PositionArrays(args.data / "val")
    gen = torch.Generator().manual_seed(args.seed)
    log = open(args.out / "train_log.jsonl", "a")
    best = -1.0
    best_path = args.out / "best.pt"
    if best_path.exists():
        best = float(torch.load(best_path, map_location="cpu", weights_only=True).get("val", {}).get("top1", -1.0))

    model.train()
    t0, run_loss, run_acc, run_n = time.time(), 0.0, 0.0, 0
    step = start_step
    for batch in loader:
        if step >= args.steps:
            break
        for g in opt.param_groups:
            g["lr"] = lr_at(step, args.steps, args.lr, args.warmup)
        drop_conditioning(batch, args.style_dropout, args.elo_dropout, gen)
        b = {k: v.to(args.device, non_blocking=True) for k, v in batch.items()}
        policy, value = model(b["planes"], b["elo_self"], b["elo_opp"], b["style"])
        p_loss = F.cross_entropy(policy, b["move"])
        v_loss = F.cross_entropy(value, b["wdl"])
        loss = p_loss + args.value_weight * v_loss
        opt.zero_grad(set_to_none=True)
        loss.backward()
        torch.nn.utils.clip_grad_norm_(model.parameters(), 5.0)
        opt.step()
        step += 1
        run_loss += p_loss.item()
        run_acc += (policy.argmax(1) == b["move"]).float().mean().item()
        run_n += 1
        if step % 100 == 0:
            rate = run_n * args.batch_size / (time.time() - t0)
            print(f"step {step} lr {opt.param_groups[0]['lr']:.2e} policy_loss {run_loss / run_n:.3f} "
                  f"top1 {run_acc / run_n:.3f} ({rate:.0f} pos/s)", flush=True)
            t0, run_loss, run_acc, run_n = time.time(), 0.0, 0.0, 0
        if step % args.eval_every == 0 or step == args.steps:
            metrics = evaluate(model, val, 1024, args.eval_positions, args.device)
            print(f"[val] step {step} " + " ".join(f"{k} {v:.4f}" for k, v in metrics.items()), flush=True)
            log.write(json.dumps({"step": step, **metrics}) + "\n")
            log.flush()
            extra = {"step": step, "val": metrics, "optimizer": opt.state_dict()}
            save_checkpoint(args.out / "last.pt", model, extra)
            if metrics["top1"] > best:
                best = metrics["top1"]
                save_checkpoint(best_path, model, {"step": step, "val": metrics})
                print(f"  new best top1 {best:.4f} -> {best_path}", flush=True)
    log.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
