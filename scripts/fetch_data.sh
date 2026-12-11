#!/usr/bin/env bash
# Download the grandmaster PGN collection used to train the shipped weights
# (29 GMs / super-GMs, ~90k games, sourced from pgnmentor.com, MIT-licensed repo).
# Drop any extra PGN files (TWIC, Lichess elite database, your own) into data/raw/ too.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p data/raw
if [ ! -d data/raw/chessdatabase/.git ]; then
  git clone --depth 1 https://github.com/Dragjon/chessdatabase data/raw/chessdatabase
else
  git -C data/raw/chessdatabase pull --ff-only
fi
find data/raw -name '*.pgn' | wc -l | xargs echo "PGN files:"
