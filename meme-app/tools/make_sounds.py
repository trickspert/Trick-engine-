"""Synthesize the app's sound effects into res/raw (16-bit mono WAV, 22.05 kHz).

Run: python3 tools/make_sounds.py   (from meme-app/)
All sounds are generated here; nothing is sampled from the reference clips.
"""
import os
import wave

import numpy as np

SR = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "res", "raw")
rng = np.random.default_rng(7)


def t_axis(sec):
    return np.arange(int(SR * sec)) / SR


def env(n, attack=0.005, release=None, curve=3.0):
    t = np.linspace(0, 1, n)
    e = (1 - t) ** curve if release is None else np.exp(-t * release)
    a = int(SR * attack)
    if a > 0:
        e[:a] *= np.linspace(0, 1, a)
    return e


def lowpass(x, alpha):
    y = np.empty_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc += alpha * (v - acc)
        y[i] = acc
    return y


def save(name, x, gain=0.9):
    x = np.asarray(x, dtype=np.float64)
    x = x / (np.max(np.abs(x)) + 1e-9) * gain
    data = (x * 32767).astype("<i2").tobytes()
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(data)


def laser():
    t = t_axis(0.42)
    f = 1900 * np.exp(-t * 7) + 180
    ph = 2 * np.pi * np.cumsum(f) / SR
    x = np.sign(np.sin(ph)) * 0.35 + np.sin(ph * 2.01) * 0.4 + np.sin(ph * 0.5) * 0.3
    x += rng.normal(0, 0.15, len(t))
    return x * env(len(t), 0.003, curve=1.6)


def boom():
    t = t_axis(0.7)
    n = lowpass(rng.normal(0, 1, len(t)), 0.08)
    sub = np.sin(2 * np.pi * np.cumsum(90 * np.exp(-t * 5) + 35) / SR)
    return (n * 1.4 + sub) * env(len(t), 0.002, release=7)


def move():
    t = t_axis(0.09)
    x = np.sin(2 * np.pi * 900 * t) * 0.5 + lowpass(rng.normal(0, 1, len(t)), 0.5)
    return x * env(len(t), 0.001, release=55)


def capture():
    t = t_axis(0.16)
    x = np.sin(2 * np.pi * 520 * t) * 0.6 + lowpass(rng.normal(0, 1, len(t)), 0.35) * 1.2
    return x * env(len(t), 0.001, release=30)


def roar():
    t = t_axis(1.5)
    f = 70 + 25 * np.sin(2 * np.pi * 3 * t) + 40 * np.exp(-((t - 0.35) ** 2) / 0.05)
    ph = 2 * np.pi * np.cumsum(f) / SR
    saw = (ph / (2 * np.pi)) % 1.0 * 2 - 1
    growl = saw * (0.6 + 0.4 * np.sin(2 * np.pi * 28 * t))
    n = lowpass(rng.normal(0, 1, len(t)), 0.12)
    x = growl + n * 0.9
    e = np.minimum(1, t / 0.15) * np.exp(-np.maximum(0, t - 0.6) * 3.5)
    return lowpass(x * e, 0.35)


def flap():
    t = t_axis(0.35)
    n = lowpass(rng.normal(0, 1, len(t)), 0.06)
    e = np.sin(np.pi * np.clip(t / 0.35, 0, 1)) ** 2
    return n * e


def fire():
    t = t_axis(0.9)
    n = lowpass(rng.normal(0, 1, len(t)), 0.25)
    crack = (rng.random(len(t)) > 0.996) * rng.normal(0, 3, len(t))
    e = np.minimum(1, t / 0.08) * np.exp(-t * 3)
    return (n + crack) * e


def notes(freqs, dur, decay):
    out = []
    for f in freqs:
        t = t_axis(dur)
        x = np.sin(2 * np.pi * f * t) + 0.35 * np.sin(4 * np.pi * f * t) + 0.15 * np.sign(np.sin(2 * np.pi * f * t))
        out.append(x * env(len(t), 0.004, release=decay))
    return np.concatenate(out)


def win():
    return notes([523, 659, 784, 1047, 1319], 0.14, 6)


def lose():
    return notes([392, 330, 262, 196, 131], 0.2, 4)


def charge():
    t = t_axis(0.55)
    f = 200 + 1600 * (t / 0.55) ** 2
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) * (0.4 + 0.6 * np.sin(2 * np.pi * 30 * t))
    return x * np.minimum(1, t / 0.05)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    # laser.wav and move.wav come from the reference clip: see tools/cut_clip_sounds.py
    for name, fn in [("boom", boom), ("capture", capture),
                     ("roar", roar), ("flap", flap), ("fire", fire), ("win", win),
                     ("lose", lose), ("charge", charge)]:
        save(name, fn())
        print("wrote", name)
