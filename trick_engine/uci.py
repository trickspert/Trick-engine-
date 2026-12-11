"""UCI protocol front-end, so the engine runs in any chess GUI (Arena, Cute Chess, En Croissant, BanksiaGUI...).

    python -m trick_engine.uci [--weights weights/trick.pt]
"""
from __future__ import annotations

import argparse
import sys
import threading
import time
from pathlib import Path

import chess
import numpy as np
import torch

from . import __version__
from .conditioning import HUMAN_ELO_CEILING, MAX_ELO, MIN_ELO, search_nodes_for_elo
from .engine import Conditioning, HumanEngine, q_to_cp

DEFAULT_WEIGHTS = Path(__file__).resolve().parent.parent / "weights" / "trick.pt"
MODES = ("Auto", "Human", "Sample", "Search")


def send(line: str) -> None:
    sys.stdout.write(line + "\n")
    sys.stdout.flush()


class UciSession:
    def __init__(self, weights: str):
        self.weights = weights
        self.engine: HumanEngine | None = None
        self.load_error = ""
        self.board = chess.Board()
        self.opts = {"UCI_Elo": 2700, "OpponentElo": 0, "Style": "Generic", "Mode": "Auto",
                     "Temperature": 100, "TopP": 95, "Nodes": 400, "Threads": 1, "Seed": 0,
                     "StockfishPath": "auto", "BlunderCheck": True}
        self.guard = None
        self.guard_status = ""
        self.guard_tried = False
        self.rng = np.random.default_rng()
        self.worker: threading.Thread | None = None
        self.stop_flag = threading.Event()
        self._load(weights)

    def _load(self, weights: str) -> None:
        try:
            self.engine = HumanEngine(weights)
            self.load_error = ""
        except Exception as exc:  # reported to the GUI, never silent
            self.engine = None
            self.load_error = f"cannot load weights {weights}: {exc}"

    # ------------------------------------------------------------------ commands
    def cmd_uci(self) -> None:
        send(f"id name Trick {__version__}")
        send("id author Trick engine")
        styles = self.engine.style_names if self.engine else ["Generic"]
        send(f"option name WeightsFile type string default {self.weights}")
        send("option name UCI_LimitStrength type check default true")
        send(f"option name UCI_Elo type spin default {self.opts['UCI_Elo']} min {MIN_ELO} max {MAX_ELO}")
        send(f"option name OpponentElo type spin default 0 min 0 max {MAX_ELO}")
        send("option name Style type combo default Generic " + " ".join(f"var {s}" for s in styles))
        send("option name Mode type combo default Auto " + " ".join(f"var {m}" for m in MODES))
        send("option name Temperature type spin default 100 min 0 max 300")
        send("option name TopP type spin default 95 min 1 max 100")
        send("option name Nodes type spin default 400 min 1 max 1000000")
        send("option name Threads type spin default 1 min 1 max 64")
        send("option name Seed type spin default 0 min 0 max 2147483647")
        send("option name BlunderCheck type check default true")
        send("option name StockfishPath type string default auto")
        send("uciok")
        if self.load_error:
            send(f"info string {self.load_error}")

    def cmd_setoption(self, tokens: list[str]) -> None:
        try:
            ni = tokens.index("name")
        except ValueError:
            return
        vi = tokens.index("value") if "value" in tokens else len(tokens)
        name = " ".join(tokens[ni + 1 : vi])
        value = " ".join(tokens[vi + 1 :])
        if name == "WeightsFile":
            self.weights = value
            self._load(value)
            send(f"info string {self.load_error or 'loaded ' + value}")
            return
        if name == "UCI_LimitStrength":
            return
        if name not in self.opts:
            send(f"info string unknown option {name}")
            return
        if isinstance(self.opts[name], bool):
            self.opts[name] = value.strip().lower() == "true"
        elif isinstance(self.opts[name], int):
            try:
                self.opts[name] = int(value)
            except ValueError:
                send(f"info string bad value for {name}: {value}")
                return
        else:
            self.opts[name] = value
        if name == "Threads":
            torch.set_num_threads(max(1, self.opts["Threads"]))
        if name == "Seed":
            self.rng = np.random.default_rng(self.opts["Seed"] or None)
        if name in ("StockfishPath", "BlunderCheck", "Threads"):
            self._close_guard()

    # ------------------------------------------------------------------ Stockfish guard
    def _ensure_guard(self):
        if not self.opts["BlunderCheck"]:
            return None
        if self.guard is None and not self.guard_tried:
            self.guard_tried = True
            from .guard import StockfishGuard, find_stockfish
            path = find_stockfish(self.opts["StockfishPath"])
            if path is None:
                self.guard_status = ("blunder check off: no Stockfish found (set StockfishPath); "
                                     "strength stays far below UCI_Elo without it")
            else:
                try:
                    self.guard = StockfishGuard(path, threads=max(1, self.opts["Threads"]))
                    self.guard_status = f"blunder check on: {self.guard.name}"
                except Exception as exc:
                    self.guard_status = f"blunder check off: cannot start {path}: {exc}"
            send(f"info string {self.guard_status}")
        return self.guard

    def _close_guard(self) -> None:
        if self.guard is not None:
            self.guard.close()
        self.guard = None
        self.guard_tried = False

    def cmd_position(self, tokens: list[str]) -> None:
        if not tokens:
            return
        if tokens[0] == "startpos":
            board, rest = chess.Board(), tokens[1:]
        elif tokens[0] == "fen":
            end = tokens.index("moves") if "moves" in tokens else len(tokens)
            board, rest = chess.Board(" ".join(tokens[1:end])), tokens[end:]
        else:
            return
        if rest and rest[0] == "moves":
            for uci in rest[1:]:
                board.push_uci(uci)
        self.board = board

    def _budget(self, tokens: list[str]) -> tuple[int, float | None]:
        args: dict[str, int] = {}
        for i, t in enumerate(tokens[:-1]):
            if t in ("wtime", "btime", "winc", "binc", "movetime", "nodes", "movestogo"):
                try:
                    args[t] = int(tokens[i + 1])
                except ValueError:
                    pass
        nodes = args.get("nodes", self.opts["Nodes"])
        if "infinite" in tokens:
            return 10**9, None
        if "movetime" in args:
            return nodes, time.monotonic() + max(0.01, args["movetime"] / 1000 - 0.05)
        left = args.get("wtime" if self.board.turn == chess.WHITE else "btime")
        if left is not None:
            inc = args.get("winc" if self.board.turn == chess.WHITE else "binc", 0)
            mtg = args.get("movestogo", 30)
            budget = left / max(1, mtg) + 0.8 * inc
            budget = min(budget, 0.4 * left) / 1000
            return nodes, time.monotonic() + max(0.02, budget - 0.05)
        return nodes, None

    def cmd_go(self, tokens: list[str]) -> None:
        self.wait()
        self.stop_flag.clear()
        nodes, deadline = self._budget(tokens)
        board = self.board.copy(stack=True)
        self.worker = threading.Thread(target=self._think, args=(board, nodes, deadline), daemon=True)
        self.worker.start()

    def _think(self, board: chess.Board, nodes: int, deadline: float | None) -> None:
        legal = list(board.legal_moves)
        if not legal:
            send("bestmove 0000")
            return
        if self.engine is None:
            send(f"info string {self.load_error}; playing first legal move")
            send(f"bestmove {legal[0].uci()}")
            return
        o = self.opts
        cond = Conditioning(o["UCI_Elo"], o["OpponentElo"], self.engine.style_id(o["Style"]))
        mode = o["Mode"].lower() if o["Mode"] in MODES else "auto"
        guard = self._ensure_guard() if mode in ("auto", "sample") else None
        if mode == "auto" and guard is None and cond.elo > HUMAN_ELO_CEILING:
            send(f"info string Elo {cond.elo}: 2800+ human policy + search {search_nodes_for_elo(cond.elo)} nodes")
        t0 = time.monotonic()
        kwargs = dict(mode=mode, temperature=o["Temperature"] / 100, top_p=o["TopP"] / 100, nodes=nodes,
                      deadline=deadline, rng=self.rng, stop=self.stop_flag.is_set)
        try:
            try:
                move, info = self.engine.choose(board, cond, guard=guard, **kwargs)
            except Exception as exc:
                if guard is None:
                    raise
                send(f"info string blunder check failed ({exc}); playing without it this move")
                move, info = self.engine.choose(board, cond, guard=None, **kwargs)
        except Exception as exc:
            send(f"info string error: {exc}; playing first legal move")
            send(f"bestmove {legal[0].uci()}")
            return
        ms = int((time.monotonic() - t0) * 1000)
        top = " ".join(f"{m.uci()}:{p * 100:.1f}%" for m, p in info["policy"][:5])
        send(f"info string human policy {top}")
        if "guard" in info:
            g = info["guard"]
            vetoed = " ".join(m.uci() for m in g["vetoed"]) or "-"
            send(f"info string guard margin {g['margin']:.1f}% depth {g['depth']} vetoed {vetoed} "
                 f"sf_best {g['best'].uci()} chosen_by {g['source']} loss {g['loss']:.1f}%")
        n = info.get("nodes", 1)
        pv = " ".join(m.uci() for m in info.get("pv", [move]))
        w = info["wdl"]
        send(f"info depth {max(1, len(info.get('pv', [move])))} nodes {n} time {ms} score cp {q_to_cp(info['q'])} "
             f"wdl {int(w[2] * 1000)} {int(w[1] * 1000)} {int(w[0] * 1000)} pv {pv}")
        send(f"bestmove {move.uci()}")

    def wait(self) -> None:
        if self.worker and self.worker.is_alive():
            self.worker.join()

    def loop(self, stream=sys.stdin) -> None:
        for raw in stream:
            tokens = raw.strip().split()
            if not tokens:
                continue
            cmd, rest = tokens[0], tokens[1:]
            if cmd == "uci":
                self.cmd_uci()
            elif cmd == "isready":
                self.wait()
                self._ensure_guard()
                send("readyok")
            elif cmd == "setoption":
                self.cmd_setoption(rest)
            elif cmd == "ucinewgame":
                self.wait()
                self.board = chess.Board()
                if self.guard is not None:
                    self.guard.new_game()
            elif cmd == "position":
                self.wait()
                try:
                    self.cmd_position(rest)
                except ValueError as exc:
                    send(f"info string bad position: {exc}")
            elif cmd == "go":
                self.cmd_go(rest)
            elif cmd == "stop":
                self.stop_flag.set()
                self.wait()
            elif cmd == "d":
                send(str(self.board))
                send(f"Fen: {self.board.fen()}")
            elif cmd == "quit":
                self.stop_flag.set()
                self.wait()
                break
        self._close_guard()


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--weights", default=str(DEFAULT_WEIGHTS))
    args = ap.parse_args(argv)
    torch.set_num_threads(1)
    UciSession(args.weights).loop()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
