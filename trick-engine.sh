#!/usr/bin/env sh
# UCI launcher: point your chess GUI at this file.
cd "$(dirname "$0")" && exec python3 -m trick_engine.uci "$@"
