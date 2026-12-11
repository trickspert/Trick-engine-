"""Board and move encoding shared by preprocessing, training and inference.

Everything is expressed from the point of view of the side to move: when Black
is to move the board is mirrored vertically and the colours are swapped, so the
network always "plays White". This halves what the network has to learn.

Position input  : HISTORY boards x 12 piece planes + AUX_PLANES = NUM_PLANES planes of 8x8.
Move output     : NUM_MOVES (1858) logits, one per from/to/underpromotion triple.

Storage format (compact, used on disk):
    packed boards : uint8 (HISTORY, 32)  -- 64 piece codes, two 4-bit codes per byte
    aux           : uint8 (4,)           -- castling bits, ep file, side, halfmove clock
Piece codes: 0 empty, 1..6 own P N B R Q K, 7..12 opponent P N B R Q K
(on disk the codes are already oriented to the side to move).
"""
from __future__ import annotations

from collections.abc import Sequence

import chess
import numpy as np

HISTORY = 8
PIECE_PLANES = 12
AUX_PLANES = 8
NUM_PLANES = HISTORY * PIECE_PLANES + AUX_PLANES  # 104
PACKED_BYTES = 32
AUX_BYTES = 4

_RAYS = [(0, 1), (0, -1), (1, 0), (-1, 0), (1, 1), (1, -1), (-1, 1), (-1, -1)]
_KNIGHT = [(1, 2), (2, 1), (2, -1), (1, -2), (-1, -2), (-2, -1), (-2, 1), (-1, 2)]
_UNDERPROMOTIONS = (chess.KNIGHT, chess.BISHOP, chess.ROOK)


def _build_move_table() -> list[tuple[int, int, int | None]]:
    moves: list[tuple[int, int, int | None]] = []
    for sq in range(64):
        f, r = chess.square_file(sq), chess.square_rank(sq)
        for df, dr in _RAYS:
            for k in range(1, 8):
                nf, nr = f + df * k, r + dr * k
                if not (0 <= nf < 8 and 0 <= nr < 8):
                    break
                moves.append((sq, chess.square(nf, nr), None))
        for df, dr in _KNIGHT:
            nf, nr = f + df, r + dr
            if 0 <= nf < 8 and 0 <= nr < 8:
                moves.append((sq, chess.square(nf, nr), None))
    # Queen promotions share the plain 7th->8th rank move; underpromotions get their own slots.
    for f in range(8):
        for df in (-1, 0, 1):
            nf = f + df
            if 0 <= nf < 8:
                for piece in _UNDERPROMOTIONS:
                    moves.append((chess.square(f, 6), chess.square(nf, 7), piece))
    return moves


MOVES = _build_move_table()
NUM_MOVES = len(MOVES)  # 1858
MOVE_INDEX = {m: i for i, m in enumerate(MOVES)}

# Swap own/opponent piece codes (used when orienting for Black).
_SWAP = np.array([0, 7, 8, 9, 10, 11, 12, 1, 2, 3, 4, 5, 6], dtype=np.uint8)
_PIECE_IDS = np.arange(1, 13, dtype=np.uint8)


# --------------------------------------------------------------------------- moves
def move_to_index(move: chess.Move, turn: chess.Color) -> int:
    """Policy index of a real-board move played by `turn`; -1 if not encodable."""
    fr, to = move.from_square, move.to_square
    if turn == chess.BLACK:
        fr, to = chess.square_mirror(fr), chess.square_mirror(to)
    promo = move.promotion if move.promotion in _UNDERPROMOTIONS else None
    return MOVE_INDEX.get((fr, to, promo), -1)


def index_to_move(index: int, board: chess.Board) -> chess.Move:
    """Real-board move for policy `index` in `board` (adds queen promotion when needed)."""
    fr, to, promo = MOVES[index]
    if board.turn == chess.BLACK:
        fr, to = chess.square_mirror(fr), chess.square_mirror(to)
    if promo is None and board.piece_type_at(fr) == chess.PAWN and chess.square_rank(to) in (0, 7):
        promo = chess.QUEEN
    return chess.Move(fr, to, promo)


def legal_move_indices(board: chess.Board) -> tuple[list[chess.Move], np.ndarray]:
    moves = list(board.legal_moves)
    idx = np.fromiter((move_to_index(m, board.turn) for m in moves), dtype=np.int64, count=len(moves))
    return moves, idx


# --------------------------------------------------------------------------- boards
def absolute_codes(board: chess.Board) -> np.ndarray:
    """64 piece codes in absolute frame: 1..6 white P..K, 7..12 black P..K."""
    codes = np.zeros(64, dtype=np.uint8)
    for color, offset in ((chess.WHITE, 0), (chess.BLACK, 6)):
        for pt in range(1, 7):
            for sq in chess.scan_forward(board.pieces_mask(pt, color)):
                codes[sq] = pt + offset
    return codes


def orient(history: np.ndarray, turn: chess.Color) -> np.ndarray:
    """Orient (H, 64) absolute codes to the side to move (own pieces = 1..6)."""
    if turn == chess.WHITE:
        return history
    flipped = history.reshape(-1, 8, 8)[:, ::-1, :].reshape(-1, 64)
    return _SWAP[flipped]


def pack(codes: np.ndarray) -> np.ndarray:
    return (codes[..., 0::2] | (codes[..., 1::2] << 4)).astype(np.uint8)


def unpack(packed: np.ndarray) -> np.ndarray:
    out = np.empty(packed.shape[:-1] + (64,), dtype=np.uint8)
    out[..., 0::2] = packed & 0x0F
    out[..., 1::2] = packed >> 4
    return out


def aux_features(board: chess.Board) -> np.ndarray:
    turn = board.turn
    castle = (
        int(board.has_kingside_castling_rights(turn))
        | int(board.has_queenside_castling_rights(turn)) << 1
        | int(board.has_kingside_castling_rights(not turn)) << 2
        | int(board.has_queenside_castling_rights(not turn)) << 3
    )
    ep = 8
    if board.ep_square is not None and board.has_legal_en_passant():
        ep = chess.square_file(board.ep_square)
    return np.array([castle, ep, int(turn == chess.BLACK), min(board.halfmove_clock, 255)], dtype=np.uint8)


def stack_history(history: Sequence[np.ndarray]) -> np.ndarray:
    """(H, 64) array from up to HISTORY absolute boards, newest first, zero padded."""
    arr = np.zeros((HISTORY, 64), dtype=np.uint8)
    n = min(len(history), HISTORY)
    for i in range(n):
        arr[i] = history[i]
    return arr


def encode_board(board: chess.Board) -> tuple[np.ndarray, np.ndarray]:
    """Packed (HISTORY, 32) boards and (4,) aux for `board`, using its move stack as history."""
    history = []
    b = board.copy(stack=True)
    for _ in range(HISTORY):
        history.append(absolute_codes(b))
        if not b.move_stack:
            break
        b.pop()
    return pack(orient(stack_history(history), board.turn)), aux_features(board)


# --------------------------------------------------------------------------- planes
def planes_from_packed(packed: np.ndarray, aux: np.ndarray) -> np.ndarray:
    """(N, H, 32) packed boards + (N, 4) aux -> float32 (N, NUM_PLANES, 8, 8)."""
    n = packed.shape[0]
    codes = unpack(np.asarray(packed))  # (N, H, 64)
    onehot = codes[..., None] == _PIECE_IDS  # (N, H, 64, 12)
    out = np.zeros((n, NUM_PLANES, 8, 8), dtype=np.float32)
    out[:, : HISTORY * PIECE_PLANES] = onehot.transpose(0, 1, 3, 2).reshape(n, HISTORY * PIECE_PLANES, 8, 8)
    aux = np.asarray(aux)
    base = HISTORY * PIECE_PLANES
    for bit in range(4):
        out[:, base + bit] = ((aux[:, 0] >> bit) & 1).astype(np.float32)[:, None, None]
    out[:, base + 4] = aux[:, 2].astype(np.float32)[:, None, None]
    out[:, base + 5] = (aux[:, 3].astype(np.float32) / 100.0)[:, None, None]
    has_ep = aux[:, 1] < 8
    rows = np.nonzero(has_ep)[0]
    # After orientation the side to move captures "upwards": ep target square is on rank 6 (index 5).
    out[rows, base + 6, 5, aux[rows, 1]] = 1.0
    out[:, base + 7] = 1.0
    return out


def board_planes(board: chess.Board) -> np.ndarray:
    packed, aux = encode_board(board)
    return planes_from_packed(packed[None], aux[None])[0]
