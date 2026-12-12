"""Cut the laser and move sounds out of the reference clip (clip 1, the Levy laser video).

Usage: python3 tools/cut_clip_sounds.py <clip.mp4>      (needs ffmpeg)
Writes res/raw/laser.wav and res/raw/move.wav. The clip's audio is silent between effects,
so each effect is cut at a known time and trimmed to where it is audible.
"""
import os
import subprocess
import sys
import tempfile
import wave

import numpy as np

OUT = os.path.join(os.path.dirname(__file__), "..", "res", "raw")
CUTS = [("laser", 3.58, 4.15), ("move", 4.50, 4.72)]


def main(clip):
    with tempfile.TemporaryDirectory() as d:
        wav = os.path.join(d, "a.wav")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", clip, "-vn", "-ac", "1", "-ar", "44100", wav], check=True)
        w = wave.open(wav)
        sr = w.getframerate()
        x = np.frombuffer(w.readframes(w.getnframes()), "<i2").astype(float) / 32768
    for name, t0, t1 in CUTS:
        seg = x[int(t0 * sr):int(t1 * sr)].copy()
        idx = np.where(np.abs(seg) > 0.004)[0]
        pad = int(0.01 * sr)
        seg = seg[max(0, idx[0] - pad):idx[-1] + pad]
        f = int(0.004 * sr)
        seg[:f] *= np.linspace(0, 1, f)
        fo = int(0.03 * sr)
        seg[-fo:] *= np.linspace(1, 0, fo)
        seg = seg / np.max(np.abs(seg)) * 0.95
        seg = seg[::2]
        with wave.open(os.path.join(OUT, name + ".wav"), "wb") as o:
            o.setnchannels(1)
            o.setsampwidth(2)
            o.setframerate(sr // 2)
            o.writeframes((seg * 32767).astype("<i2").tobytes())
        print("wrote", name, round(len(seg) / (sr / 2), 3), "s")


if __name__ == "__main__":
    main(sys.argv[1])
