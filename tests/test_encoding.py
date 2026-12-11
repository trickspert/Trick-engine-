"""Run: python -m unittest discover -s tests -v"""
import io
import random
import tempfile
import unittest
from pathlib import Path

import chess
import chess.pgn
import numpy as np

from trick_engine import preprocess
from trick_engine.conditioning import bucket_label, elo_bucket, elo_buckets, name_key
from trick_engine.encoding import (
    HISTORY, NUM_MOVES, NUM_PLANES, absolute_codes, board_planes, encode_board, index_to_move, move_to_index,
    pack, planes_from_packed, unpack,
)


def random_game(rng: random.Random, max_plies: int = 200) -> chess.Board:
    board = chess.Board()
    for _ in range(max_plies):
        moves = list(board.legal_moves)
        if not moves:
            break
        board.push(rng.choice(moves))
    return board


class MoveEncodingTest(unittest.TestCase):
    def test_table_size(self):
        self.assertEqual(NUM_MOVES, 1858)

    def test_roundtrip_all_legal_moves(self):
        rng = random.Random(7)
        checked = 0
        for _ in range(40):
            final = random_game(rng)
            replay = chess.Board()
            for mv in final.move_stack:
                for legal in replay.legal_moves:
                    idx = move_to_index(legal, replay.turn)
                    self.assertGreaterEqual(idx, 0, f"{legal} in {replay.fen()}")
                    self.assertEqual(index_to_move(idx, replay), legal)
                    checked += 1
                replay.push(mv)
        self.assertGreater(checked, 10000)

    def test_promotions(self):
        board = chess.Board("8/P6k/8/8/8/8/6Kp/8 w - - 0 1")
        for promo in (chess.QUEEN, chess.ROOK, chess.BISHOP, chess.KNIGHT):
            mv = chess.Move(chess.A7, chess.A8, promo)
            self.assertEqual(index_to_move(move_to_index(mv, chess.WHITE), board), mv)
        board.turn = chess.BLACK
        for promo in (chess.QUEEN, chess.KNIGHT):
            mv = chess.Move(chess.H2, chess.H1, promo)
            self.assertEqual(index_to_move(move_to_index(mv, chess.BLACK), board), mv)


class BoardEncodingTest(unittest.TestCase):
    def test_pack_roundtrip(self):
        codes = np.random.default_rng(0).integers(0, 13, size=(5, HISTORY, 64), dtype=np.uint8)
        np.testing.assert_array_equal(unpack(pack(codes)), codes)

    def test_color_symmetry(self):
        """A Black-to-move position must encode exactly like its colour-mirrored White-to-move twin."""
        rng = random.Random(3)
        for _ in range(30):
            board = random_game(rng, rng.randint(1, 60))
            if board.is_game_over():
                continue
            twin = board.mirror()
            a = board_planes(chess.Board(board.fen()))  # no history, so both have one board
            b = board_planes(chess.Board(twin.fen()))
            side_plane = HISTORY * 12 + 4
            mask = np.ones(NUM_PLANES, dtype=bool)
            mask[side_plane] = False
            np.testing.assert_array_equal(a[mask], b[mask])

    def test_planes_shape_and_pieces(self):
        planes = board_planes(chess.Board())
        self.assertEqual(planes.shape, (NUM_PLANES, 8, 8))
        self.assertEqual(planes[:12].sum(), 32)
        self.assertEqual(planes[0, 1].sum(), 8)  # own pawns on rank 2
        self.assertEqual(planes[12:24].sum(), 0)  # no history at the start

    def test_en_passant_plane(self):
        board = chess.Board()
        for uci in ("e2e4", "a7a6", "e4e5", "d7d5"):
            board.push_uci(uci)
        planes = board_planes(board)
        ep = planes[HISTORY * 12 + 6]
        self.assertEqual(ep.sum(), 1)
        self.assertEqual(ep[5, 3], 1)  # d6 for White


class PreprocessConsistencyTest(unittest.TestCase):
    def test_training_rows_match_inference_encoding(self):
        rng = random.Random(11)
        games = []
        for gi in range(6):
            board = random_game(rng, 80)
            game = chess.pgn.Game.from_board(board)
            # Carlsen plays every game (alternating colours), so the file becomes his style.
            game.headers["White"] = "Carlsen,Magnus" if gi % 2 == 0 else "Somebody,A"
            game.headers["Black"] = "Other,B" if gi % 2 == 0 else "Carlsen, M."
            game.headers["WhiteElo"] = "2850"
            game.headers["BlackElo"] = "2400"
            game.headers["Result"] = "1-0"
            game.headers["Date"] = f"2020.01.0{gi + 1}"
            games.append((game, board))
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            pgn = tmp / "Carlsen.pgn"
            pgn.write_text("\n\n".join(str(g) for g, _ in games) + "\n")
            out = tmp / "proc"
            rc = preprocess.main(["--pgn-dir", str(pgn), "--out", str(out), "--workers", "1",
                                  "--val-frac", "0", "--min-ply", "1", "--style-share", "0.3"])
            self.assertEqual(rc, 0)
            boards = np.load(out / "train" / "boards.npy")
            aux = np.load(out / "train" / "aux.npy")
            move = np.load(out / "train" / "move.npy")
            style = np.load(out / "train" / "style.npy")
            elo = np.load(out / "train" / "elo.npy")
            wdl = np.load(out / "train" / "wdl.npy")
            row = 0
            for gi, (_, final) in enumerate(games):
                replay = chess.Board()
                for mv in final.move_stack:
                    pk, ax = encode_board(replay)
                    np.testing.assert_array_equal(boards[row], pk)
                    np.testing.assert_array_equal(aux[row], ax)
                    self.assertEqual(move[row], move_to_index(mv, replay.turn))
                    white = replay.turn == chess.WHITE
                    carlsen_moving = white == (gi % 2 == 0)
                    self.assertEqual(style[row], 1 if carlsen_moving else 0)
                    self.assertEqual(tuple(elo[row]), (2850, 2400) if white else (2400, 2850))
                    self.assertEqual(wdl[row], 2 if white else 0)
                    replay.push(mv)
                    row += 1
            self.assertEqual(row, len(move))
            planes = planes_from_packed(boards[:3], aux[:3])
            np.testing.assert_array_equal(planes[0], board_planes(chess.Board()))


class ConditioningTest(unittest.TestCase):
    def test_buckets(self):
        self.assertEqual(elo_bucket(0), 0)
        self.assertEqual(elo_bucket(1500), 1)
        self.assertEqual(elo_bucket(2800), 10)
        np.testing.assert_array_equal(elo_buckets(np.array([0, 1500, 2799, 2800])), [0, 1, 9, 10])
        self.assertEqual(bucket_label(10), "2800+")
        self.assertEqual(bucket_label(1), "<1800")
        self.assertEqual(bucket_label(9), "2700-2799")

    def test_name_key(self):
        self.assertEqual(name_key("Carlsen,Magnus"), "carlsen:m")
        self.assertEqual(name_key("Carlsen, M."), "carlsen:m")
        self.assertEqual(name_key("Magnus Carlsen"), "carlsen:m")
        self.assertEqual(name_key("Vachier-Lagrave,Maxime"), "vachierlagrave:m")
        self.assertIsNone(name_key("?"))


if __name__ == "__main__":
    unittest.main()
