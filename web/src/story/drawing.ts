import type { Clock } from './clock';
import type { Score } from './score';

/** Something a finger can press: it gives way, and sings its own note or one the kit picks. */
export type Touched = { note?: number; squash: () => void };
export type Measured = {
  /** How far from its cue each piece landed, in ms. */
  late: { cue: string; ms: number }[];
  /** Cues something in the picture answers to. */
  drawn: string[];
  /** Where the piece of each cue rests on the screen. */
  placed: { cue: string; box: DOMRect }[];
  /** Idle motions, by how many beats they take. */
  idle: number[];
};

/** A world drawn by code instead of markup (clay, canvas, three.js). It takes all its time from the clock. */
export type Drawing = {
  show(step: string, jump: boolean): void;
  setPresent(present: boolean): void;
  touchAt(x: number, y: number): Touched | undefined;
  /** Resolves with the pose of this moment on the screen. */
  settle(): Promise<void>;
  measure(step: string): Measured;
  clear(): void;
};
export type Draw = (tools: { story: HTMLElement; score: Score; clock: Clock; isCalm: () => boolean }) => Drawing;
