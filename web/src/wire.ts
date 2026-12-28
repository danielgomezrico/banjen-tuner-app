/** The four strings the whole story happens on. Units are those of the scene, y down. */
export const LEFT = -900;
export const NUT = 1236;
const TILT = -0.028;
const TOP = 706;
const GAP = 58;

/** Thinnest first, as on the banjo seen from the front: D4, B3, G3, D3. */
export const STRINGS = [
  { color: '#fb5a0c', wide: 7, waves: 5 },
  { color: '#efb04d', wide: 8, waves: 4 },
  { color: '#7cc3e4', wide: 9, waves: 5 },
  { color: '#a8573c', wide: 10, waves: 4 },
] as const;

/** Height of a string pulled straight. */
export const straight = (string: number, x: number) => TOP + string * GAP + (x - 1060) * TILT;

/** What stands on the top string pulls it down at one place. 1 there, 0 at both ends. */
export const pull = (x: number, at: number) => (x < at ? (x - LEFT) / (at - LEFT) : (NUT - x) / (NUT - at));

export type Load = { x: number; weight: number };
export const sag = (x: number, loads: Load[]) => loads.reduce((sum, load) => sum + load.weight * pull(x, load.x), 0);
