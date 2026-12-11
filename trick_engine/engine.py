"""Inference: human-like move choice from the trained network.

Modes
  auto   : with a Stockfish guard (guard.py): the most likely human move that Stockfish does not
           veto at the requested Elo (1000..3200). Without a guard: human up to 2800, then search.
  human  : play the network's most likely move (pure Maia-style imitation, never vetoed)
  sample : sample from the policy with a temperature and nucleus cut (vetoed by the guard if present)
  search : PUCT tree search guided by the human policy and value (stronger, still human-shaped)

    python -m trick_engine.engine --weights weights/trick.pt --fen "<fen>" --elo 3000 --style Carlsen
"""
from __future__ import annotations

import argparse
import math
import time
from dataclasses import dataclass

import chess
import numpy as np
import torch

from .conditioning import GENERIC_STYLE, clamp_elo, elo_bucket, guard_depth, guard_margin, search_nodes_for_elo
from .encoding import board_planes, legal_move_indices
from .model import load_model


@dataclass
class Conditioning:
    elo: int = 2700
    opponent_elo: int = 0  # 0 = same as elo
    style: int = GENERIC_STYLE

    def __post_init__(self):
        self.elo = clamp_elo(self.elo)
        if self.opponent_elo:
            self.opponent_elo = clamp_elo(self.opponent_elo)

    def tensors(self, device: str):
        opp = self.opponent_elo or self.elo
        mk = lambda v: torch.tensor([v], dtype=torch.long, device=device)  # noqa: E731
        return mk(elo_bucket(self.elo)), mk(elo_bucket(opp)), mk(self.style)

    def flipped(self) -> "Conditioning":
        return Conditioning(elo=self.opponent_elo or self.elo, opponent_elo=self.elo, style=GENERIC_STYLE)


def q_to_cp(q: float) -> int:
    q = max(-0.999, min(0.999, q))
    return int(round(290.680623072 * math.tan(1.548090806 * q)))


class _Node:
    __slots__ = ("prior", "visits", "value_sum", "children", "nn_value")

    def __init__(self, prior: float):
        self.prior = prior
        self.visits = 0
        self.value_sum = 0.0  # from the perspective of the player who moved INTO this node
        self.children: dict[chess.Move, _Node] = {}
        self.nn_value = 0.0  # network value for the side to move at this node

    def q(self) -> float:
        return self.value_sum / self.visits if self.visits else 0.0


class HumanEngine:
    def __init__(self, weights: str, device: str = "cpu"):
        self.device = device
        self.model, ckpt = load_model(weights, device)
        self.style_names: list[str] = list(self.model.cfg.style_names)
        self.trained_step = ckpt.get("step")

    def style_id(self, name: str) -> int:
        lower = [s.lower() for s in self.style_names]
        return lower.index(name.lower()) if name.lower() in lower else GENERIC_STYLE

    @torch.no_grad()
    def evaluate(self, board: chess.Board, cond: Conditioning):
        """Legal moves, their probabilities, and (loss, draw, win) for the side to move."""
        moves, idx = legal_move_indices(board)
        planes = torch.from_numpy(board_planes(board)[None]).to(self.device)
        policy, value = self.model(planes, *cond.tensors(self.device))
        logits = policy[0].cpu().numpy()[idx].astype(np.float64)
        probs = np.exp(logits - logits.max())
        probs /= probs.sum()
        wdl = torch.softmax(value[0], dim=0).cpu().numpy().astype(np.float64)
        return moves, probs, wdl

    # ------------------------------------------------------------------ modes
    def choose(self, board: chess.Board, cond: Conditioning, mode: str = "auto", temperature: float = 1.0,
               top_p: float = 0.95, nodes: int = 400, deadline: float | None = None,
               rng: np.random.Generator | None = None, stop=lambda: False, guard=None,
               margin: float | None = None) -> tuple[chess.Move, dict]:
        moves, probs, wdl = self.evaluate(board, cond)
        if not moves:
            raise ValueError("no legal moves")
        info = {"wdl": wdl, "q": float(wdl[2] - wdl[0]), "policy": sorted(zip(moves, probs), key=lambda t: -t[1])}
        if guard is not None and mode in ("auto", "sample") and len(moves) > 1:
            info["mode"] = f"{mode}+guard"
            return self._guarded(board, cond, moves, probs, guard, mode, temperature, top_p, deadline,
                                 rng or np.random.default_rng(), margin, info)
        if mode == "auto":
            nodes = search_nodes_for_elo(cond.elo)
            mode = "search" if nodes else "human"
        info["mode"] = mode
        if mode == "human" or len(moves) == 1:
            return moves[int(np.argmax(probs))], info
        if mode == "sample":
            return self._sample(moves, probs, temperature, top_p, rng or np.random.default_rng()), info
        if mode == "search":
            move, sinfo = self.search(board, cond, nodes, deadline, stop)
            info.update(sinfo)
            return move, info
        raise ValueError(f"unknown mode {mode!r}")

    def _guarded(self, board, cond, moves, probs, guard, mode, temperature, top_p, deadline, rng, margin, info):
        """Human candidates in policy order; Stockfish vetoes those losing more than the Elo margin."""
        p = probs if mode == "auto" or temperature <= 1e-3 else probs ** (1.0 / temperature)
        p = p / p.sum()
        order = np.argsort(-p)
        mass = 0.97 if mode == "auto" else top_p
        n = int(np.searchsorted(np.cumsum(p[order]), mass) + 1)
        cand_idx = order[: max(1, min(n, 8))]
        candidates = [moves[i] for i in cand_idx]
        margin = guard_margin(cond.elo) if margin is None else margin
        verdict = guard.check(board, candidates, guard_depth(cond.elo), deadline)
        allowed = [i for i in cand_idx if verdict.loss(moves[i]) <= margin]
        if not allowed:
            move, source = verdict.best_move, "stockfish"
        elif mode == "sample":
            w = p[allowed] / p[allowed].sum()
            move, source = moves[int(allowed[rng.choice(len(allowed), p=w)])], "human"
        else:
            move, source = moves[int(allowed[0])], "human"
        info["guard"] = {
            "source": source, "margin": margin, "depth": guard_depth(cond.elo),
            "best": verdict.best_move, "loss": verdict.loss(move) if move in verdict.candidate_win else 0.0,
            "vetoed": [moves[i] for i in cand_idx if i not in allowed],
        }
        info["q"] = (verdict.best_win - info["guard"]["loss"]) / 50.0 - 1.0
        return move, info

    @staticmethod
    def _sample(moves, probs, temperature, top_p, rng) -> chess.Move:
        if temperature <= 1e-3:
            return moves[int(np.argmax(probs))]
        p = probs ** (1.0 / temperature)
        p /= p.sum()
        order = np.argsort(-p)
        keep = order[: int(np.searchsorted(np.cumsum(p[order]), top_p) + 1)]
        q = p[keep] / p[keep].sum()
        return moves[int(keep[rng.choice(len(keep), p=q)])]

    def _expand(self, node: _Node, board: chess.Board, cond: Conditioning) -> float:
        moves, probs, wdl = self.evaluate(board, cond)
        for m, p in zip(moves, probs):
            node.children[m] = _Node(float(p))
        node.nn_value = float(wdl[2] - wdl[0])
        return node.nn_value

    @staticmethod
    def _terminal_value(board: chess.Board, root_ply: int) -> float | None:
        """Value for the side to move if the game is over (repetitions inside the tree count as draws)."""
        if board.is_checkmate():
            return -1.0
        if board.is_stalemate() or board.is_insufficient_material() or board.halfmove_clock >= 100:
            return 0.0
        if len(board.move_stack) > root_ply and board.is_repetition(2):
            return 0.0
        return None

    def search(self, board: chess.Board, cond: Conditioning, nodes: int, deadline: float | None = None,
               stop=lambda: False, c_puct: float = 1.6, fpu_reduction: float = 0.3) -> tuple[chess.Move, dict]:
        root = _Node(1.0)
        root_ply = len(board.move_stack)
        conds = {board.turn: cond, not board.turn: cond.flipped()}
        self._expand(root, board, cond)
        root.visits = 1
        done = 0
        while done < nodes and not stop() and (deadline is None or time.monotonic() < deadline):
            node, b, path = root, board.copy(stack=True), [root]
            while node.children:
                sqrt_n = math.sqrt(node.visits)
                visited_policy = sum(ch.prior for ch in node.children.values() if ch.visits)
                fpu = node.nn_value - fpu_reduction * math.sqrt(visited_policy)
                best, best_score = None, -1e9
                for move, ch in node.children.items():
                    q = ch.q() if ch.visits else fpu
                    score = q + c_puct * ch.prior * sqrt_n / (1 + ch.visits)
                    if score > best_score:
                        best, best_score = move, score
                b.push(best)
                node = node.children[best]
                path.append(node)
            value = self._terminal_value(b, root_ply)
            if value is None:
                value = self._expand(node, b, conds[b.turn])
            for n in reversed(path):
                value = -value
                n.visits += 1
                n.value_sum += value
            done += 1
        ranked = sorted(root.children.items(), key=lambda kv: (kv[1].visits, kv[1].prior), reverse=True)
        best_move, best_node = ranked[0]
        pv = [best_move]
        node = best_node
        while node.children:
            mv, node = max(node.children.items(), key=lambda kv: kv[1].visits)
            if node.visits == 0:
                break
            pv.append(mv)
        return best_move, {"nodes": done, "q": best_node.q() if best_node.visits else root.nn_value, "pv": pv,
                           "visits": [(m, n.visits) for m, n in ranked[:5]]}


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--weights", default="weights/trick.pt")
    ap.add_argument("--fen", default=chess.STARTING_FEN)
    ap.add_argument("--moves", default="", help="UCI moves played from --fen (gives the net its history)")
    ap.add_argument("--elo", type=int, default=2700, help="1000..3200")
    ap.add_argument("--stockfish", default="auto", help="Stockfish path for the blunder check ('none' to disable)")
    ap.add_argument("--opponent-elo", type=int, default=0)
    ap.add_argument("--style", default="Generic")
    ap.add_argument("--mode", choices=["auto", "human", "sample", "search"], default="auto")
    ap.add_argument("--nodes", type=int, default=400)
    ap.add_argument("--top", type=int, default=8)
    args = ap.parse_args(argv)

    eng = HumanEngine(args.weights)
    board = chess.Board(args.fen)
    for uci in args.moves.split():
        board.push_uci(uci)
    cond = Conditioning(args.elo, args.opponent_elo, eng.style_id(args.style))
    guard = None
    if args.stockfish.lower() != "none":
        from .guard import StockfishGuard, find_stockfish
        path = find_stockfish(args.stockfish)
        guard = StockfishGuard(path) if path else None
        print(f"blunder check: {guard.name if guard else 'no Stockfish found, disabled'}")
    try:
        move, info = eng.choose(board, cond, mode=args.mode, nodes=args.nodes, guard=guard)
    finally:
        if guard:
            guard.close()
    w = info["wdl"]
    print(board)
    mode = info["mode"] + (f" {info['nodes']} nodes" if "nodes" in info else "")
    print(f"style {eng.style_names[cond.style]}  elo {cond.elo}  mode {mode}  W/D/L {w[2]:.2f}/{w[1]:.2f}/{w[0]:.2f}")
    for m, p in info["policy"][: args.top]:
        print(f"  {board.san(m):8s} {p * 100:5.1f}%")
    if "guard" in info:
        g = info["guard"]
        vetoed = " ".join(board.san(m) for m in g["vetoed"]) or "-"
        print(f"guard: margin {g['margin']:.1f}% depth {g['depth']}  vetoed {vetoed}  "
              f"stockfish best {board.san(g['best'])}  chosen by {g['source']} (loss {g['loss']:.1f}%)")
    print(f"bestmove {move.uci()} ({board.san(move)})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
