import type { Cast } from './story/marks';
import { straight } from './wire';

const on = (x: number) => ({ x, y: straight(0, x) });

/** Where each one stands on the top string. banjo.ts lets the string carry them. */
export const CAST: Cast = {
  cat: {
    cover: on(1040),
    sour: { ...on(1010), on: 'strum', how: 'hop', beats: 1.2 },
    pile: { ...on(880), how: 'glide', beats: 0.6 },
    hush: on(880),
    match: on(880),
    play: { ...on(945), on: 'leap', how: 'hop', beats: 1.2 },
    rest: { ...on(1000), how: 'glide', beats: 0.6 },
  },
  phone: {
    cover: { x: 1095, y: -620, turn: 24 },
    sour: { x: 1095, y: -620, turn: 24 },
    pile: { ...on(1095), on: 'phone', how: 'drop', beats: 1.6 },
    hush: { ...on(1095), how: 'glide', beats: 0.6 },
    match: on(1095),
    play: { ...on(1164), how: 'glide', beats: 0.6, turn: 2 },
    rest: { x: 1290, y: 880, turn: -87, on: 'away', how: 'drop', beats: 1.4 },
  },
  bird: {
    cover: on(836),
    sour: { x: 700, y: -420, turn: -18, on: 'flee', how: 'glide', beats: 1.8 },
    // Out of sight there: it comes home from the right, clear of the words.
    play: { x: 1720, y: 60 },
    rest: { x: 1302, y: 566, how: 'glide', beats: 1.2 },
  },
};
export const PLACES = (actor: keyof typeof CAST) => Object.entries(CAST[actor]).map(([step, { x }]) => `${step}:${x}`).join(' ');
