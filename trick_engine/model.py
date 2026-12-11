"""Policy/value residual network with skill and style conditioning.

Conditioning (mover Elo bucket, opponent Elo bucket, player style) is embedded
into one vector that modulates every residual block through FiLM
(per-channel scale and shift), so the same weights play like a 2300 or a
2800, or like a specific grandmaster.
"""
from __future__ import annotations

from dataclasses import asdict, dataclass, field

import torch
import torch.nn as nn
import torch.nn.functional as F

from .conditioning import NUM_ELO_BUCKETS
from .encoding import NUM_MOVES, NUM_PLANES


@dataclass
class ModelConfig:
    blocks: int = 6
    channels: int = 64
    cond_dim: int = 64
    se_ratio: int = 4
    policy_channels: int = 32
    value_hidden: int = 128
    num_styles: int = 1
    style_names: list[str] = field(default_factory=lambda: ["Generic"])
    input_planes: int = NUM_PLANES
    num_moves: int = NUM_MOVES
    num_elo_buckets: int = NUM_ELO_BUCKETS

    def to_dict(self) -> dict:
        return asdict(self)


class Conditioning(nn.Module):
    def __init__(self, cfg: ModelConfig):
        super().__init__()
        self.elo_self = nn.Embedding(cfg.num_elo_buckets, cfg.cond_dim)
        self.elo_opp = nn.Embedding(cfg.num_elo_buckets, cfg.cond_dim)
        self.style = nn.Embedding(cfg.num_styles, cfg.cond_dim)
        self.mlp = nn.Sequential(nn.Linear(cfg.cond_dim, cfg.cond_dim), nn.SiLU(), nn.Linear(cfg.cond_dim, cfg.cond_dim))

    def forward(self, elo_self: torch.Tensor, elo_opp: torch.Tensor, style: torch.Tensor) -> torch.Tensor:
        return self.mlp(self.elo_self(elo_self) + self.elo_opp(elo_opp) + self.style(style))


class ResBlock(nn.Module):
    def __init__(self, c: int, cond_dim: int, se_ratio: int):
        super().__init__()
        self.conv1 = nn.Conv2d(c, c, 3, padding=1, bias=False)
        self.bn1 = nn.BatchNorm2d(c)
        self.conv2 = nn.Conv2d(c, c, 3, padding=1, bias=False)
        self.bn2 = nn.BatchNorm2d(c)
        self.se = nn.Sequential(nn.Linear(c, c // se_ratio), nn.ReLU(), nn.Linear(c // se_ratio, 2 * c))
        self.film = nn.Linear(cond_dim, 2 * c)
        nn.init.zeros_(self.film.weight)
        nn.init.zeros_(self.film.bias)

    def forward(self, x: torch.Tensor, cond: torch.Tensor) -> torch.Tensor:
        y = F.relu(self.bn1(self.conv1(x)))
        y = self.bn2(self.conv2(y))
        gamma, beta = self.film(cond).chunk(2, dim=1)
        y = y * (1 + gamma[:, :, None, None]) + beta[:, :, None, None]
        w, b = self.se(y.mean(dim=(2, 3))).chunk(2, dim=1)
        y = y * torch.sigmoid(w)[:, :, None, None] + b[:, :, None, None]
        return F.relu(x + y)


class TrickNet(nn.Module):
    def __init__(self, cfg: ModelConfig):
        super().__init__()
        self.cfg = cfg
        c = cfg.channels
        self.cond = Conditioning(cfg)
        self.stem = nn.Sequential(nn.Conv2d(cfg.input_planes, c, 3, padding=1, bias=False), nn.BatchNorm2d(c), nn.ReLU())
        self.blocks = nn.ModuleList(ResBlock(c, cfg.cond_dim, cfg.se_ratio) for _ in range(cfg.blocks))
        pc = cfg.policy_channels
        self.policy_conv = nn.Sequential(nn.Conv2d(c, pc, 1, bias=False), nn.BatchNorm2d(pc), nn.ReLU())
        self.policy_fc = nn.Linear(pc * 64, cfg.num_moves)
        self.value_conv = nn.Sequential(nn.Conv2d(c, 32, 1, bias=False), nn.BatchNorm2d(32), nn.ReLU())
        self.value_fc = nn.Sequential(
            nn.Linear(32 * 64 + cfg.cond_dim, cfg.value_hidden), nn.ReLU(), nn.Linear(cfg.value_hidden, 3)
        )

    def forward(self, planes, elo_self, elo_opp, style):
        cond = self.cond(elo_self, elo_opp, style)
        x = self.stem(planes)
        for block in self.blocks:
            x = block(x, cond)
        policy = self.policy_fc(self.policy_conv(x).flatten(1))
        value = self.value_fc(torch.cat([self.value_conv(x).flatten(1), cond], dim=1))
        return policy, value  # logits over NUM_MOVES, logits over (loss, draw, win) for the mover


def save_checkpoint(path, model: TrickNet, extra: dict | None = None) -> None:
    payload = {"config": model.cfg.to_dict(), "state_dict": model.state_dict()}
    if extra:
        payload.update(extra)
    torch.save(payload, path)


def load_model(path, device: str = "cpu") -> tuple[TrickNet, dict]:
    ckpt = torch.load(path, map_location=device, weights_only=True)
    cfg = ModelConfig(**ckpt["config"])
    model = TrickNet(cfg).to(device)
    model.load_state_dict(ckpt["state_dict"])
    model.eval()
    return model, ckpt
