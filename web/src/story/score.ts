/** Beats and names of everything that happens. The picture and the soundtrack both read the same score.json. */
export type Cut = 'dusk' | 'whip' | 'punch' | 'slam' | 'wash' | 'hush' | 'iris';
/** What the camera frames: a point of the world, in %, that stays put while the rest grows by `zoom`. */
export type Shot = { x: number; y: number; zoom: number; on?: string };
export type StepScore = {
  id: string;
  cut: Cut;
  cues: Record<string, number>;
  /** Beats the change into this step takes: a slam is over before nightfall has begun. */
  turn: number;
  /** Beats before the story moves on by itself, when it is not the whole step. No two neighbours alike, or it ticks like a clock.
   *  Whole bars where the music has a groove. Where it is silent or sparse, any beat. */
  stay?: number;
  /** Force, 1 to 10, of the cues the whole world feels. The mixer reads it too: harder shakes are louder. */
  hits?: Record<string, number>;
  shots?: Shot[];
};
export type ScoreFile = { bpm: number; lead: number; beats: number; loopFrom: number; steps: StepScore[] };

export function readScore(file: ScoreFile) {
  const beat = 60 / file.bpm;
  const steps = new Map(file.steps.map((step) => [step.id, step]));
  const stepOf = (id: string) => {
    const step = steps.get(id);
    if (!step) throw new Error(`score.json has no step "${id}"`);
    return step;
  };
  return {
    ...file,
    /** Seconds a beat lasts. */
    beat,
    stepOf,
    length: file.beats * beat,
    /** Second where the part that repeats during a pause begins. */
    loopStart: file.loopFrom * beat,
    loopLength: (file.beats - file.loopFrom) * beat,
    beatOf(id: string, cue: string) {
      const at = stepOf(id).cues[cue];
      if (at === undefined) throw new Error(`score.json has no cue "${cue}" in step "${id}"`);
      return at;
    },
    /** Seconds from the start of a step to a beat. `lead` leaves room to crouch before the first downbeat. */
    secondsAt: (at: number) => file.lead + at * beat,
  };
}
export type Score = ReturnType<typeof readScore>;
