"""Play Trick (through its real UCI interface) against another UCI engine, e.g. a strength-limited Stockfish.

    python -m trick_engine.match --opponent /usr/games/stockfish --opponent-elo 1800 --games 10 --mode Search

Writes all games to a PGN so you can inspect how human the play looks.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

import chess
import chess.engine
import chess.pgn


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--opponent", required=True, help="path to opponent UCI engine")
    ap.add_argument("--opponent-elo", type=int, default=0, help="UCI_Elo for the opponent (0 = full strength)")
    ap.add_argument("--opponent-time", type=float, default=0.1, help="seconds per move for the opponent")
    ap.add_argument("--games", type=int, default=4)
    ap.add_argument("--weights", default=None)
    ap.add_argument("--elo", type=int, default=2700, help="Trick UCI_Elo, 1000..3200")
    ap.add_argument("--style", default="Generic")
    ap.add_argument("--mode", default="Auto", choices=["Auto", "Human", "Sample", "Search"])
    ap.add_argument("--nodes", type=int, default=200)
    ap.add_argument("--max-plies", type=int, default=300)
    ap.add_argument("--trick-stockfish", default="auto", help="Trick's StockfishPath for the blunder check")
    ap.add_argument("--no-guard", action="store_true", help="disable Trick's Stockfish blunder check")
    ap.add_argument("--pgn", type=Path, default=Path("match.pgn"))
    args = ap.parse_args(argv)

    cmd = [sys.executable, "-m", "trick_engine.uci"] + (["--weights", args.weights] if args.weights else [])
    trick = chess.engine.SimpleEngine.popen_uci(cmd, cwd=str(Path(__file__).resolve().parent.parent))
    trick.configure({"UCI_Elo": args.elo, "Style": args.style, "Mode": args.mode, "Nodes": args.nodes,
                     "Seed": 1, "StockfishPath": args.trick_stockfish, "BlunderCheck": not args.no_guard})
    opp = chess.engine.SimpleEngine.popen_uci(args.opponent)
    if args.opponent_elo:
        opp.configure({"UCI_LimitStrength": True, "UCI_Elo": args.opponent_elo})
    opp_name = f"{Path(args.opponent).name}" + (f" {args.opponent_elo}" if args.opponent_elo else "")
    trick_name = f"Trick {args.style} {args.elo} {args.mode}" + ("" if args.no_guard else "+guard")

    score = 0.0
    with open(args.pgn, "w") as out:
        for g in range(args.games):
            trick_white = g % 2 == 0
            board = chess.Board()
            for e in (trick, opp):
                e.protocol.send_line("ucinewgame")
            while not board.is_game_over(claim_draw=True) and board.ply() < args.max_plies:
                trick_turn = (board.turn == chess.WHITE) == trick_white
                if trick_turn:
                    res = trick.play(board, chess.engine.Limit(nodes=args.nodes))
                else:
                    res = opp.play(board, chess.engine.Limit(time=args.opponent_time))
                if res.move is None or res.move not in board.legal_moves:
                    raise RuntimeError(f"illegal or missing move {res.move} in {board.fen()}")
                board.push(res.move)
            result = board.result(claim_draw=True)
            if result == "*":
                result = "1/2-1/2"
            pts = {"1-0": 1.0, "0-1": 0.0}.get(result, 0.5)
            score += pts if trick_white else 1 - pts
            game = chess.pgn.Game.from_board(board)
            game.headers.update({"Event": "Trick match", "Round": str(g + 1), "Result": result,
                                 "White": trick_name if trick_white else opp_name,
                                 "Black": opp_name if trick_white else trick_name})
            print(game, file=out, end="\n\n")
            print(f"game {g + 1}: {game.headers['White']} - {game.headers['Black']} {result} "
                  f"({board.ply()} plies)  Trick score {score}/{g + 1}", flush=True)
    trick.quit()
    opp.quit()
    print(f"final: Trick {score}/{args.games} -> {args.pgn}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
