import type { Score } from './score';

/** Everything a scene can ask about the time, given the beats since the step's downbeat. */
function read(score: Score, step: () => string, total: () => number) {
  const since = (cue: string) => total() - score.beatOf(step(), cue);
  return {
    step,
    /** Goes on growing while the last bars repeat. */
    total,
    /** The same, folded into the part that repeats: what the soundtrack is playing. */
    beat() {
      const now = total();
      const { beats, loopFrom, span } = score.paceOf(step());
      return now < beats ? now : loopFrom + ((now - beats) % span);
    },
    /** Beats since a cue of this step; negative before it. */
    since,
    /** The same, counted afresh each time the cue comes back in the part that repeats, with its echo. */
    sinceLast(cue: string, late = 0) {
      const again = total() - score.againAt(step(), cue) - late;
      return again < 0 ? since(cue) - late : again % score.paceOf(step()).span;
    },
    /** 1 on the cue, fading over `fade` beats: for glows, shakes and squashes. */
    pulse: (cue: string, fade = 1) => (since(cue) < 0 ? 0 : Math.exp((-4 * since(cue)) / fade)),
    /** -1 to 1, once every `beats`. Give each idle motion its own `beats` and `shift`, or the crowd breathes as one. */
    sway: (beats: number, shift = 0) => Math.sin(((total() + shift) / beats) * Math.PI * 2),
  };
}
export type Reading = ReturnType<typeof read>;

/** Where the story is, in beats, for scenes drawn frame by frame (canvas, three.js, shaders). Read it on every
 *  frame and draw from it alone: such a scene stays on the music, repeats with it and can be frozen on any beat. */
export function createClock(score: Score) {
  let step = score.steps[0].id;
  let startedAt = 0;
  let frozen: number | null = null;

  const total = () => frozen ?? ((performance.now() - startedAt) / 1000 - score.lead) / score.beat;
  return {
    ...read(score, () => step, total),
    /** The same clock seen through another count of beats: held on poses, or stopped for people who want less motion. */
    seenThrough: (count: (total: number) => number) => read(score, () => step, () => count(total())),
    start(id: string, at: number) {
      step = id;
      startedAt = at;
      frozen = null;
    },
    freeze: (at: number) => void (frozen = at),
  };
}
export type Clock = ReturnType<typeof createClock>;

/** Damped spring for what a visitor sets off, which has no beat: squash, hops, swings. */
export class Spring {
  value = 0;
  private velocity = 0;
  constructor(private readonly stiffness = 170, private readonly damping = 9) {}

  kick(impulse: number) {
    this.velocity += impulse;
  }

  step(target: number, dt: number) {
    // Sub-stepped: a long frame would otherwise make it explode.
    const parts = Math.max(1, Math.ceil(dt / 0.008));
    for (let i = 0; i < parts; i++) {
      this.velocity += ((target - this.value) * this.stiffness - this.velocity * this.damping) * (dt / parts);
      this.value += (this.velocity * dt) / parts;
    }
    return this.value;
  }
}
