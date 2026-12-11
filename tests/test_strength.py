"""Elo range / auto-mode tests with a randomly initialised network (no trained weights needed)."""
import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

import chess

from trick_engine.conditioning import HUMAN_ELO_CEILING, MAX_ELO, MIN_ELO, clamp_elo, elo_bucket, search_nodes_for_elo
from trick_engine.engine import Conditioning, HumanEngine
from trick_engine.model import ModelConfig, TrickNet, save_checkpoint
from trick_engine.uci import UciSession


class EloCurveTest(unittest.TestCase):
    def test_range(self):
        self.assertEqual((MIN_ELO, MAX_ELO), (1000, 3200))
        self.assertEqual(clamp_elo(5000), 3200)
        self.assertEqual(clamp_elo(10), 1000)

    def test_no_search_up_to_ceiling(self):
        for elo in (1000, 2000, 2700, HUMAN_ELO_CEILING):
            self.assertEqual(search_nodes_for_elo(elo), 0)

    def test_monotonic_above_ceiling(self):
        nodes = [search_nodes_for_elo(e) for e in range(HUMAN_ELO_CEILING + 10, MAX_ELO + 1, 10)]
        self.assertTrue(all(n > 0 for n in nodes))
        self.assertEqual(nodes, sorted(nodes))
        self.assertGreater(nodes[-1], nodes[0])
        self.assertEqual(search_nodes_for_elo(3200), search_nodes_for_elo(9999))

    def test_top_bucket_for_super_elo(self):
        self.assertEqual(elo_bucket(3200), elo_bucket(2800))


class EngineAutoModeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.weights = Path(cls.tmp.name) / "rand.pt"
        model = TrickNet(ModelConfig(blocks=1, channels=16, cond_dim=16, num_styles=2,
                                     style_names=["Generic", "Carlsen"]))
        model.eval()
        save_checkpoint(cls.weights, model, {"step": 0})
        cls.engine = HumanEngine(str(cls.weights))

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_auto_human_below_ceiling(self):
        move, info = self.engine.choose(chess.Board(), Conditioning(elo=2600), mode="auto")
        self.assertEqual(info["mode"], "human")
        self.assertIn(move, chess.Board().legal_moves)

    def test_auto_search_at_3200(self):
        board = chess.Board()
        move, info = self.engine.choose(board, Conditioning(elo=3200, style=1), mode="auto")
        self.assertEqual(info["mode"], "search")
        self.assertEqual(info["nodes"], search_nodes_for_elo(3200))
        self.assertIn(move, board.legal_moves)

    def test_uci_accepts_3200(self):
        session = UciSession(str(self.weights))
        buf = io.StringIO()
        with redirect_stdout(buf):
            session.loop(io.StringIO("uci\nsetoption name BlunderCheck value false\nsetoption name UCI_Elo value 3200\n"
                                     "position startpos moves e2e4\n"
                                     "go movetime 2000\nquit\n"))
        out = buf.getvalue()
        self.assertIn("max 3200", out)
        self.assertIn("default Auto", out)
        self.assertIn("Elo 3200: 2800+ human policy + search", out)
        best = [l for l in out.splitlines() if l.startswith("bestmove")]
        self.assertEqual(len(best), 1)
        b = chess.Board()
        b.push_uci("e2e4")
        self.assertIn(chess.Move.from_uci(best[0].split()[1]), b.legal_moves)


if __name__ == "__main__":
    unittest.main()


class GuardTablesTest(unittest.TestCase):
    def test_margin_shrinks_and_depth_grows(self):
        from trick_engine.conditioning import guard_depth, guard_margin
        elos = list(range(1000, 3201, 50))
        margins = [guard_margin(e) for e in elos]
        depths = [guard_depth(e) for e in elos]
        self.assertEqual(margins, sorted(margins, reverse=True))
        self.assertEqual(depths, sorted(depths))
        self.assertGreater(guard_margin(1000), guard_margin(3200))


STOCKFISH = None
try:
    from trick_engine.guard import find_stockfish
    STOCKFISH = find_stockfish("auto")
except Exception:
    pass


@unittest.skipUnless(STOCKFISH, "Stockfish not installed")
class GuardTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        from trick_engine.guard import StockfishGuard
        cls.tmp = tempfile.TemporaryDirectory()
        weights = Path(cls.tmp.name) / "rand.pt"
        save_checkpoint(weights, TrickNet(ModelConfig(blocks=1, channels=16, cond_dim=16)).eval())
        cls.engine = HumanEngine(str(weights))
        cls.guard = StockfishGuard(STOCKFISH)

    @classmethod
    def tearDownClass(cls):
        cls.guard.close()
        cls.tmp.cleanup()

    def test_zero_margin_finds_mate_in_one(self):
        # White mates with Qxf7#; a random policy almost never picks it, the guard must.
        board = chess.Board("r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4")
        move, info = self.engine.choose(board, Conditioning(elo=3200), mode="auto", guard=self.guard, margin=0.0)
        self.assertEqual(move, chess.Move.from_uci("h5f7"))
        self.assertIn(info["guard"]["source"], ("human", "stockfish"))

    def test_every_move_within_margin(self):
        board = chess.Board()
        for _ in range(12):
            move, info = self.engine.choose(board, Conditioning(elo=3000), mode="auto", guard=self.guard)
            g = info["guard"]
            if g["source"] == "human":
                self.assertLessEqual(g["loss"], g["margin"] + 1e-9)
            self.assertIn(move, board.legal_moves)
            board.push(move)

    def test_uci_reports_guard(self):
        weights = str(Path(self.tmp.name) / "rand.pt")
        session = UciSession(weights)
        buf = io.StringIO()
        with redirect_stdout(buf):
            session.loop(io.StringIO("uci\nsetoption name UCI_Elo value 3200\nisready\nposition startpos\n"
                                     "go movetime 3000\nquit\n"))
        out = buf.getvalue()
        self.assertIn("blunder check on", out)
        self.assertIn("info string guard margin", out)
        self.assertEqual(sum(l.startswith("bestmove") for l in out.splitlines()), 1)
