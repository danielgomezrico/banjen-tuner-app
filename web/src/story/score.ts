/** Beats and names of everything that happens. The picture and the soundtrack both read the same score.json. */
/** Beats each cut takes. Night falls slower than a door slams, and none makes whoever scrolled wait. */
const TURNS = { dusk: 0.6, whip: 0.4, punch: 0.35, slam: 0.3, wash: 0.5, hush: 0.5, iris: 0.55 };
export type Cut = keyof typeof TURNS;
/** What the camera frames: a point of the world, in %, that stays put while the rest grows by `zoom`. */
export type Shot = { x: number; y: number; zoom: number; on?: string };
export type StepScore = {
  id: string;
  cut: Cut;
  /** Beats the change into this step takes, when it is not what its cut usually takes. */
  turn?: number;
  /** How many words there are to read, in the longest language: the caption, and each cue that brings words. */
  words: { caption: number } & Record<string, number>;
  /** Beats the step lasts before the story moves on by itself. scripts/pacing.py says how many its content needs. */
  beats: number;
  /** Beat where the part that repeats during a pause begins. */
  loopFrom: number;
  cues: Record<string, number>;
  /** Force, 1 to 10, of the cues the whole world feels. The mixer reads it too: harder shakes are louder. */
  hits?: Record<string, number>;
  shots?: Shot[];
};
export type ScoreFile = { bpm: number; lead: number; steps: StepScore[] };

export function readScore(file: ScoreFile) {
  const beat = 60 / file.bpm;
  const steps = new Map(file.steps.map((step) => [step.id, step]));
  const stepOf = (id: string) => {
    const step = steps.get(id);
    if (!step) throw new Error(`score.json has no step "${id}"`);
    return step;
  };
  const paceOf = (id: string) => {
    const { beats, loopFrom } = stepOf(id);
    const span = beats - loopFrom;
    return { beats, loopFrom, span, length: beats * beat, loopStart: loopFrom * beat, loopLength: span * beat };
  };
  const beatOf = (id: string, cue: string) => {
    const at = stepOf(id).cues[cue];
    if (at === undefined) throw new Error(`score.json has no cue "${cue}" in step "${id}"`);
    return at;
  };
  return {
    ...file,
    /** Seconds a beat lasts. */
    beat,
    stepOf,
    /** How long a step lasts and which part of it repeats: beats, and the same in seconds. */
    paceOf,
    beatOf,
    /** Beats the change into a step takes. */
    turnOf(id: string) {
      const { cut, turn } = stepOf(id);
      return turn ?? TURNS[cut];
    },
    /** Beat where a cue comes back in the part that repeats. `again` in mixer.py puts its echo there. */
    againAt(id: string, cue: string) {
      const { loopFrom, span } = paceOf(id);
      return loopFrom + (beatOf(id, cue) % span);
    },
    /** The moment nearest to `elapsed` when a step can leave on the beat: its end, or the end of a repeat. In seconds. */
    seamNear(id: string, elapsed: number) {
      const { length, loopLength } = paceOf(id);
      return length + Math.max(0, Math.round((elapsed - length) / loopLength)) * loopLength;
    },
    /** Seconds from the start of a step to a beat. `lead` leaves room to crouch before the first downbeat. */
    secondsAt: (at: number) => file.lead + at * beat,
  };
}
export type Score = ReturnType<typeof readScore>;
