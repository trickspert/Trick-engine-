# Trick engine

A **human-like chess engine** in the spirit of Maia / Maia-2: instead of searching for the
objectively best move like Stockfish, a neural network learns to predict **the move a strong
human would actually play**. It is trained on grandmaster and super-grandmaster games and is
conditioned on **rating** and **player style**, so you can ask it to play like
"a 2500 GM" or "like Tal" or "like Carlsen at 2850".

It speaks **UCI**, so it plugs into any chess GUI (Arena, Cute Chess, BanksiaGUI, En Croissant,
ChessBase, Lichess-bot...).

## How it works

| Part | What it does |
|---|---|
| `trick_engine/encoding.py` | Board → 104 input planes (8-position history × 12 pieces + castling, side, 50-move, en passant). Board is always oriented to the side to move. Moves → 1858-way policy (from/to + underpromotions). |
| `trick_engine/preprocess.py` | PGN → compact memory-mapped arrays (≈270 bytes/position). Deduplicates games across files, splits train/val **by game**, auto-detects per-player files as *styles*. |
| `trick_engine/model.py` | Residual CNN with squeeze-excitation. Mover Elo bucket, opponent Elo bucket and style are embedded and injected into **every** block through FiLM (scale/shift) — Maia-2-style skill-aware conditioning. Heads: policy (human move) and value (win/draw/loss). |
| `trick_engine/train.py` | Cross-entropy on the move actually played + WDL value loss. Conditioning dropout trains the "Generic" style and "unknown rating" paths too. |
| `trick_engine/engine.py` | Three play modes (below). |
| `trick_engine/uci.py` | UCI front-end with options for Elo, style, mode, temperature, nodes. |
| `trick_engine/evaluate.py` | Move-matching accuracy (the Maia metric) per rating bucket and per style, plus the gain from style conditioning. |
| `trick_engine/match.py` | Plays the engine through its real UCI interface against another engine (e.g. limited Stockfish) and saves a PGN. |

### Play modes and the Stockfish blunder check

A move-imitation network on its own plays well below the rating it imitates. It makes the moves
a GM would play but misses tactics, so it measured about 2100–2300 on Stockfish's scale (see
`weights/RESULTS.md`). To make `UCI_Elo` mean real strength, Trick uses a **Stockfish blunder
check**:

1. the network proposes its most likely human moves (up to 8, covering 97% of its probability);
2. Stockfish scores them, together with its own best move;
3. a human candidate is allowed if it loses at most *margin* win-percentage points against
   Stockfish's best. The margin shrinks with Elo: 30 at 1000, 12 at 2000, 7 at 2400, 3.5 at 2800,
   3 at 3000 and 1.5 at 3200. The judging depth grows from 8 to 14;
4. Trick plays the **most human allowed move**. Only if every candidate is vetoed does it play
   Stockfish's move.

So the moves stay human (the network's own first choice 93% of the time at 1800, 65% at 3200),
but large mistakes are filtered out at a level that depends on the Elo. Calibrated against
Stockfish `UCI_Elo` from 1800 to 3190 (12 games per level, see `weights/RESULTS.md`): every level
scored 50-58% against Stockfish set to the same Elo. The tables are
`GUARD_MARGIN_POINTS` / `GUARD_DEPTH_POINTS` in `trick_engine/conditioning.py`.

You need a Stockfish binary (free, stockfishchess.org). Put it on your PATH, in `bin/`
inside this folder, or set the `StockfishPath` option. Without it the engine still works,
says so with an `info string`, and plays at the policy-only level.

* **Auto** (default) – human policy + blunder check at `UCI_Elo`. Without Stockfish: pure policy
  up to 2800, then the network's own search.
* **Human** – the single most likely human move, never vetoed. The purest Maia-style imitation,
  typical inaccuracies and blunders included.
* **Sample** – samples from the human move distribution (`Temperature`, `TopP`), vetoed by the
  blunder check if Stockfish is available. Gives variety; good as a training partner.
* **Search** – the network's own PUCT tree search (`Nodes`), no Stockfish.

## Quick start

```bash
pip install -r requirements.txt            # chess, numpy, torch

# ask the engine about a position
python -m trick_engine.engine --fen "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3" \
       --elo 2750 --style Carlsen

# run it as a UCI engine (point your GUI at trick-engine.bat on Windows, trick-engine.sh elsewhere)
python -m trick_engine.uci
```

UCI options:

| Option | Default | Meaning |
|---|---|---|
| `UCI_Elo` | 2700 | 1000–3200: the strength target (blunder-check margin and depth) and the human rating it imitates (style buckets <1800 … 2800+) |
| `OpponentElo` | 0 | rating of the opponent it believes it faces (0 = same) |
| `Style` | Generic | one of the trained players: Aronian, Carlsen, Caruana, Ding, Duda, Euwe, Firouzja, Fischer, Giri, Ivanchuk, Karpov, Kasparov, Korchnoi, Kosteniuk, Kramnik, Krush, Le, Morphy, Nakamura, Navara, Nepomniachtchi, Petrosian, Smyslov, So, Spassky, Svidler, Tal, Topalov, VachierLagrave |
| `Mode` | Auto | Auto / Human / Sample / Search |
| `Temperature` | 100 | Sample mode, in hundredths (100 = the model's own distribution) |
| `TopP` | 95 | Sample mode nucleus cut, percent |
| `Nodes` | 400 | node budget for explicit Search mode (Auto takes it from the Elo); time controls from `go` always cap the search |
| `Threads` | 1 | torch CPU threads, and Stockfish threads for the blunder check |
| `BlunderCheck` | true | use Stockfish to veto moves (Auto and Sample modes) |
| `StockfishPath` | auto | path to Stockfish; `auto` searches PATH, `bin/`, the folder itself and common install locations |
| `WeightsFile` | weights/trick.pt | network to load |

## Training your own

```bash
scripts/fetch_data.sh                                    # ~90k GM games (29 players) into data/raw
python -m trick_engine.preprocess --pgn-dir data/raw --out data/processed
python -m trick_engine.train --data data/processed --out runs/gm --steps 24000 --batch-size 256
python -m trick_engine.evaluate --weights runs/gm/best.pt --data data/processed/val
cp runs/gm/best.pt weights/trick.pt
```

On a GPU go bigger — the shipped net is deliberately small because it was trained on 4 CPU cores:

```bash
python -m trick_engine.train --data data/processed --out runs/big \
       --blocks 12 --channels 128 --cond-dim 128 --batch-size 1024 --lr 2e-3 --steps 100000 --workers 4
```

More data helps more than anything else. Any PGN dropped into `data/raw/` is used:

* **Lichess Elite Database** (all lichess games with both players 2400+ / 2500+) — the closest
  public thing to the data Maia-2 was trained on at the top end;
* **TWIC** (The Week in Chess) weekly OTB archives — classical GM games with FIDE ratings;
* your own collections.

Useful preprocess flags: `--min-elo 2500` (keep only moves made by 2500+ players or by style
players), `--no-styles`, `--style-share` (how dominant a player must be in a file to become a
style), `--min-ply`.

## Calibrating the Elo scale

Stockfish accepts `UCI_Elo` from 1320 to 3190, so it can be used as a measuring stick:

```bash
python -m trick_engine.match --opponent /path/to/stockfish --opponent-elo 3000 --elo 3000 --games 40
```

About 50% means the setting matches its label. If Trick scores too high at some Elo, raise the
margin for that Elo in `GUARD_MARGIN_POINTS`; if it scores too low, lower the margin or raise the
depth. (`BASE_SEARCH_NODES` / `ELO_PER_DOUBLING` only matter when no Stockfish is available.) Stockfish's own Elo scale is
calibrated at specific time controls, so treat the result as an approximation.

## Tests

```bash
python -m unittest discover -s tests -v
```

The tests check move-table round trips on >10k legal moves, colour symmetry of the encoding,
en-passant planes, and — most important — that the rows written by the preprocessor are
byte-identical to what the engine encodes at inference time.

## Results of the shipped weights

See [`weights/RESULTS.md`](weights/RESULTS.md) for the measured move-matching accuracy and
match results of `weights/trick.pt`.

## Data credit

Default training data: [Dragjon/chessdatabase](https://github.com/Dragjon/chessdatabase) (MIT),
which collects player files from pgnmentor.com. The data itself is not committed here.
