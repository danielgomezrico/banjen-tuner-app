import { CONTACT, HOP_HEIGHT, timeMove, type Cast, type Move } from './marks';
import type { Score } from './score';

type Place = { x: number; y: number; turn: number };

const at = ({ x, y, turn }: Place, sx = 1, sy = 1) => `translate(${x}px,${y}px) rotate(${turn}deg) scale(${sx},${sy})`;
const GRAVITY = 'cubic-bezier(.5,0,.9,.6)';

function framesOf(how: Move, from: Place, to: Place): Keyframe[] {
  const heading = Math.sign(to.x - from.x);
  if (how === 'glide') {
    return [
      { transform: at(from), easing: 'ease-out' },
      { transform: at({ ...from, x: from.x - heading * 6, turn: from.turn - heading * 4 }, 1.04, 0.95), offset: 0.14, easing: 'cubic-bezier(.5,0,.3,1)' },
      { transform: at({ ...to, x: to.x + heading * 10, turn: to.turn + heading * 5 }, 0.98, 1.03), offset: 0.72, easing: 'ease-in-out' },
      { transform: at(to) },
    ];
  }
  const settle: Keyframe[] = [
    { transform: at(to, 1.12, 0.84), offset: CONTACT, easing: 'ease-out' },
    { transform: at({ ...to, y: to.y - 12, turn: to.turn + 2 }, 0.97, 1.05), offset: 0.68, easing: 'ease-in' },
    { transform: at(to, 1.03, 0.96), offset: 0.84, easing: 'ease-out' },
    { transform: at(to) },
  ];
  if (how === 'drop') return [{ transform: at(from), easing: GRAVITY }, ...settle];
  const top = Math.min(from.y, to.y) - Math.abs(to.x - from.x) * HOP_HEIGHT - 60;
  return [
    { transform: at(from), easing: 'ease-out' },
    { transform: at(from, 1.1, 0.86), offset: 0.1, easing: 'cubic-bezier(.2,.6,.5,1)' },
    { transform: at({ x: (from.x + to.x) / 2, y: top, turn: (from.turn + to.turn) / 2 + heading * 12 }, 0.95, 1.07), offset: 0.3, easing: GRAVITY },
    ...settle,
  ];
}

/** Moves the things that live through the whole story from one step's place to the next, with weight. */
export function createActors(root: Element, cast: Cast, score: Score) {
  const elements = new Map(
    Object.keys(cast).map((id) => {
      const el = root.querySelector<SVGElement | HTMLElement>(`[data-actor="${id}"]`);
      if (!el) throw new Error(`The world is missing data-actor="${id}"`);
      return [id, el];
    }),
  );
  const places = new Map<string, Place>();

  /** Mid-move too, so an impatient visitor never sees a jump. */
  function placeNow(el: Element): Place {
    const { a, b, e, f } = new DOMMatrix(getComputedStyle(el).transform);
    return { x: e, y: f, turn: (Math.atan2(b, a) * 180) / Math.PI };
  }

  let shown = -1;
  const orderOf = (step: string) => score.steps.findIndex(({ id }) => id === step);
  /** Where the story had it before this step, for whoever skipped that part. */
  function placeBefore(id: string, step: string): Place | undefined {
    const mark = score.steps.slice(0, orderOf(step)).map((own) => cast[id][own.id]).filter(Boolean).at(-1);
    return mark && { x: mark.x, y: mark.y, turn: mark.turn ?? 0 };
  }

  function send(id: string, step: string, jump: boolean) {
    const mark = cast[id][step];
    const el = elements.get(id)!;
    const to = mark ? { x: mark.x, y: mark.y, turn: mark.turn ?? 0 } : places.get(id);
    if (!to) return;
    const skipped = mark?.leaves && shown !== orderOf(step) - 1;
    const from = (skipped && placeBefore(id, step)) || (places.has(id) ? placeNow(el) : to);
    el.getAnimations().forEach((animation) => animation.cancel());
    places.set(id, to);
    el.style.transform = at(to);
    if (jump || Math.hypot(to.x - from.x, to.y - from.y) < 1) return;
    const { how, delay, duration } = timeMove(score, step, mark ?? to);
    el.animate(framesOf(how, from, to), { duration: duration * 1000, delay: delay * 1000, fill: 'backwards' });
  }

  return {
    send(step: string, jump: boolean) {
      elements.forEach((_, id) => send(id, step, jump));
      shown = orderOf(step);
    },
    /** Who moves on which cue, for the lab. */
    carriersOf: (step: string) =>
      Object.entries(cast).flatMap(([id, marks]) => {
        const { on: cue, how = 'glide', late = 0, leaves = false } = marks[step] ?? {};
        const piece: Element = elements.get(id)!;
        return cue ? [{ cue, piece, late, leaves, contact: how === 'glide' ? 0 : CONTACT }] : [];
      }),
  };
}
