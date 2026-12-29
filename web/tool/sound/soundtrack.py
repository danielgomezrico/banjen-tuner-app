"""A roda de samba around one banjo. Its four notes are the tune: heard in the cover, sour in the trouble, gone in the
hush, rebuilt one by one, and only then played by everyone. The strokes of the samba are those of `samba` in score.json,
which the picture draws too. In `match` two real notes beat against each other, at the speeds of `wobble`."""

import sys
from concurrent.futures import ProcessPoolExecutor

import numpy as np
from instruments import cuica, cut, ganza, hertz, pandeiro, sine, slack, surdo, tamborim
from kit import RATE
from mixer import BEAT, SCORE, Step, attack, faded, write_touch

TOP = "D4"
SAMBA = SCORE["samba"]
EVERY = lambda gap, since=0.0, until=16.0: list(np.arange(since, until, gap))
"""One chord a bar of two beats: I, VI7, ii7, V7, the turn that goes round in every roda. All of them can be fretted on
D3 G3 B3 D4, the four strings the story tunes. Last, the run of the guitar's bass into the next chord."""
TURN = [
    ("G2", "D3", ["B3", "D4", "G4", "B4"], [(1.5, "G2"), (1.75, "F#2")]),
    ("E2", "B2", ["G#3", "D4", "E4", "G#4"], [(1.25, "E2"), (1.5, "F#2"), (1.75, "G#2")]),
    ("A2", "E3", ["G3", "C4", "E4", "A4"], [(1.5, "B2"), (1.75, "C#3")]),
    ("D3", "A2", ["F#3", "C4", "D4", "F#4"], [(1.25, "C3"), (1.5, "B2"), (1.75, "A2")]),
]


class Roda(Step):
    def lay(self, name, sound, when, db=0.0, pan=0.0):
        """A sound made for this moment, starting on it, over the music and untouched by `silence`."""
        self._add(self.effects, sound, self.seconds(when), db, pan)
        self.trace.append({"cue": when, "sound": name, "lag": round(attack(sound) * 1000)})

    def strike(self, sound, beat, db=0.0, pan=0.0):
        """One stroke of a drum. The third and fourth sixteenths come a hair early, which is what makes samba lean forward."""
        push = SAMBA["swing"][round(beat * 4) % 4]
        self._add(self.music, sound, self.seconds(beat + push), db + self.hand.uniform(-1, 0.6), pan)

    def strum(self, pitches, beat, db=0.0, hold=0.5, up=False, instrument="banjo"):
        push = SAMBA["swing"][round(beat * 4) % 4]
        for i, pitch in enumerate(reversed(pitches) if up else pitches):
            self.play(instrument, beat + push + i * 0.014, pitch, db, 0.08, hold)

    def strokes(self, voice, until=None):
        """The strokes a voice gives in this step, from the cue it enters on: (beat, place in the pattern, stroke)."""
        pattern, since = SAMBA["strokes"][voice], self.cues[SAMBA["enter"][self.id][voice]]
        for beat in EVERY(0.25, SAMBA["from"], until or self.beats):
            place = round((beat - SAMBA["from"]) * 4)
            stroke = pattern[place % len(pattern)]
            if beat >= since and stroke != ".":
                yield beat, place, stroke

    def enters(self, voice):
        self.trace.append({"cue": SAMBA["enter"][self.id][voice], "sound": f"samba/{voice}", "lag": 0})

    def samba(self, banjo, guitar, drums):
        """The whole roda, each voice from its own cue. The three numbers are how loud its parts are, in dB."""
        enter = SAMBA["enter"][self.id]
        for beat, place, stroke in self.strokes("banjo"):
            chord = TURN[place // 8 % 4][2]
            loud = stroke == "X"
            self.strum(chord if loud else chord[1:], beat, banjo - (0 if loud else 8), 0.45 if loud else 0.12, up=place % 2 == 1)
        for beat in EVERY(2, SAMBA["from"], self.beats):
            root, fifth, _, run = TURN[round((beat - SAMBA["from"]) / 2) % 4]
            self.line("nylon_guitar", [(0, root), (0.75, fifth), (1, root), *run], beat, guitar, -0.15, hold=0.6)
        for voice, make, db, pan in (("surdo", surdo, 3, 0), ("pandeiro", pandeiro, 2, 0.35), ("tamborim", tamborim, 1, 0.1 if self.id == "play" else -0.4)):
            if voice not in enter:
                continue
            for beat, place, stroke in self.strokes(voice):
                self.strike(make(stroke) if voice == "surdo" else make(stroke, place % 3), beat, drums + db - (4 if stroke == "o" else 0), pan)
            self.enters(voice)


def cover():
    s = Roda("cover", -21)
    s.bed("forest/morning", -11, rise=0.8)
    for cue, pitch in zip(["low", "mid", "high", "top"], ["D3", "G3", "B3", TOP]):
        s.play("banjo", cue, pitch, 3)
    s.play("nylon_guitar", "low", "G2", -3)
    s.line("nylon_guitar", [(4, "A2"), (4.75, "D3"), (5.5, "D2")], 0, -4)
    s.line("banjo", [(4.25, "B3"), (4.75, "A3"), (5.25, "F#3"), (5.5, "A3")], 0, -1)
    s.hit("wings/flap", "bird", -13, -0.4, soft=True)
    s.samba(banjo=-7, guitar=-5, drums=-6)
    for beat in EVERY(0.25, 9):
        s.strike(ganza("x", round(beat * 4) % 3), beat, -14 + (4 if beat % 1 == 0 else 0), 0.3)
    for i, pitch in enumerate(("D4", "G4", "B4")):
        s.play("banjo", s.cues["more"] + i * 0.25, pitch, 1)
    s.trace.append({"cue": "more", "sound": "note/banjo", "lag": 0})
    return s


def sour():
    s = Roda("sour", -18)
    s.bed("forest/morning", -17, until="flee")
    s.hit("whoosh/cloth", 0, -10, peak=True)
    for beat in EVERY(0.25, 0.25, 3):
        s.strike(pandeiro("tjjjTjsj"[round(beat * 4) % 8], round(beat * 4) % 3), beat, -5, 0.35)
    for beat, stroke in ((0.5, "o"), (1, "X"), (2, "o")):
        s.strike(surdo(stroke), beat, 0)
    for cue, chord in (("strum", TURN[0][2]), ("again", TURN[1][2])):
        s.strum(chord, s.cues[cue], 2)
        s.trace.append({"cue": cue, "sound": "note/banjo", "lag": 0})
    for beat, chord in ((1.25, 0), (2, 2), (2.25, 2), (2.75, 3)):
        s.strum(TURN[chord][2], beat, 0, 0.3, up=beat % 0.5 != 0)
    s.silence("sour", s.loop_from)
    s.lay("note/banjo, slack", slack("banjo", TOP, -45, droop=130, shake=70), "sour", 4)
    s.hit("dial/click", "sour", -5, 0.4)
    s.lay("cuica", cuica((0, 620), (0.06, 680), (0.3, 400), seconds=0.34), "sour", -7, 0.2)
    s.hit("pop/mouth", "hat", -6)
    s.hit("wings/flap", "flee", -6, -0.4, soft=True)
    s.lay("note/banjo, slack", slack("banjo", TOP, -120, droop=90, shake=90), "worse", 2)
    s.lay("cuica", cuica((0, 560), (0.16, 600), (0.5, 330), (0.75, 215), seconds=0.8), "worse", -4, 0.1)
    # Two bars of samba with nobody left but the surdo and a guitar that has lost the key.
    for beat in (8, 10):
        s.strike(surdo("o"), beat, -3)
        s.strike(surdo("X"), beat + 1, -5)
    s.line("nylon_guitar", [(0, "D3"), (0.75, "C#3"), (1.5, "D3"), (2, "D#3"), (2.75, "D3"), (3.5, "G#2")], 8, -4, hold=0.5)
    return s


def pile():
    s = Roda("pile", -17)
    s.hit("land/wood", "phone", -1, 0.1)
    s.hit("thump/door", "phone", -2)
    s.play("banjo", "phone", "G#3", -2)
    papers = ["paper/card", "flick/paper", "paper/card"]
    for i, (cue, pitch) in enumerate(zip(["account", "trial", "update"], ["A3", "A#3", "B3"])):
        s.hit(papers[i], cue, -2, (-0.4, 0.3, 0.5)[i], seed=i, soft=papers[i] != "paper/card", echo=-9)
        s.hit("knock/desk", cue, -5, seed=i)
        s.play("cowbell", cue, ("A4", "E4")[i % 2], -5)
        s.play("banjo", cue, pitch, 1, hold=0.4)
    s.hit("door/creak", "groan", -7, soft=True, echo=-8)
    s.lay("note/banjo, slack", slack("banjo", TOP, -170, droop=160, shake=60), "groan", 0)
    s.lay("cuica", cuica((0, 300), (0.2, 380), (0.6, 170), (0.95, 120), seconds=1.0), "groan", -4)
    for beat in EVERY(1, 0, 3) + EVERY(0.5, 3, 4.75):
        s.strike(surdo("o"), beat, 0)
    # The breath before the groan, then a roda that got stuck: every sixteenth, no way out of one chord.
    s.silence(4.75, "groan")
    for beat in EVERY(0.25, 1.5, 4.75) + EVERY(0.25, s.loop_from, s.beats):
        place = round(beat * 4)
        loud = SAMBA["strokes"]["tamborim"][place % 16] == "X"
        s.strike(tamborim("X", place % 3), beat, -16 + min(6, beat * 1.5) + (3 if loud else -3), 0.3)
    for beat in EVERY(0.5, s.loop_from, s.beats):
        s.strike(surdo("o"), beat, -2)
        s.play("nylon_guitar", beat, ["D2", "D2", "D#2", "C#2"][int(beat) % 4], -3, hold=0.4)
    return s


def ramp(size, up, down):
    shape = np.ones(size)
    a, b = round(up * RATE), round(down * RATE)
    shape[:a] = np.sin(np.linspace(0, np.pi / 2, a)) ** 2
    shape[-b:] *= np.cos(np.linspace(0, np.pi / 2, b)) ** 2
    return shape[:, None]


def until_end(s, since):
    """Moments, in seconds, from a beat to the end of the step."""
    return np.arange(round((s.length - s.seconds(since) + 0.1) * RATE)) / RATE


def held_note(s):
    """The pitch the phone holds: whole turns fit in what repeats, or the note would trip each time. Less than a cent off."""
    span = (s.beats - s.loop_from) * BEAT
    return round(hertz(TOP) * span) / span


def hush():
    s = Roda("hush", -27)
    s.silence("stop", s.beats)
    s.bed("night/crickets", -17, rise=1.6)
    s.hit("tap/fingertip", "tap", -1, 0.2)
    s.hit("tick/soft", "tap", -6, 0.2)
    time = until_end(s, "tone")
    s.lay("sine", sine(2 * np.pi * held_note(s) * time) * ramp(len(time), 0.12, 0.1), "tone", -3)
    return s


def match():
    s = Roda("match", -21)
    s.bed("night/crickets", -22)
    since = s.cues["pluck"]
    time = until_end(s, since)
    speeds = np.zeros(len(time))
    for cue, speed in SCORE["wobble"].items():
        speeds[time >= (s.cues[cue] - since) * BEAT] = speed
    held, apart = 2 * np.pi * held_note(s) * time, 2 * np.pi * np.cumsum(speeds) / RATE
    settled = (s.cues["one"] - since) * BEAT
    away = np.where(time < settled, 1, 0.35 + 0.65 * np.exp(-np.maximum(0, time - settled) / 0.5))[:, None]
    s._add(s.effects, sine(held) * ramp(len(time), 0.004, 0.1) * away, s.seconds("pluck"), -1, 0.1)
    s.lay("your string", sine(held - apart, (1, 0.22, 0.12, 0.05)) * ramp(len(time), 0.008, 0.1) * away, "pluck", -1, -0.1)
    # The note the phone holds is already there when the step begins.
    before = round(since * BEAT * RATE)
    s._add(s.effects, sine(2 * np.pi * held_note(s) * (np.arange(before) - before) / RATE) * ramp(before, 0.03, 0.004), s.seconds(0), -1, 0.1)
    for cue, cents in (("pluck", -36), ("first", -24), ("second", -12), ("third", -5), ("one", 0)):
        s.lay("note/banjo", slack("banjo", TOP, cents), cue, 1 if cue in ("pluck", "one") else -3)
    for i, cue in enumerate(("first", "second", "third")):
        s.hit("dial/click", cue, -4, 0.4, seed=i)
        s.hit("floor/creak", cue, -13, 0.4, seed=i, soft=True)
    s.hit("tick/wood", "one", -6, 0.3)
    for i, pitch in enumerate(("G2", "D3", "B3")):
        s.play("nylon_guitar", s.cues["one"] + i * 0.06, pitch, -3)
    # The samba is still far away, and coming.
    for start, (root, fifth, chord, _) in ((12, TURN[3]), (14, TURN[0]), (16, TURN[3])):
        s.line("nylon_guitar", [(0, root), (1, fifth)], start, -8)
        for beat in (0.75, 1.5):
            s.strum(chord[:3], start + beat, -13, instrument="nylon_guitar")
    for beat in EVERY(0.25, 12, s.beats):
        place = round((beat - 14) * 4) % 16
        if SAMBA["strokes"]["tamborim"][place] == "X":
            s.strike(tamborim("X", place % 3), beat, -19, -0.35)
    for beat in EVERY(0.25, 12, s.beats):
        s.strike(ganza("x", round(beat * 4) % 3), beat, -17 + (4 if beat % 1 == 0 else 0), -0.3)
    return s


def play():
    s = Roda("play", -15.5)
    s.hit("whoosh/airy", 0, -12, peak=True)
    for i, (cue, pitch) in enumerate(zip(["d", "g", "b", "high"], ["D3", "G3", "B3", TOP])):
        s.play("banjo", cue, pitch, 4)
        s.play("nylon_guitar", cue, pitch, -2)
        s.hit("tick/wood", cue, -8, -0.4, seed=i % 3)
    s.hit("rise/breath", "leap", -13, peak=True)
    s.silence("hold", "leap")
    s.strum(["D3", "G3", "B3", TOP], s.cues["leap"], 6, hold=0.9)
    s.play("nylon_guitar", "leap", "G2", 3)
    s.lay("surdo", surdo("X"), "leap", 3)
    s.hit("land/wood", "leap", -9)
    s.hit("tambourine/hit", "burst", -5, 0.3)
    s.hit("pop/soft", "burst", -6, -0.2)
    s.samba(banjo=-2, guitar=1, drums=0)
    s.hit("wings/flap", "tamborim", -12, 0.2, soft=True)
    # The cat laughs, and in a roda it is the cuica that laughs.
    for start in (12.5, 14.5, 18.5):
        for i, (low, high) in enumerate(((380, 640), (400, 700), (330, 520))):
            s._add(s.music, cuica((0, low), (0.07, high), (0.16, high * 0.8), seconds=0.17), s.seconds(start + i * 0.5), 0, -0.3)
    return s


def rest():
    s = Roda("rest", -23)
    s.bed("night/crickets", -12, rise=1.0)
    s.hit("switch/light", "off", -4, 0.3)
    s.lay("note/banjo, slack", slack("banjo", "G4", 0, shake=90), "away", 0, 0.3)
    s.hit("whoosh/cloth", "away", -10, 0.3, soft=True)
    s.hit("cat/purr", "purr", -7, soft=True, echo=-3)
    s.play("nylon_guitar", "cta", "D4", -3)
    # The four strings, one by one, then room for whoever wants to answer.
    for cue, pitch in zip(["d", "g", "b", "high"], ["D3", "G3", "B3", TOP]):
        s.play("banjo", cue, pitch, 5, -0.3)
        s.play("banjo", s.again(cue), pitch, 5, -0.3)
    s.hit("pop/soft", "turn", -4, -0.3, echo=-6)
    # The same turn, for whoever stayed: a guitar, a shaker, a surdo under a hand.
    for i, (root, fifth, chord, _) in enumerate(TURN * 2):
        start = i * 2
        s.line("nylon_guitar", [(0, root), (1, fifth)], start, -4)
        for beat in (0.75, 1.5):
            for j, pitch in enumerate(chord[:3]):
                s.play("nylon_guitar", start + beat + j * 0.02, pitch, -9, -0.1)
        s.strike(surdo("o"), start, -12)
        s.strike(surdo("X"), start + 1, -12)
    for beat in EVERY(0.25):
        s.strike(ganza("x", round(beat * 4) % 3), beat, -17 + (4 if beat % 1 == 0 else 0), 0.3)
    s.line("banjo", [(0.5, "B3"), (1.25, "D4"), (2, "E4"), (2.75, "D4")], 8, -6)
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
