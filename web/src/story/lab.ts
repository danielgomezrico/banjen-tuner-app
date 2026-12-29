import type { Clock } from './clock';
import { stepOfCue, stepOfPiece } from './cue';
import type { Drawing } from './drawing';
import type { Score } from './score';
import type { Stage } from './stage';

type Options = {
  story: HTMLElement;
  score: Score;
  stage: Stage;
  clock: Clock;
  drawing?: Drawing;
  go: (index: number) => void;
  startedAt: () => number;
  stop: () => void;
};
type Late = { cue: string; ms: number };

/** How much of a cue's piece has to be inside the frame for its sound to have a visible cause. */
const ENOUGH = 0.6;

function shareInView({ left, right, top, bottom, width, height }: DOMRect) {
  const wide = Math.min(right, innerWidth) - Math.max(left, 0);
  const high = Math.min(bottom, innerHeight) - Math.max(top, 0);
  // A piece larger than the frame is in view when it fills it.
  return width && height ? (Math.max(0, wide) / Math.min(width, innerWidth)) * (Math.max(0, high) / Math.min(height, innerHeight)) : 0;
}

/** How much of the smaller of two bubbles may lie under the other: their boxes are squarer than they are. */
const TOUCHING = 0.04;

function shareCovered(a: DOMRect, b: DOMRect) {
  const wide = Math.min(a.right, b.right) - Math.max(a.left, b.left);
  const high = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
  return (Math.max(0, wide) * Math.max(0, high)) / Math.min(a.width * a.height, b.width * b.height);
}

/** Not split on spaces: some languages have none. */
function wordsIn(piece: Element) {
  const segments = new Intl.Segmenter(document.documentElement.lang || undefined, { granularity: 'word' }).segment(piece.textContent ?? '');
  return [...segments].filter(({ isWordLike }) => isWordLike).length;
}

/** What a step gives to read and the second it shows up, so the time to read it counts from there. */
function readsOf(step: Element, pieces: HTMLElement[], secondOf: (piece: HTMLElement) => number) {
  const blocks = [...step.querySelectorAll('[data-words],.line')].map((block) => ({
    key: 'caption', words: wordsIn(block), at: block.matches('.line') ? parseFloat(getComputedStyle(block).animationDelay) : 0,
  }));
  const rest = { key: 'caption', words: Math.max(0, wordsIn(step) - blocks.reduce((sum, { words }) => sum + words, 0)), at: 0 };
  const labels = pieces.filter((piece) => !step.contains(piece) && !piece.parentElement!.closest('[data-cue]')).map((piece) => ({ key: piece.dataset.cue!, words: wordsIn(piece), at: secondOf(piece) }));
  return [...blocks, rest, ...labels].filter(({ words }) => words);
}

/** For scripts/probe.py, on pages opened with #lab: measures a step and holds it still on any beat. */
export function openLab({ story, score, stage, clock, drawing, go, startedAt, stop }: Options) {
  const indexOf = (id: string) => score.steps.findIndex((step) => step.id === id);
  const running = () =>
    story.getAnimations({ subtree: true }).filter((animation) => {
      const target = animation.effect instanceof KeyframeEffect && animation.effect.target;
      return target && !target.closest('.dock,.bars,.bye');
    });

  async function enter(id: string) {
    for (const animation of story.getAnimations({ subtree: true })) if (animation instanceof CSSTransition) animation.finish();
    go(indexOf(id));
    stop();
    await drawing?.settle();
  }

  const lab = {
    /** Each step with three beats worth a picture: the cut, the middle, and just after its last event or later. */
    steps: score.steps.map(({ id, loopFrom, cues }) => ({
      id,
      beats: [0.4, 0.45 * loopFrom, Math.max(0.8 * loopFrom, Math.max(...Object.values(cues)) + 0.2)].map((beat) => Number(beat.toFixed(2))),
    })),
    async probe(id: string) {
      await enter(id);
      // Not a fixed wait: on a busy machine an animation may still have no start, which would read as the start of the page.
      await Promise.all(running().map((animation) => animation.ready.catch(() => {})));
      const late: Late[] = [];
      const periods = new Set<number>();
      let loops = 0;
      for (const animation of running()) {
        const { delay = 0, duration = 0, iterations } = animation.effect!.getComputedTiming();
        const target = (animation.effect as KeyframeEffect).target as HTMLElement;
        if (iterations === Infinity) {
          loops++;
          periods.add(Math.round(Number(duration)));
          continue;
        }
        const { cue, late: beats = '0', anticipate = '0' } = target.dataset;
        if (!cue || !(animation instanceof CSSAnimation) || stepOfPiece(target) !== id) continue;
        const wanted = score.secondsAt(score.beatOf(id, cue) + Number(beats) - Number(anticipate)) * 1000;
        late.push({ cue, ms: Math.round(Number(animation.startTime) - startedAt() + Number(delay) - wanted) });
      }
      for (const { cue, piece, late: beats, contact } of stage.carriersOf(id)) {
        const move = piece.getAnimations().find((animation) => !(animation instanceof CSSAnimation) && !(animation instanceof CSSTransition));
        if (!move) continue;
        const { delay = 0, duration = 0 } = move.effect!.getComputedTiming();
        const wanted = score.secondsAt(score.beatOf(id, cue) + beats) * 1000;
        late.push({ cue, ms: Math.round(Number(move.startTime) - startedAt() + Number(delay) + Number(duration) * contact - wanted) });
      }
      const pieces = [...story.querySelectorAll<HTMLElement>('[data-cue]')].filter((piece) => stepOfPiece(piece) === id);
      const carriers = [...pieces.map((piece) => ({ cue: piece.dataset.cue!, piece: piece as Element })), ...stage.carriersOf(id)];
      const leaving = stage.carriersOf(id).filter(({ leaves }) => leaves);
      const shareOf = ({ cue, piece }: { cue: string; piece: Element }) => ({ cue, share: shareInView(piece.getBoundingClientRect()), text: !!piece.textContent?.trim() });
      const departures: ReturnType<typeof shareOf>[] = [];
      for (const { cue, piece } of leaving) {
        await lab.freeze(id, score.beatOf(id, cue));
        departures.push(...carriers.filter((own) => piece.contains(own.piece)).map(shareOf));
      }
      await lab.freeze(id, score.paceOf(id).loopFrom - 0.1);
      const { late: drawnLate = [], drawn = [], placed = [], idle = [] } = drawing?.measure(id) ?? {};
      idle.forEach((beats) => periods.add(Math.round(beats * score.beat * 1000)));
      const rests = [
        ...departures,
        ...carriers.filter((own) => !leaving.some(({ piece }) => piece.contains(own.piece))).map(shareOf),
        ...placed.map(({ cue, box }) => ({ cue, share: shareInView(box), text: false })),
      ];
      const cropped = [...new Set(rests.map(({ cue }) => cue))].filter((cue) => {
        const shares = rests.filter((own) => own.cue === cue);
        return shares.every(({ share }) => share < ENOUGH) || shares.some(({ share, text }) => text && share < 0.98);
      });
      const bubbles = pieces.filter((piece) => piece.matches('.bubble')).map((piece) => ({ cue: piece.dataset.cue!, box: (piece.querySelector('.room') ?? piece).getBoundingClientRect() }));
      const crowded = bubbles.flatMap((one, i) => bubbles.slice(i + 1).filter((other) => shareCovered(one.box, other.box) > TOUCHING).map((other) => [one.cue, other.cue]));
      return {
        id,
        reads: readsOf(story.querySelector(`.step[data-step-id="${id}"]`)!, pieces, ({ dataset }) => score.secondsAt(score.beatOf(id, dataset.cue!) + Number(dataset.late ?? 0))),
        late: [...late, ...drawnLate],
        loops: loops + idle.length,
        periods: periods.size,
        drawn: [...new Set([...rests.map(({ cue }) => cue), ...stage.cuesOf(id), ...drawn])],
        cropped,
        crowded,
        // A canvas nobody passed as `draw` cannot be measured.
        canvas: !drawing && !!story.querySelector('.world canvas'),
      };
    },
    /** Holds a step on a beat, for a picture of exactly that moment. */
    async freeze(id: string, beat: number) {
      if (story.dataset.step !== id) await enter(id);
      clock.freeze(beat);
      stage.frameAt(id, beat);
      const now = score.secondsAt(beat) * 1000;
      for (const animation of story.getAnimations({ subtree: true })) {
        animation.pause();
        const isPast = (stepOfCue(animation) ?? id) !== id && animation.effect!.getTiming().iterations !== Infinity;
        if (isPast) animation.finish();
        else animation.currentTime = now;
      }
      await drawing?.settle();
      await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
      return true;
    },
  };
  Object.assign(window, { lab });
}
