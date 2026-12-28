"""Measures the beating of the two notes in the rendered match.mp3 against `wobble` in score.json.

uv run --with numpy --with scipy python tool/proof/check_wobble.py
"""

import json
import subprocess
import sys
from pathlib import Path

import numpy as np
from scipy.signal import butter, sosfiltfilt

WEB = Path(__file__).resolve().parents[2]
RATE, NOTE = 48_000, 440 * 2 ** (-7 / 12)
OFF = 0.5
"""How far, in beats a second, a measured wobble may be from the written one."""

score = json.loads((WEB / "src/score.json").read_text())
cues = next(step for step in score["steps"] if step["id"] == "match")["cues"]
beat = 60 / score["bpm"]
raw = subprocess.run(
    ["ffmpeg", "-v", "error", "-i", str(WEB / "public/music/match.mp3"), "-ac", "1", "-ar", str(RATE), "-f", "f32le", "-"],
    capture_output=True, check=True,
).stdout
sound = np.frombuffer(raw, "<f4")
around = sosfiltfilt(butter(4, [NOTE - 14, NOTE + 14], "bandpass", fs=RATE, output="sos"), sound)
time = np.arange(len(sound)) / RATE
loud = np.abs(sosfiltfilt(butter(4, 14, fs=RATE, output="sos"), around * np.exp(-2j * np.pi * NOTE * time)))

names, failed = list(score["wobble"]), False
for name, following in zip(names, [*names[1:], None]):
    since = score["lead"] + cues[name] * beat + 0.12
    until = score["lead"] + cues[following] * beat - 0.05 if following else since + 3
    part = loud[(time >= since) & (time < until)]
    wanted = score["wobble"][name]
    depth = 1 - part.min() / part.max()
    if wanted == 0:
        calm = part[-RATE // 2 :]
        ok, say = part[: RATE // 10].mean() > 0.6 * part.max() and calm.std() / calm.mean() < 0.12, "together and steady"
    else:
        # Best |cos| at any speed and phase: too few turns fit in a turn of the peg for a spectrum.
        moments = np.arange(len(part))[::240] / RATE
        seen = part[::240] / part.max()
        fits = [(np.abs(np.abs(np.cos(np.pi * (speed * moments + shift))) - seen).mean(), speed) for speed in np.arange(0.2, 9, 0.1) for shift in np.arange(0, 1, 0.05)]
        found = min(fits)[1]
        ok, say = abs(found - wanted) <= OFF, f"{found:.1f} a second"
    failed |= not ok
    print(f"{'ok  ' if ok else 'FAIL'} {name}: written {wanted}, measured {say}, depth {depth:.0%}")
sys.exit(failed)
