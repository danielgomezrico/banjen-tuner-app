type Direction = 1 | -1;
type Options = {
  signal: AbortSignal;
  /** Whether the story takes a gesture in this direction, or the page scrolls. */
  owns: (direction: Direction) => boolean;
  step: (direction: Direction) => void;
};

const SWIPE = 28;
/** Longer than the gap left by a finger going back to the top of the wheel, in ms. */
const WHEEL_PAUSE = 400;
const FORWARD = ['ArrowDown', 'PageDown', 'ArrowRight'];
const BACK = ['ArrowUp', 'PageUp', 'ArrowLeft'];

export const isAtTop = () => scrollY <= 2;
const within = (target: EventTarget | null, selector: string) => target instanceof Element && !!target.closest(selector);
const directionOf = (delta: number): Direction => (delta > 0 ? 1 : -1);

/** One gesture moves one step, whatever its length. */
export function listenToGestures({ signal, owns, step }: Options) {
  const passive = { passive: true, signal };
  const active = { passive: false, signal };

  let touch: { x: number; y: number; owned: boolean | null; used: boolean } | null = null;
  addEventListener('touchstart', ({ touches }) => {
    touch = touches.length === 1 ? { x: touches[0].clientX, y: touches[0].clientY, owned: null, used: false } : null;
  }, passive);
  addEventListener('touchmove', (event) => {
    if (!touch) return;
    const dy = touch.y - event.touches[0].clientY;
    const dx = touch.x - event.touches[0].clientX;
    if (touch.owned === null) {
      if (Math.abs(dy) < 3 && Math.abs(dx) < 3) return;
      touch.owned = Math.abs(dy) >= Math.abs(dx) && owns(directionOf(dy));
    }
    if (!touch.owned) return;
    if (event.cancelable) event.preventDefault();
    if (touch.used || Math.abs(dy) <= SWIPE) return;
    touch.used = true;
    step(directionOf(dy));
  }, active);
  const release = () => {
    touch = null;
  };
  addEventListener('touchend', release, passive);
  addEventListener('touchcancel', release, passive);

  // Only a pause ends a roll: mouse acceleration and trackpad inertia make its deltas grow and shrink on their own.
  // Event time, not handler time, so a slow frame doesn't pass for a pause.
  let lastWheel = -Infinity;
  let armed = true;
  addEventListener('wheel', (event) => {
    if (event.ctrlKey) return;
    if (event.timeStamp - lastWheel > WHEEL_PAUSE) armed = true;
    lastWheel = event.timeStamp;
    if (!event.deltaY || Math.abs(event.deltaX) > Math.abs(event.deltaY)) return;
    if (!isAtTop()) {
      armed = false;
      return;
    }
    if (!armed) {
      event.preventDefault();
      return;
    }
    const direction = directionOf(event.deltaY);
    if (!owns(direction)) return;
    event.preventDefault();
    armed = false;
    step(direction);
  }, active);

  addEventListener('keydown', (event) => {
    if (event.defaultPrevented || event.metaKey || event.ctrlKey || event.altKey) return;
    if (within(event.target, 'input,textarea,select')) return;
    const space = event.key === ' ';
    if (space && within(event.target, 'summary,button,a')) return;
    const forward = FORWARD.includes(event.key) || (space && !event.shiftKey);
    if (!forward && !space && !BACK.includes(event.key)) return;
    const direction = forward ? 1 : -1;
    if (!owns(direction)) return;
    event.preventDefault();
    if (!event.repeat) step(direction);
  }, { signal });
}
