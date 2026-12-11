"""Memory-mapped dataset produced by preprocess.py, decoded to tensors per batch."""
from __future__ import annotations

from pathlib import Path

import numpy as np
import torch
from torch.utils.data import DataLoader, IterableDataset, get_worker_info

from .conditioning import elo_buckets
from .encoding import planes_from_packed


class PositionArrays:
    def __init__(self, split_dir: Path):
        split_dir = Path(split_dir)
        self.dir = split_dir
        load = lambda name: np.load(split_dir / f"{name}.npy", mmap_mode="r")  # noqa: E731
        self.boards = load("boards")
        self.aux = load("aux")
        self.move = load("move")
        self.wdl = load("wdl")
        self.elo = load("elo")
        self.style = load("style")
        self.ply = load("ply")

    def __len__(self) -> int:
        return int(self.move.shape[0])

    def batch(self, idx: np.ndarray) -> dict[str, torch.Tensor]:
        idx = np.sort(idx)
        elo = np.asarray(self.elo[idx])
        buckets = elo_buckets(elo.reshape(-1)).reshape(-1, 2)
        return {
            "planes": torch.from_numpy(planes_from_packed(self.boards[idx], self.aux[idx])),
            "move": torch.from_numpy(self.move[idx].astype(np.int64)),
            "wdl": torch.from_numpy(self.wdl[idx].astype(np.int64)),
            "elo_self": torch.from_numpy(buckets[:, 0].astype(np.int64)),
            "elo_opp": torch.from_numpy(buckets[:, 1].astype(np.int64)),
            "style": torch.from_numpy(self.style[idx].astype(np.int64)),
        }


class ShuffledBatches(IterableDataset):
    """Endless (or single-pass) stream of shuffled batches; workers take disjoint slices."""

    def __init__(self, split_dir: Path, batch_size: int, seed: int, epochs: int | None = None, shuffle: bool = True):
        self.split_dir = split_dir
        self.batch_size = batch_size
        self.seed = seed
        self.epochs = epochs
        self.shuffle = shuffle
        self.arrays: PositionArrays | None = None

    def __iter__(self):
        if self.arrays is None:
            self.arrays = PositionArrays(self.split_dir)
        info = get_worker_info()
        wid, nw = (info.id, info.num_workers) if info else (0, 1)
        n = len(self.arrays)
        epoch = 0
        while self.epochs is None or epoch < self.epochs:
            order = np.random.default_rng(self.seed + epoch).permutation(n) if self.shuffle else np.arange(n)
            starts = range(0, n, self.batch_size)
            for bi, start in enumerate(starts):
                if bi % nw == wid:
                    yield self.arrays.batch(order[start : start + self.batch_size])
            epoch += 1


def make_loader(split_dir: Path, batch_size: int, seed: int = 0, workers: int = 2,
                epochs: int | None = None, shuffle: bool = True) -> DataLoader:
    ds = ShuffledBatches(split_dir, batch_size, seed, epochs, shuffle)
    return DataLoader(ds, batch_size=None, num_workers=workers, persistent_workers=workers > 0,
                      prefetch_factor=4 if workers > 0 else None)
