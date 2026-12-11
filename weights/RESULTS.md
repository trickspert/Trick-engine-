# Results for `weights/trick.pt`

Network: 6 residual blocks x 64 channels, 4.67M parameters, 30 styles.
Training: 24,000 steps x 256 positions (about 0.9 epoch) on 6,825,500 positions from
80,422 unique GM games (Dragjon/chessdatabase, 29 player files). CPU only (4 cores), about 95 min.

## Move matching (held-out games, 136,495 positions)

| Group | Top-1 | Top-3 |
|---|---|---|
| All | 41.8% | 68.6% |
| Mover 2700-2799 | 41.9% | 68.9% |
| Mover 2800+ | 41.7% | 69.5% |
| Positions by style players, with style | 42.0% | 68.7% |
| Same positions, style set to Generic | 42.0% | - |

Full per-bucket and per-player table: `eval.json`. For reference, the published Maia models
report roughly 51-53% top-1, trained on millions of games with larger networks.

**Style conditioning does not help yet** (42.0% with style vs 42.0% as Generic). With 34k-226k
positions per player and this network size, it has not learned distinct player styles.

## Strength without the blunder check (policy only / own search)

Stockfish 16, `UCI_Elo` limited, 0.1 s per move, Trick on 1 CPU thread.

| Trick setting | Stockfish `UCI_Elo` | Games | Trick score |
|---|---|---|---|
| 2800, Auto = pure policy | 2800 | 20 | 0.5 |
| 3000, Auto = policy + 116-node search | 3000 | 12 | 0.5 |
| 3200, Auto = policy + 840-node search | 3190 | 8 | 0.0 |

The `UCI_Elo` setting selects the *style of a player at that rating*. It is **not** the
engine's playing strength. One 2800 game analysed with Stockfish (depth 12): average loss
39 centipawns per Trick move, worst moves -361 and -328 cp (tactical oversights). That is
typical of a move-imitation network without real search. The rough estimate is about
2100-2300 on Stockfish's scale at this time control, with wide error bars (few games).
The search above 2800 adds little, because the value head is weak (59% result accuracy)
and the Python search is slow.

The games are in `matches/policy_only/`.

## Strength with the Stockfish blunder check (Auto mode, current default)

Opponent: Stockfish 16 with `UCI_Elo` set to the same number, 0.1 s per move. Trick's blunder
check: Stockfish 16, 1 thread, depth and margin from `GUARD_*_POINTS`. 12 games per level.

| Trick `UCI_Elo` | Stockfish `UCI_Elo` | Score | Trick played the net's top-1 human move | top-3 |
|---|---|---|---|---|
| 1800 | 1800 | 6.0 / 12 (50%) | 93.2% | 99.0% |
| 2400 | 2400 | 7.0 / 12 (58%) | 80.5% | 93.7% |
| 2800 | 2800 | 7.0 / 12 (58%) | 70.7% | 89.0% |
| 3000 | 3000 | 6.0 / 12 (50%) | 72.2% | 87.4% |
| 3200 | 3190 | 6.0 / 12 (50%) | 65.2% | 85.0% |

Margins used: 1800 = 16, 2400 = 7, 2800 = 3.5, 3000 = 3, 3200 = 1.5 win-% points.
The first round used 9 at 2400 and 5 at 2800 and scored 4.5/12 and 4.0/12, so those two were
tightened. The 3000 and 3200 rows come from that first round, where their margins were the same.

How to read this:
* With 12 games per level the error bar is roughly +/-100 Elo, so these numbers only show that
  the labels are in the right range, not that they are exact.
* Stockfish's `UCI_Elo` scale is calibrated at longer time controls than 0.1 s per move, and the
  matches ran 2-3 at a time on 4 cores. Treat the labels as "about as strong as Stockfish set to
  the same Elo under these conditions", not as FIDE ratings.
* Most moves are still the network's own human choice. The share goes down as the Elo goes up,
  because the veto gets stricter: 93% at 1800, 65% at 3200.

Games: `matches/guarded/`.
