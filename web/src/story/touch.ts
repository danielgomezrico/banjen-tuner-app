import type { Touched } from './drawing';

/** The notes tool/sound rendered into touch.mp3, one per slot: a pentatonic scale of the story's key, so no touch
 *  ever sounds wrong over the music. */
export type TouchNotes = { url: string; notes: number; slot: number };

type Options = {
  story: HTMLElement;
  signal: AbortSignal;
  calm: () => boolean;
  notes: number;
  strike: (note: number, level: number) => void;
  /** What the drawing (the strings) has under a point. */
  drawnAt?: (x: number, y: number) => Touched | undefined;
};

const SQUASH: Keyframe[] = [
  { scale: '1 1', easing: 'ease-out' },
  { scale: '1.1 .86', offset: 0.14, easing: 'cubic-bezier(.3,0,.4,1)' },
  { scale: '.94 1.09', offset: 0.36 },
  { scale: '1.04 .965', offset: 0.58 },
  { scale: '.99 1.012', offset: 0.78 },
  { scale: '1 1' },
];
const TAP_SLOP = 8;

/** Everything marked data-touch, and every actor of a drawn world, answers a tap at once: it gives way, sings a note and ticks in the hand. */
export function answerTouches({ story, signal, calm, notes, strike, drawnAt }: Options) {
  let last = Math.floor(notes / 2);
  let down: { x: number; y: number } | undefined;

  function answer({ note, squash }: Touched) {
    // Wanders to a neighbour instead of jumping about, so a run of touches turns into a tune.
    const step = (Math.random() < 0.5 ? -1 : 1) * (Math.random() < 0.7 ? 1 : 2);
    last = last + step < 0 || last + step >= notes ? last - step : last + step;
    strike(note === undefined ? last : note % notes, 0.9 + Math.random() * 0.1);
    navigator.vibrate?.(8);
    if (!calm()) squash();
  }
  function touched(target: EventTarget | null, x: number, y: number): Touched | undefined {
    const piece = target instanceof Element && target.closest('[data-touch]');
    if (!piece) return target instanceof Element && target.closest('.scene') ? drawnAt?.(x, y) : undefined;
    const own = piece.getAttribute('data-touch');
    return { note: own ? Number(own) : undefined, squash: () => piece.animate(SQUASH, { duration: 620 }) };
  }

  story.addEventListener('pointerdown', ({ clientX, clientY, target, pointerType }) => {
    down = { x: clientX, y: clientY };
    const piece = touched(target, clientX, clientY);
    // A finger may be starting a swipe. A mouse button never is.
    if (piece && pointerType === 'mouse') answer(piece);
  }, { signal });
  // A real button over something drawn: the keyboard and screen readers press it, a finger goes through to the drawing.
  story.addEventListener('click', ({ target }) => {
    const button = target instanceof Element && target.closest('button[data-of]');
    if (!button) return;
    const { left, top, width, height } = button.getBoundingClientRect();
    const found = drawnAt?.(left + width / 2, top + height / 2);
    if (found) answer(found);
  }, { signal });
  // A pressed mouse strums: every string it crosses sings once.
  let crossed: number | undefined;
  story.addEventListener('pointermove', ({ clientX, clientY, target, pointerType, buttons }) => {
    if (pointerType !== 'mouse' || !(buttons & 1) || !(target instanceof Element) || target.closest('[data-touch]')) return;
    const found = drawnAt?.(clientX, clientY);
    if (found && found.note !== crossed) answer(found);
    crossed = found?.note;
  }, { signal });
  story.addEventListener('pointerup', ({ clientX, clientY, target, pointerType }) => {
    if (!down || pointerType === 'mouse' || Math.hypot(clientX - down.x, clientY - down.y) > TAP_SLOP) return;
    const piece = touched(target, clientX, clientY);
    if (piece) answer(piece);
  }, { signal });
}
