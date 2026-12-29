"""Places sounds on the beats of one story step and writes the step's file.

SCORE is score.json and OUT the folder of the music. build.sh sets both."""

import json
import os
import re
import subprocess
from pathlib import Path

import numpy as np
from kit import RATE, note, take

SCORE = json.loads(Path(os.environ["SCORE"]).read_text())
OUT = Path(os.environ["OUT"])
TRACES = OUT / ".traces"
STEPS = {step["id"]: step for step in SCORE["steps"]}
BEAT = 60 / SCORE["bpm"]
LEAD = SCORE["lead"]
"""Notes ring on after the step ends, over the start of the next one. RING_OUT in soundtrack.ts."""
RING_OUT = 2.5

gain = lambda db: 10 ** (db / 20)


class Step:
    def __init__(self, id: str, loudness: float):
        self.id, self.loudness = id, loudness
        self.cues, self.forces = STEPS[id]["cues"], STEPS[id].get("hits", {})
        self.beats, self.loop_from = STEPS[id]["beats"], STEPS[id]["loopFrom"]
        self.length = self.beats * BEAT
        samples = round((self.length + RING_OUT) * RATE)
        self.music = np.zeros((samples, 2))
        self.effects = np.zeros((samples, 2))
        self.trace = []
        self.hand = np.random.default_rng(list(STEPS).index(id))

    def seconds(self, when: float | str) -> float:
        return LEAD + (self.cues[when] if isinstance(when, str) else when) * BEAT

    def again(self, when: float | str) -> float:
        """Beat where a cue comes back in the part that repeats. `againAt` in score.ts moves the picture there."""
        return self.loop_from + (self.cues[when] if isinstance(when, str) else when) % (self.beats - self.loop_from)

    def _add(self, bus, sound, at, db, pan):
        sound = sound * gain(db) * np.array([min(1, 1 - pan), min(1, 1 + pan)])
        start = round(at * RATE)
        if start < 0:
            sound, start = sound[-start:], 0
        end = min(len(bus), start + len(sound))
        if end > start:
            bus[start:end] += sound[: end - start]

    def play(self, instrument, beat, pitch, db=0.0, pan=0.0, hold=None):
        """A note, on a beat or on a cue. `hold` damps it after that many beats."""
        if isinstance(beat, str):
            self.trace.append({"cue": beat, "sound": f"note/{instrument}", "lag": 0})
            beat = self.cues[beat]
        sound = note(instrument, pitch)
        if hold:
            sound = faded(sound, hold * BEAT, 0.09)
        human = self.hand.normal(0, 0.004) if beat % 4 else 0
        self._add(self.music, sound, self.seconds(beat) + human, db + self.hand.uniform(-0.8, 0.8), pan)

    def line(self, instrument, notes, start=0.0, db=0.0, pan=0.0, hold=None, stretch=1.0):
        for beat, pitch in notes:
            self.play(instrument, start + beat * stretch, pitch, db, pan, hold)

    def drum(self, name, beats, db=0.0, pan=0.0, **request):
        for i, beat in enumerate(beats):
            self._add(self.music, take(name, seed=i % 3, **request), self.seconds(beat), db + self.hand.uniform(-1, 0.6), pan)

    def hit(self, name, when, db=0.0, pan=0.0, seed=0, peak=False, soft=False, echo=None, **request):
        """An effect on a cue: its attack lands there, whatever silence the take starts with. A bare beat is only for
        the sound of the cut, before beat 1. check_sync.py refuses later ones, as nobody would see where they come from.
        `peak` lands its loudest moment instead (whooshes, risers). `soft` says a slow swell is meant.
        A cue with a force in score.json is as loud as its shake is hard: 4 is as written, 0.7 dB a point.
        `echo` repeats it that much softer in the part that repeats, with the picture's second bounce."""
        sound = take(name, seed=seed, **request)
        lands, loud = attack(sound), loudest(sound)
        at = self.seconds(when) - (loud if peak else lands)
        db += (self.forces.get(when, 4) - 4) * 0.7
        self._add(self.effects, sound, at, db, pan)
        self.trace.append(
            {
                **({"cue": when} if isinstance(when, str) else {"beat": when}),
                "sound": name,
                "lag": 0 if peak or soft else round((loud - lands) * 1000),
            }
        )
        if echo is not None:
            self._add(self.effects, sound, at + self.seconds(self.again(when)) - self.seconds(when), db + echo, pan)

    def bed(self, name, db, since=0.0, until=None, rise=0.25, **request):
        """A place's sound. Ends with the step, so the next round can take over without doubling it."""
        start = self.seconds(since) if since else 0.0
        stop = self.seconds(until) if until is not None else self.length
        sound = take(name, **request)
        size = round((stop - start + 0.12) * RATE)
        sound = np.resize(sound, (size, 2)).copy()
        up, down = round(rise * RATE), round(0.12 * RATE)
        sound[:up] *= np.linspace(0, 1, up)[:, None] ** 2
        sound[-down:] *= np.linspace(1, 0, down)[:, None]
        self._add(self.effects, sound, start, db, 0)

    def silence(self, since, until, fall=0.05):
        """Cuts the music, tails and all. What the eye sees next is heard twice as loud."""
        self.trace.extend({"cue": when, "sound": "silence", "lag": 0} for when in (since, until) if isinstance(when, str))
        a, b, f = round(self.seconds(since) * RATE), round(self.seconds(until) * RATE), round(fall * RATE)
        self.music[a : a + f] *= np.linspace(1, 0, f)[:, None]
        self.music[a + f : b] = 0

    def write(self):
        mix = room(self.music) + self.effects
        for _ in range(2):
            mix = limited(mix * gain(self.loudness - loudness(mix[: round(self.length * RATE)])))
        edge = round(0.6 * RATE)
        mix[-edge:] *= np.linspace(1, 0, edge)[:, None]
        file = OUT / f"{self.id}.mp3"
        TRACES.mkdir(parents=True, exist_ok=True)
        (TRACES / f"{self.id}.json").write_text(json.dumps(self.trace, indent=1))
        encode(mix, file)
        return f"{self.id}: {self.beats} beats, {self.length:.1f} s, {loudness(mix[: round(self.length * RATE)]):.1f} LUFS, peak {20 * np.log10(np.abs(mix).max()):.1f} dB, {file.stat().st_size // 1024} KB"


def faded(sound, seconds, fall):
    keep, tail = round(seconds * RATE), round(fall * RATE)
    if keep + tail >= len(sound):
        return sound
    sound = sound[: keep + tail].copy()
    sound[-tail:] *= np.linspace(1, 0, tail)[:, None]
    return sound


def write_touch(instrument, pitches, slot=1.2, loudness=-20.0, sour=None):
    """touch.mp3: one note per slot, for what the visitor touches. Pass a pentatonic scale of the story's key.
    `sour` adds one last slot: the string nobody tuned yet."""
    size = round(slot * RATE)
    sounds = [note(instrument, pitch) for pitch in pitches] + ([] if sour is None else [sour])
    sheet = np.zeros((size * len(sounds), 2))
    for i, sound in enumerate(sounds):
        sound = faded(sound[round(attack(sound) * RATE) :], slot - 0.2, 0.18)[:size]
        sheet[i * size : i * size + len(sound)] = sound
    sheet *= gain(loudness + 18)
    encode(sheet, OUT / "touch.mp3")
    return f"touch: {len(sounds)} notes of {instrument}, slots of {slot} s"


def encode(mix, file):
    ffmpeg("-f", "f32le", "-ar", str(RATE), "-ac", "2", "-i", "-", "-c:a", "libmp3lame", "-q:a", "5", str(file), data=mix)


def attack(sound):
    """Second where the ear says it starts: the first 2 ms within 14 dB of the loudest."""
    size = round(0.002 * RATE)
    power = np.convolve((sound**2).sum(axis=1), np.ones(size), "same")
    return int(np.argmax(power > power.max() * 10**-1.4)) / RATE


def loudest(sound):
    size = round(0.02 * RATE)
    power = np.convolve((sound**2).sum(axis=1), np.ones(size), "same")
    return power.argmax() / RATE


def room(dry):
    """A small bright room, so the instruments sit in one place."""
    seconds, noise = 0.9, np.random.default_rng(7)
    time = np.arange(round(seconds * RATE)) / RATE
    tail = noise.normal(size=(len(time), 2)) * np.exp(-6.5 * time / seconds)[:, None]
    tail = np.apply_along_axis(lambda c: np.convolve(c, np.ones(9) / 9, "same"), 0, tail)
    tail[: round(0.012 * RATE)] = 0
    tail /= np.sqrt((tail**2).sum(axis=0))
    size = len(dry) + len(tail)
    wet = np.fft.irfft(np.fft.rfft(dry, size, axis=0) * np.fft.rfft(tail, size, axis=0), size, axis=0)[: len(dry)]
    return dry + wet * gain(-13)


def limited(mix, knee=0.5, top=0.7):
    size = np.abs(mix)
    over = size > knee
    mix = mix.copy()
    mix[over] = np.sign(mix[over]) * (knee + (top - knee) * np.tanh((size[over] - knee) / (top - knee)))
    return mix


def ffmpeg(*args, data=None):
    done = subprocess.run(
        ["ffmpeg", "-hide_banner", "-nostats", "-y", *args],
        input=None if data is None else data.astype("<f4").tobytes(), capture_output=True, check=False,
    )
    if done.returncode:
        raise RuntimeError(done.stderr.decode()[-800:])
    return done.stderr.decode()


def loudness(mix) -> float:
    report = ffmpeg("-f", "f32le", "-ar", str(RATE), "-ac", "2", "-i", "-", "-af", "ebur128", "-f", "null", "-", data=mix)
    return float(re.findall(r"I:\s+(-?[\d.]+) LUFS", report)[-1])
