type Options = {
  story: HTMLElement;
  button: HTMLElement;
  labels: Record<'playing' | 'paused' | 'ended', string>;
  signal: AbortSignal;
  startsOn: boolean;
  advance: () => void;
  replay: () => void;
};
/** `time` is how long the step stays before the story moves on by itself, and `repeat` how often it can leave on the beat after a pause. Both in ms. */
type Step = { bar?: HTMLElement; isLast: boolean; startedAt: number; time: number; repeat: number };

/** Moves the story on by itself. The button's ring and the step's bar are the clock, so what they show is always the time left. */
export function createAutoplay({ story, button, labels, signal, startsOn, advance, replay }: Options) {
  const ring = button.querySelector('.dial')!;
  let on = startsOn;
  let present = true;
  let step: Step = { isLast: false, startedAt: 0, time: 1, repeat: 1 };
  let clock: Animation[] = [];

  /** Someone on the keyboard is on a link of this step, which would vanish under them. */
  const isOnLink = () => !!story.querySelector('.step.on :focus-visible');

  function createClock() {
    const timing: KeyframeAnimationOptions = { duration: step.time, fill: 'both' };
    const main = ring.animate({ strokeDashoffset: [1, 0] }, timing);
    main.onfinish = advance;
    const bar = step.bar
      ?.querySelector('i')
      ?.animate({ transform: ['scaleX(0)', 'none'] }, { ...timing, pseudoElement: '::before' });
    return bar ? [main, bar] : [main];
  }

  /** The scene keeps repeating its last bars during a pause, so after one the clock runs a bit faster
   *  or slower to end where a repeat ends. The next step then starts on the beat. */
  function runClock(entering: boolean) {
    if (!clock.length) clock = createClock();
    const left = step.time - Number(clock[0].currentTime ?? 0);
    const elapsed = performance.now() - step.startedAt;
    // A slow phone needs a moment to draw a step it enters. That is not a pause: it still leaves on the first bar.
    const slack = entering ? step.time / 2 : Math.min(100, left / 2);
    const repeats = Math.ceil((elapsed + left - slack - step.time) / step.repeat);
    const end = step.time + Math.max(0, repeats) * step.repeat;
    const rate = left / Math.max(1, end - elapsed);
    clock.forEach((animation) => {
      animation.playbackRate = rate;
      animation.play();
    });
  }

  function clear() {
    clock.forEach((animation) => animation.cancel());
    clock = [];
  }

  function sync(entering = false) {
    const state = step.isLast ? 'ended' : on ? 'playing' : 'paused';
    button.dataset.state = state;
    button.setAttribute('aria-label', labels[state]);
    const runs = state === 'playing' && present && !isOnLink();
    if (!runs) clock.forEach((animation) => animation.pause());
    else if (clock[0]?.playState !== 'running') runClock(entering);
  }

  function enter(next: Step) {
    clear();
    step = next;
    sync(true);
  }

  button.addEventListener('click', () => {
    if (step.isLast) {
      on = true;
      replay();
      return;
    }
    on = !on;
    sync();
  }, { signal });
  // A step that leaves takes the place of a keyboard or a screen reader with it.
  addEventListener('keydown', ({ key }) => {
    if (key !== 'Tab' || scrollY > 2) return;
    on = false;
    sync();
  }, { signal });
  story.addEventListener('focusin', () => sync(), { signal });
  story.addEventListener('focusout', () => sync(), { signal });

  return {
    enter,
    clear,
    setPresent(value: boolean) {
      present = value;
      sync();
    },
  };
}
