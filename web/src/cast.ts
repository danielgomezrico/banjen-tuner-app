import type { Cast } from './story/marks';
import { straight } from './wire';

const on = (x: number) => ({ x, y: straight(0, x) });

const ALOFT = { x: 850, y: 476, turn: 7 };

/** Where each one stands on the top string. banjo.ts lets the string carry them. */
export const CAST: Cast = {
  cat: {
    cover: on(1040),
    sour: { ...on(1010), on: 'strum', how: 'hop', beats: 1.2 },
    pile: { ...on(1118), how: 'glide', beats: 0.6 },
    hush: on(1118),
    match: on(1118),
    play: { ...on(1088), on: 'leap', how: 'hop', beats: 1.2 },
    rest: on(1088),
  },
  phone: {
    cover: { x: 852, y: -620, turn: -24 },
    sour: { x: 852, y: -620, turn: -24 },
    pile: { ...on(852), on: 'phone', how: 'drop', beats: 1.6 },
    // Off the string, next to the words and as high as the ears of the cat: whatever it says goes from there to them.
    hush: { ...ALOFT, how: 'glide', beats: 1 },
    match: ALOFT,
    play: ALOFT,
    // Out of the picture: what is left to play with is the strings.
    rest: { x: 700, y: 1560, turn: -64, on: 'away', how: 'glide', beats: 1.8, leaves: true },
  },
  bird: {
    cover: on(836),
    sour: { x: 700, y: -420, turn: -18, on: 'flee', how: 'glide', beats: 1.8 },
    // Out of sight there, over the place where it comes down.
    match: { x: 1302, y: -420 },
    play: { x: 1302, y: 566, on: 'tamborim', how: 'drop', beats: 1.6 },
    rest: { x: 1302, y: 566 },
  },
};
export const PLACES = (actor: keyof typeof CAST) => Object.entries(CAST[actor]).map(([step, { x }]) => `${step}:${x}`).join(' ');
