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

## Strength vs Stockfish 16 (`UCI_Elo` limited, 0.1 s per move, Trick 1 CPU thread)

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

The games are in `matches/`.
