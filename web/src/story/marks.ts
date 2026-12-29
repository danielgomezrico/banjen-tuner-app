import type { Score } from './score';

/** `drop` falls and lands on the cue, `hop` arcs over and lands on it, `glide` leaves on it. */
export type Move = 'drop' | 'hop' | 'glide';
/** `leaves`: goes out of the picture on purpose, so the lab looks for it as it goes and not where it ends. */
export type Mark = { x: number; y: number; turn?: number; on?: string; late?: number; how?: Move; beats?: number; leaves?: boolean };
/** Where each actor rests in each step. A step it lacks leaves it where it was, or was going. */
export type Cast<M extends Mark = Mark> = Record<string, Record<string, M>>;

/** Share of a landing move that is over at the moment of contact. The rest is squash and settle. */
export const CONTACT = 0.5;
export const HOP_HEIGHT = 0.35;

/** When a move starts and how long it takes, in seconds of the step. */
export function timeMove(score: Score, step: string, { how = 'glide', on, late = 0, beats = 1.5 }: Mark) {
  const at = score.secondsAt((on ? score.beatOf(step, on) : 0) + late);
  const wanted = beats * score.beat;
  // What lands has to be in contact on the beat. Early cues get a shorter fall, not a late one.
  const duration = how === 'glide' ? wanted : Math.min(wanted, Math.max(0.12, at) / CONTACT);
  return { how, duration, delay: how === 'glide' ? at : Math.max(0, at - duration * CONTACT) };
}
