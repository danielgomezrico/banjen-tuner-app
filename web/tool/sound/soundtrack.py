"""A banjo, wood, wire and paper. Its four notes are the tune: heard in the cover, sour in the trouble, gone in the hush,
rebuilt one by one, and only then played. In `match` two real notes beat against each other, at the speeds of `wobble`."""

import sys
from concurrent.futures import ProcessPoolExecutor

import numpy as np
from kit import RATE, hertz, sine, slack
from mixer import BEAT, LEAD, LENGTH, SCORE, Step, faded, write_touch

TOP = "D4"
EVERY = lambda gap, since=0.0, until=16.0: list(np.arange(since, until, gap))
"""A forward roll: thumb, index, middle over the chord."""
ROLL = [0, 1, 2, 0, 1, 2, 0, 3]
CHORDS = {"G": ["G3", "B3", "D4", "G4"], "C": ["G3", "C4", "E4", "G4"]}


def roll(s, chords, start, db, gap=0.25, beats=4.0):
    for bar, chord in enumerate(chords):
        for i, beat in enumerate(EVERY(gap, 0, beats)):
            accent = 2.0 if i % 8 in (0, 3, 6) else 0
            s.play("banjo", start + bar * beats + beat, CHORDS[chord][ROLL[i % 8]], db + accent, 0.12)


def cover():
    s = Step("cover", -22)
    s.bed("forest/morning", -9, rise=0.8)
    for cue, pitch in zip(["low", "mid", "high", "top"], ["D3", "G3", "B3", TOP]):
        s.play("banjo", cue, pitch, 3)
        s.play("harp", cue, pitch, -7)
    s.line("banjo", [(4.5, "B3"), (5, "G3"), (6.5, "B3"), (7, "D4"), (7.5, "A3")], 0, -1)
    s.line("upright_bass", [(1, "G2"), (4, "E2"), (6, "D2")], 0, -4)
    s.hit("wings/flap", "bird", -11, -0.4, soft=True)
    s.hit("tick/wood", "bird", -7, -0.4)
    for start in (8, 12):
        s.line("banjo", [(0, "D3"), (0.5, "G3"), (1.5, "B3"), (2.5, "D4"), (3.25, "B3")], start, -2)
        s.line("upright_bass", [(0, "G2"), (2, "D2")], start, -6)
    return s


def sour():
    s = Step("sour", -18)
    s.bed("forest/morning", -17, until="flee")
    s.hit("whoosh/cloth", 0, -10, peak=True)
    for cue in ("strum", "again"):
        s.play("upright_bass", cue, "G2", -1)
        for i, pitch in enumerate(("G3", "B3", "D4", "G4")):
            s.play("banjo", s.cues[cue] + i * 0.03, pitch, 2)
        s.hit("clap/hands", cue, -11, 0.2)
    s.line("banjo", [(2, "G3"), (2.25, "B3"), (2.5, "D4"), (2.75, "G4")], 0, 1)
    s.silence("sour", 8)
    s.lay("note/banjo, slack", slack("banjo", TOP, -45, droop=130, shake=70), "sour", 4)
    s.hit("dial/click", "sour", -5, 0.4)
    s.hit("jump/spring", "sour", -9, 0.2)
    s.hit("pop/mouth", "hat", -6)
    s.hit("wings/flap", "flee", -6, -0.4, soft=True)
    s.lay("note/banjo, slack", slack("banjo", TOP, -120, droop=90, shake=90), "worse", 3)
    s.hit("floor/creak", "worse", -10, 0.3, soft=True)
    s.hit("cat/meow", "worse", -14, soft=True)
    s.line("pizzicato", list(zip(EVERY(1, 8), ["D3", "C#3", "D3", "G#2"] * 2)), 0, -8, hold=0.5)
    return s


def pile():
    s = Step("pile", -17)
    s.hit("land/wood", "phone", -1, 0.1)
    s.hit("thump/door", "phone", -2)
    s.play("banjo", "phone", "G#3", -2)
    climb = ["A3", "A#3", "B3", "C4", "C#4"]
    papers = ["paper/card", "flick/paper", "paper/card", "slide/paper", "paper/card"]
    for i, cue in enumerate(["account", "ad", "mic", "trial", "update"]):
        s.hit(papers[i], cue, -2, (-0.4, 0.4, 0.1, 0.5, 0.5)[i], seed=i % 3, soft=papers[i] != "paper/card", echo=-9)
        s.hit("knock/desk", cue, -5, seed=i % 3)
        s.play("pizzicato", cue, climb[i], 1)
        s.play("marimba", cue, climb[i], -2)
    s.hit("tick/metal", "needle", -9, 0.1)
    s.hit("door/creak", "groan", -5, soft=True, echo=-8)
    s.lay("note/banjo, slack", slack("banjo", TOP, -170, droop=160, shake=60), "groan", 1)
    s.line("pizzicato", [(b, "D2") for b in EVERY(1, 0, 4) + EVERY(0.5, 4, 8)], 0, -3, hold=0.4)
    s.line("pizzicato", [(b, ["D2", "D2", "D#2", "C#2"][int(b) % 4]) for b in EVERY(0.5, 0, 8)], 8, -4, hold=0.35)
    s.drum("tick/wood", EVERY(0.5, 2, 6), -12, 0.3)
    s.drum("tick/wood", EVERY(0.25, 6, 16), -13, 0.3)
    return s


def ramp(size, up, down):
    shape = np.ones(size)
    a, b = round(up * RATE), round(down * RATE)
    shape[:a] = np.sin(np.linspace(0, np.pi / 2, a)) ** 2
    shape[-b:] *= np.cos(np.linspace(0, np.pi / 2, b)) ** 2
    return shape[:, None]


def until_end(since):
    """Moments, in seconds, from a beat to the end of the step."""
    return np.arange(round((LENGTH - LEAD - since * BEAT + 0.1) * RATE)) / RATE


def hush():
    s = Step("hush", -27)
    s.silence("stop", 16)
    s.bed("night/crickets", -17, rise=1.6)
    s.hit("tap/fingertip", "tap", -1, 0.2)
    s.hit("tick/soft", "tap", -6, 0.2)
    time = until_end(s.cues["tone"])
    s.lay("sine", sine(2 * np.pi * hertz(TOP) * time) * ramp(len(time), 0.12, 0.1), "tone", -3)
    return s


def match():
    s = Step("match", -21)
    s.bed("night/crickets", -22)
    since = s.cues["pluck"]
    time = until_end(since)
    speeds = np.zeros(len(time))
    for cue, speed in SCORE["wobble"].items():
        speeds[time >= (s.cues[cue] - since) * BEAT] = speed
    held, apart = 2 * np.pi * hertz(TOP) * time, 2 * np.pi * np.cumsum(speeds) / RATE
    settled = (s.cues["one"] - since) * BEAT
    away = np.where(time < settled, 1, 0.35 + 0.65 * np.exp(-np.maximum(0, time - settled) / 1.6))[:, None]
    s._add(s.effects, sine(held) * ramp(len(time), 0.004, 0.1) * away, s.seconds("pluck"), -1, 0.1)
    s.lay("your string", sine(held - apart, (1, 0.22, 0.12, 0.05)) * ramp(len(time), 0.008, 0.1) * away, "pluck", -1, -0.1)
    # The note the phone holds is already there when the step begins.
    before = round(since * BEAT * RATE)
    s._add(s.effects, sine(2 * np.pi * hertz(TOP) * (np.arange(before) - before) / RATE) * ramp(before, 0.03, 0.004), s.seconds(0), -1, 0.1)
    for cue, cents in (("pluck", -36), ("first", -24), ("second", -12), ("third", -5), ("one", 0)):
        s.lay("note/banjo", slack("banjo", TOP, cents), cue, 1 if cue in ("pluck", "one") else -3)
    for i, cue in enumerate(("first", "second", "third")):
        s.hit("dial/click", cue, -4, 0.4, seed=i)
        s.hit("floor/creak", cue, -13, 0.4, seed=i, soft=True)
    s.hit("tick/wood", "one", -6, 0.3)
    for i, pitch in enumerate(("G3", "D4", "G4")):
        s.play("harp", s.cues["one"] + i * 0.06, pitch, -5)
    s.line("harp", [(0, "G2"), (1, "D3"), (4, "G2"), (5, "B3"), (6.5, "A3")], 8, -8)
    return s


def play():
    s = Step("play", -15.5)
    s.hit("whoosh/airy", 0, -12, peak=True)
    for i, (cue, pitch) in enumerate(zip(["d", "g", "b", "high"], ["D3", "G3", "B3", TOP])):
        s.play("banjo", cue, pitch, 4)
        s.play("harp", cue, pitch, -1)
        s.play("marimba", cue, pitch, -6)
        s.hit("tick/wood", cue, -8, -0.4, seed=i % 3)
    s.hit("rise/breath", "leap", -13, peak=True)
    s.silence("hold", "leap")
    s.play("upright_bass", "leap", "G2", 4)
    for i, pitch in enumerate(("D3", "G3", "B3", "D4", "G4")):
        s.play("banjo", s.cues["leap"] + i * 0.035, pitch, 5)
        s.play("harp", s.cues["leap"] + i * 0.035, pitch, 0, -0.3 + i * 0.15)
    s.hit("kick/deep", "leap", -9)
    s.hit("land/wood", "leap", -9)
    s.hit("crash/bright", "leap", -17)
    s.hit("tambourine/hit", "burst", -9, 0.3)
    s.hit("pop/soft", "burst", -6, -0.2)
    roll(s, ["G"], 6, -1, beats=2.0)
    roll(s, ["G", "C"], 8, 0)
    s.line("upright_bass", list(zip(EVERY(1, 6), ["G2", "D2", "G2", "D2", "G2", "B2", "C3", "G2", "D2", "D2"])), 0, 1)
    s.drum("kick/soft", EVERY(2, 6), -4)
    s.drum("clap/hands", EVERY(2, 7), -10, 0.2)
    s.drum("tambourine/shake", EVERY(0.5, 6), -17, -0.3)
    return s


def rest():
    s = Step("rest", -23)
    s.bed("night/crickets", -12, rise=1.0)
    s.hit("switch/light", "off", -4, 0.3)
    s.hit("whoosh/cloth", "away", -14, 0.2, peak=True)
    s.hit("land/wood", "away", -8, 0.2)
    s.hit("thump/soft", "away", -8, 0.2)
    s.hit("cat/purr", "purr", -7, soft=True, echo=-3)
    s.play("harp", "cta", "D4", -3)
    s.play("harp", s.cues["cta"] + 0.5, "G4", -5)
    s.play("banjo", "last", TOP, 1, -0.4)
    s.line("banjo", [(0.5, "D3"), (1, "G3"), (2, "B3")], 0, -4)
    s.line("harp", [(0, "G2"), (2, "D3"), (4, "C3"), (6, "D3")], 0, -5)
    s.line("banjo", [(0, "D3"), (0.5, "G3"), (1, "B3"), (2.5, "D4"), (4, "E4"), (5, "D4"), (6, "B3"), (7, "G3")], 8, -4)
    s.line("harp", [(0, "G2"), (2, "D3"), (4, "C3"), (6, "D3"), (7, "G2")], 8, -6)
    return s


STEPS = {"cover": cover, "sour": sour, "pile": pile, "hush": hush, "match": match, "play": play, "rest": rest}


def build(id):
    if id == "touch":
        untuned = faded(slack("banjo", TOP, -60, droop=110, shake=60), 0.9, 0.2)
        return write_touch("banjo", [TOP, "B3", "G3", "D3", "G4", "A4", "B4"], sour=untuned)
    return STEPS[id]().write()


def render():
    with ProcessPoolExecutor(max_workers=6) as pool:
        for line in pool.map(build, sys.argv[1:] or [*STEPS, "touch"]):
            print(line, flush=True)


if __name__ == "__main__":
    render()
