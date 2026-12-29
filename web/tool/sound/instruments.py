"""The instruments of this story that no catalogue has ready: a string that lost its tension, the note the phone makes,
and the drums of a roda de samba, put together from recorded and designed parts."""

from functools import lru_cache

import numpy as np
from kit import RATE, note, take
from scipy.signal import butter, resample_poly, sosfilt

gain = lambda db: 10 ** (db / 20)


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


def cut(sound, seconds, fall=0.03):
    sound = sound[: round(seconds * RATE)].copy()
    tail = min(len(sound), round(fall * RATE))
    sound[-tail:] *= np.linspace(1, 0, tail)[:, None]
    return sound


def onset(sound):
    """Without the silence a take starts with, so that parts put together strike as one."""
    size = np.abs(sound).max(axis=1)
    return sound[max(0, int(np.argmax(size > size.max() * 0.1)) - 24) :]


def together(*parts):
    mix = np.zeros((max(len(part) for part, _ in parts), 2))
    for part, db in parts:
        mix[: len(part)] += part * gain(db)
    return mix


def tuned(name, up, down, seed=0):
    """A take, `up/down` times as high."""
    return onset(resample_poly(take(name, seed=seed), down, up, axis=0))


def surdo(stroke):
    """The heart of samba. Its open stroke is the second beat of the bar, the first is held shut with the hand."""
    if stroke == "o":
        return cut(tuned("tom/floor", 1, 1), 0.16, 0.08) * gain(-3)
    size = round(1.1 * RATE)
    time = np.arange(size) / RATE
    glide = 2 * np.pi * np.cumsum(68 + 16 * np.exp(-time * 22)) / RATE
    body = (np.sin(glide) + 0.5 * np.sin(glide * 2.02) * np.exp(-time * 5) + 0.12 * np.sin(glide * 3.1) * np.exp(-time * 9)) * np.exp(-time * 4.2)
    body *= np.minimum(1, time / 0.003) * np.minimum(1, (size / RATE - time) / 0.1)
    return together((np.stack([body, body], axis=1) * 0.5, 0), (tuned("tom/floor", 1, 1), -7))


def tamborim(stroke, seed=0):
    """A hand-wide drum with a tight skin, hit with a rod: high, dry, gone at once."""
    return cut(together((tuned("bongo/high", 7, 4, seed), 0), (onset(take("rim/click", seed=seed)), -9)), 0.13, 0.07)


def pandeiro(stroke, seed=0):
    jingle = onset(take("tambourine/shake", seed=seed))
    if stroke == "j":
        return cut(jingle, 0.1, 0.06) * gain(-5)
    if stroke == "s":
        return together((cut(onset(take("tambourine/hit", seed=seed)), 0.2, 0.1), 1), (cut(tuned("conga/muted", 3, 2, seed), 0.12), 2))
    thumb = tuned("conga/open", 3, 4, seed)
    return together((cut(thumb, 0.4 if stroke == "T" else 0.1, 0.08), 0), (cut(jingle, 0.09, 0.05), -7))


def ganza(stroke, seed=0):
    return cut(onset(take("shaker/tick", seed=seed)), 0.14, 0.08)


@lru_cache
def cuica(*bends, seconds=0.5):
    """The drum that talks: a stick rubbed under the skin and a finger that bends its voice. `bends` are (second, hertz)."""
    time = np.arange(round(seconds * RATE)) / RATE
    moments, pitches = zip(*bends)
    pitch = np.exp(np.interp(time, moments, np.log(pitches)))
    rub = 1 + 0.012 * np.sin(2 * np.pi * 31 * time)
    phase = 2 * np.pi * np.cumsum(pitch * rub) / RATE
    voice = sum(np.sin(phase * n) / n**1.3 for n in range(1, 9))
    skin = sosfilt(butter(2, [260, 1900], "bandpass", fs=RATE, output="sos"), voice)
    grit = sosfilt(butter(2, [900, 3200], "bandpass", fs=RATE, output="sos"), np.random.default_rng(5).normal(size=len(time))) * (0.5 + 0.5 * np.sin(phase))
    shape = np.minimum(1, time / 0.018) * np.minimum(1, (seconds - time) / 0.09)
    wave = (skin + 0.25 * grit) * shape
    wave *= 0.3 / np.abs(wave).max()
    return np.stack([wave, wave], axis=1)
