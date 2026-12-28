"""Every recorded sound and instrument the soundtrack uses. The only file that knows where sounds come from.

`thump/door`            a design of earshot's catalogue (earshot sounds --search WORDS)
`uisfx:organic/send`    a CC0 interface cue bundled with Clipwing's real-sfx (scripts/search.py --uisfx)
`file:sounds/tide.wav`  a recording chosen with real-sfx's search.py, copied into the project with its licence noted
"""

import hashlib
import json
import os
from pathlib import Path

import numpy as np
import pyloudnorm
import soundfile
from earshot.sounds import registry
from scipy.signal import resample_poly

RATE = 48_000
HERE = Path(__file__).parent
CACHE = Path.home() / ".cache/build-landing-scrolable/takes"
UISFX = Path(os.environ.get("UISFX", Path.home() / ".claude/skills/real-sfx/vendor/node_modules/uisfx/sounds"))
LOUDNESS = -18.0


def take(name: str, seed: int = 0, **request) -> np.ndarray:
    """One stereo take, (samples, 2). All come equally loud, so a mix only says how much louder or softer."""
    key = hashlib.sha1(json.dumps([name, seed, request, LOUDNESS], sort_keys=True).encode()).hexdigest()[:16]
    file = CACHE / f"{key}.npy"
    if file.exists():
        return np.load(file)
    source, _, path = name.partition(":")
    if source in ("uisfx", "file") and path:
        sound = recording(source, path)
    else:
        sound, _ = registry.render(name, seed=seed, lufs=LOUDNESS, **request)
    if sound.ndim == 1:
        sound = np.stack([sound, sound], axis=1)
    CACHE.mkdir(parents=True, exist_ok=True)
    sound = sound.astype(np.float32)
    partial = CACHE / f"{key}.{os.getpid()}.npy"
    np.save(partial, sound)
    partial.replace(file)
    return sound


def recording(source: str, path: str) -> np.ndarray:
    if source == "uisfx":
        file = next(iter(sorted(UISFX.glob(f"{path}.*"))), None)
        if not file:
            raise SystemExit(f"No {path} in {UISFX}. Install real-sfx's cues: python scripts/setup.py init --uisfx")
    else:
        file = HERE / path
    sound, rate = soundfile.read(file, always_2d=True)
    if rate != RATE:
        sound = resample_poly(sound, RATE, rate, axis=0)
    sound = np.repeat(sound, 2, axis=1) if sound.shape[1] == 1 else sound[:, :2]
    # The meter needs 0.4 s, so a short one is measured with silence after it.
    padded = np.pad(sound, ((0, max(0, RATE // 2 - len(sound))), (0, 0)))
    return sound * 10 ** ((LOUDNESS - pyloudnorm.Meter(RATE).integrated_loudness(padded)) / 20)


def note(instrument: str, pitch: str) -> np.ndarray:
    """A struck or plucked note. Low ones are the octave above at half speed: earshot takes a note under
    128 Hz for a MIDI number and refuses it."""
    name, octave = pitch[:-1], int(pitch[-1])
    if octave > 2:
        return take(f"note/{instrument}", pitch=pitch)
    return resample_poly(take(f"note/{instrument}", pitch=f"{name}{octave + 1}"), 2, 1, axis=0)


def hertz(pitch: str) -> float:
    names = {"C": 0, "C#": 1, "D": 2, "D#": 3, "E": 4, "F": 5, "F#": 6, "G": 7, "G#": 8, "A": 9, "A#": 10, "B": 11}
    return 440 * 2 ** ((names[pitch[:-1]] + 12 * int(pitch[-1]) - 57) / 12)


def slack(instrument: str, pitch: str, cents: float, droop: float = 0.0, shake: float = 0.0) -> np.ndarray:
    """A note of a string that lost its tension: `cents` off, sliding `droop` further down, trembling by `shake`."""
    sound = note(instrument, pitch)
    time = np.arange(round(len(sound) * 1.15)) / RATE
    bend = cents - droop * (1 - np.exp(-time * 5)) + shake * np.sin(2 * np.pi * 6.5 * time) * np.exp(-time * 1.2)
    at = np.cumsum(2 ** (bend / 1200))
    at = at[at < len(sound) - 1]
    return np.stack([np.interp(at, np.arange(len(sound)), sound[:, side]) for side in (0, 1)], axis=1)


def sine(phase: np.ndarray, partials=(1.0,)) -> np.ndarray:
    """Banjen makes its notes on the phone, as sine waves. So does this, about as loud as every take."""
    wave = sum(size * np.cos(phase * n) for n, size in enumerate(partials, 1))
    return np.stack([wave, wave], axis=1) * 0.18
