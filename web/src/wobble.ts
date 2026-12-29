import score from './score.json';

/** How many times a second the two notes beat against each other from each cue on. The soundtrack reads the same numbers.
 *  They add up to 22 whole beats, so the notes meet in step: half a beat off, they would cancel each other out. */
const STEPS = Object.entries(score.wobble).map(([cue, speed]) => {
  const cues = score.steps.find(({ id }) => id === 'match')!.cues as unknown as Record<string, number>;
  return { at: cues[cue], speed };
});
const BEAT = 60 / score.bpm;

/** Loudness of the two notes together, 0 to 1, at a beat of `match`: |cos| of the beats counted so far. */
export function wobbleAt(beat: number) {
  let turns = 0;
  STEPS.forEach(({ at, speed }, i) => {
    const until = Math.min(beat, STEPS[i + 1]?.at ?? Infinity);
    if (until > at) turns += (until - at) * BEAT * speed;
  });
  return Math.abs(Math.cos(Math.PI * turns));
}
