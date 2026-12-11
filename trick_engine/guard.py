"""Stockfish blunder check: the human policy proposes, Stockfish vetoes.

For each move the network's most likely human moves (the candidates) are scored by
Stockfish. A candidate is allowed when it loses at most `margin` win-percentage points
against Stockfish's best move; the margin shrinks as the requested Elo rises. The engine
plays the most human allowed candidate, so the moves still look human, but the large
mistakes that a policy-only network makes are filtered out. If no candidate passes,
Stockfish's best move is played.
"""
from __future__ import annotations

import glob
import math
import os
import shutil
import time
from dataclasses import dataclass, field
from pathlib import Path

import chess
import chess.engine

REPO_ROOT = Path(__file__).resolve().parent.parent


def find_stockfish(explicit: str | None = None) -> str | None:
    """Explicit path, else `stockfish` on PATH, the repo's bin/ folder, or common install paths."""
    if explicit and explicit.lower() not in ("", "auto"):
        p = Path(explicit).expanduser()
        return str(p) if p.is_file() else None
    found = shutil.which("stockfish") or shutil.which("stockfish.exe")
    if found:
        return found
    patterns = [str(REPO_ROOT / "bin" / "stockfish*"), str(REPO_ROOT / "stockfish*"),
                "/usr/games/stockfish", "/usr/local/bin/stockfish", "/opt/homebrew/bin/stockfish"]
    for pattern in patterns:
        for path in sorted(glob.glob(pattern)):
            if os.path.isfile(path) and (os.access(path, os.X_OK) or path.lower().endswith(".exe")):
                return path
    return None


def win_percent(score: chess.engine.PovScore, turn: chess.Color) -> float:
    """Win percentage for `turn` (Lichess accuracy model)."""
    cp = score.pov(turn).score(mate_score=100_000)
    cp = max(-10_000, min(10_000, cp))
    return 50.0 + 50.0 * (2.0 / (1.0 + math.exp(-0.00368208 * cp)) - 1.0)


@dataclass
class GuardVerdict:
    best_move: chess.Move
    best_win: float
    candidate_win: dict[chess.Move, float] = field(default_factory=dict)

    def loss(self, move: chess.Move) -> float:
        return self.best_win - self.candidate_win.get(move, -1e9)


class StockfishGuard:
    def __init__(self, path: str, threads: int = 1, hash_mb: int = 64):
        self.path = path
        self.threads = threads
        self.hash_mb = hash_mb
        self.engine: chess.engine.SimpleEngine | None = None
        self._start()

    def _start(self) -> None:
        self.engine = chess.engine.SimpleEngine.popen_uci(self.path)
        options = {}
        if "Threads" in self.engine.options:
            options["Threads"] = self.threads
        if "Hash" in self.engine.options:
            options["Hash"] = self.hash_mb
        if options:
            self.engine.configure(options)

    @property
    def name(self) -> str:
        return self.engine.id.get("name", self.path) if self.engine else self.path

    def close(self) -> None:
        if self.engine is not None:
            try:
                self.engine.quit()
            except Exception:
                pass
            self.engine = None

    def new_game(self) -> None:
        if self.engine is not None:
            self.engine.protocol.send_line("ucinewgame")

    def check(self, board: chess.Board, candidates: list[chess.Move], depth: int,
              deadline: float | None = None) -> GuardVerdict:
        """Score `candidates` and Stockfish's own best move at `depth` (capped by `deadline`)."""
        if not board.is_valid():
            raise ValueError("invalid position, not sent to Stockfish")

        def limit(share: float) -> chess.engine.Limit:
            if deadline is None:
                return chess.engine.Limit(depth=depth)
            return chess.engine.Limit(depth=depth, time=max(0.01, (deadline - time.monotonic()) * share))

        try:
            return self._check(board, candidates, limit)
        except chess.engine.EngineTerminatedError:
            self.close()
            self._start()  # one restart; a second failure propagates
            return self._check(board, candidates, limit)

    def _check(self, board, candidates, limit) -> GuardVerdict:
        best = self.engine.analyse(board, limit(0.5))
        best_move = best["pv"][0] if best.get("pv") else candidates[0]
        verdict = GuardVerdict(best_move, win_percent(best["score"], board.turn))
        lines = self.engine.analyse(board, limit(0.9), multipv=len(candidates), root_moves=candidates)
        for info in lines:
            if info.get("pv") and "score" in info:
                verdict.candidate_win[info["pv"][0]] = win_percent(info["score"], board.turn)
        if best_move in verdict.candidate_win:
            # Both searches saw the best move; keep the deeper, consistent number as reference.
            verdict.best_win = max(verdict.best_win, verdict.candidate_win[best_move])
        verdict.best_win = max([verdict.best_win] + list(verdict.candidate_win.values()))
        return verdict
