import { createActors } from './actors';
import { stepOfCue, stepOfPiece } from './cue';
import type { Cast } from './marks';
import type { Score, Shot } from './score';

/** Drives the one world every step shares: light, places, camera, hits and actors. story.css draws the cuts. */
export function createStage(story: HTMLElement, score: Score, cast: Cast, isCalm: () => boolean) {
  const world = story.querySelector<HTMLElement>('.world')!;
  const camera = world.querySelector<HTMLElement>('.camera')!;
  const ground = world.querySelector<HTMLElement>('.jolt')!;
  const pieces = [...world.querySelectorAll<HTMLElement | SVGElement>('[data-in]')];
  const actors = createActors(world, cast, score);
  const belongs = (piece: Element, step: string) => piece.getAttribute('data-in')!.split(' ').includes(step);
  let timers: number[] = [];

  const frame = ({ x, y, zoom }: Shot) =>
    (camera.style.transform = `translate(${x * (1 - zoom)}%,${y * (1 - zoom)}%) scale(${zoom})`);

  function film(step: string) {
    const { shots = [], hits = {} } = score.stepOf(step);
    for (const shot of shots) {
      if (!shot.on || isCalm()) frame(shot);
      else timers.push(window.setTimeout(frame, score.secondsAt(score.beatOf(step, shot.on)) * 1000, shot));
    }
    ground.style.animation = Object.entries(hits)
      .map(([cue, force]) => {
        const kind = force > 6 ? 'jolt-hard' : force > 3 ? 'jolt' : 'jolt-soft';
        return `${kind} ${score.beat / 2}s ${score.secondsAt(score.beatOf(step, cue)).toFixed(3)}s`;
      })
      .join();
  }

  /** A piece of several steps is never taken off between them. What it had yet to do in the step before would happen in
   *  this one, unheard, and what it does in this one would not happen again for someone who comes back. */
  function rewind(piece: Element, step: string) {
    for (const animation of piece.getAnimations({ subtree: true })) {
      if (!(animation instanceof CSSAnimation) || (stepOfCue(animation) ?? step) === step) continue;
      const { iterations, delay = 0, localTime } = animation.effect!.getComputedTiming();
      if (iterations !== Infinity && Number(localTime) < delay) animation.finish();
    }
    return [piece, ...piece.querySelectorAll('[data-cue]')].filter((own) => own.matches('[data-cue]') && stepOfPiece(own) === step);
  }

  function clear() {
    timers.forEach(clearTimeout);
    timers = [];
  }

  return {
    clear,
    /** The shot a step is on at a beat. */
    frameAt(step: string, beat: number) {
      clear();
      const shot = score.stepOf(step).shots?.findLast(({ on }) => !on || score.beatOf(step, on) <= beat);
      if (shot) frame(shot);
    },
    carriersOf: actors.carriersOf,
    /** Cues the whole frame answers: shakes and shots. */
    cuesOf(step: string) {
      const { shots = [], hits = {} } = score.stepOf(step);
      return [...Object.keys(hits), ...shots.flatMap(({ on }) => on ?? [])];
    },
    show(step: string, from?: string) {
      clear();
      const order = (id: string) => score.steps.findIndex((own) => own.id === id);
      delete story.dataset.cut;
      const again = pieces.filter((piece) => belongs(piece, step) && piece.classList.contains('on')).flatMap((piece) => rewind(piece, step));
      again.forEach((piece) => piece.classList.add('rewind'));
      for (const piece of pieces) {
        piece.classList.toggle('bye', !belongs(piece, step) && piece.classList.contains('on'));
        // A piece that stays keeps its entrance. One that belongs to several steps enters only once.
        if (!belongs(piece, step)) piece.classList.remove('on');
      }
      film(step);
      // Makes the browser take the styles set so far, so the ones that follow animate on their own.
      void world.offsetWidth;
      again.forEach((piece) => piece.classList.remove('rewind'));
      story.style.setProperty('--turn', `${(score.turnOf(step) * score.beat).toFixed(3)}s`);
      story.dataset.step = step;
      story.style.setProperty('--way', from && order(from) > order(step) ? '-1' : '1');
      if (from) story.dataset.cut = score.stepOf(step).cut;
      pieces.filter((piece) => belongs(piece, step)).forEach((piece) => piece.classList.add('on'));
      actors.send(step, isCalm() || !from);
    },
    /** Puts every animation of the step on the same clock as its music, whenever the browser got to start it. */
    startTogether(startedAt: number) {
      for (const animation of story.getAnimations({ subtree: true })) {
        if (animation instanceof CSSTransition || !(animation.effect instanceof KeyframeEffect)) continue;
        const { target } = animation.effect;
        if (target?.closest('.bye,.dock,.bars')) continue;
        const repeats = animation.effect.getTiming().iterations === Infinity;
        if (repeats || animation.startTime === null) animation.startTime = startedAt;
      }
    },
  };
}
export type Stage = ReturnType<typeof createStage>;
