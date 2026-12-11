"""Skill (Elo) and style (player identity) conditioning, in the spirit of Maia-2.

The network is told *who* is moving: the mover's rating bucket, the opponent's
rating bucket and, when known, which grandmaster is playing. At inference you
pick the rating and style the engine should imitate.
"""
from __future__ import annotations

import re
from bisect import bisect_right

import numpy as np

# Bucket 0 = unknown rating. Buckets 1.. are [<1800, 1800-1999, ..., 2800+].
ELO_EDGES = (1800, 2000, 2200, 2300, 2400, 2500, 2600, 2700, 2800)
NUM_ELO_BUCKETS = len(ELO_EDGES) + 2
GENERIC_STYLE = 0

# Playing-strength range exposed to users. Human data stops around 2880 (top of the
# training set), so above HUMAN_ELO_CEILING the engine keeps the 2800+ human policy
# and adds policy-guided search whose size grows with the requested Elo.
MIN_ELO = 1000
MAX_ELO = 3200
HUMAN_ELO_CEILING = ELO_EDGES[-1]  # 2800

# Search nodes per move for Elo above the ceiling: doubles every ELO_PER_DOUBLING.
# NOT CALIBRATED: these are starting values. Calibrate with trick_engine.match against
# Stockfish UCI_Elo (valid 1320..3190) and adjust the two constants below.
BASE_SEARCH_NODES = 32       # at HUMAN_ELO_CEILING + ELO_PER_DOUBLING
ELO_PER_DOUBLING = 70.0      # 2870 -> 32, 3010 -> 128, 3150 -> 512, 3200 -> ~840 nodes


def clamp_elo(elo: int) -> int:
    return max(MIN_ELO, min(MAX_ELO, int(elo)))


def search_nodes_for_elo(elo: int) -> int:
    """0 = pure human policy (no search); otherwise the node budget for this Elo."""
    elo = clamp_elo(elo)
    if elo <= HUMAN_ELO_CEILING:
        return 0
    doublings = (elo - HUMAN_ELO_CEILING) / ELO_PER_DOUBLING - 1.0
    return max(2, int(round(BASE_SEARCH_NODES * 2.0 ** doublings)))


def elo_bucket(elo: int) -> int:
    if elo is None or elo <= 0:
        return 0
    return 1 + bisect_right(ELO_EDGES, int(elo))


def elo_buckets(elos: np.ndarray) -> np.ndarray:
    elos = np.asarray(elos).astype(np.int64)
    out = 1 + np.searchsorted(np.asarray(ELO_EDGES), elos, side="right")
    out[elos <= 0] = 0
    return out


def bucket_label(bucket: int) -> str:
    if bucket == 0:
        return "unknown"
    lo = ELO_EDGES[bucket - 2] if bucket >= 2 else None
    hi = ELO_EDGES[bucket - 1] if bucket - 1 < len(ELO_EDGES) else None
    if lo is None:
        return f"<{hi}"
    if hi is None:
        return f"{lo}+"
    return f"{lo}-{hi - 1}"


def parse_elo(value: str | None) -> int:
    if not value:
        return 0
    try:
        elo = int(value.strip())
    except ValueError:
        return 0
    return elo if 100 <= elo <= 3500 else 0


def name_key(name: str | None) -> str | None:
    """Normalise 'Carlsen,Magnus' / 'Carlsen, M.' / 'Magnus Carlsen' to 'carlsen:m'."""
    if not name:
        return None
    name = name.strip()
    if not name or name == "?":
        return None
    if "," in name:
        surname, given = name.split(",", 1)
    else:
        parts = name.split()
        if len(parts) > 1:
            given, surname = parts[0], " ".join(parts[1:])
        else:
            surname, given = name, ""
    surname = re.sub(r"[^a-z]", "", surname.lower())
    given = re.sub(r"[^a-z]", "", given.lower())
    if not surname:
        return None
    return f"{surname}:{given[:1]}"
