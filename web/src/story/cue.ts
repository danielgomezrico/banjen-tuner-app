import type { Score } from './score';

const seconds = (value: number) => `${Number(value.toFixed(3))}s`;

/** When a piece enters, `late` beats after its cue, and when it moves again in the part that repeats. */
export function cueTimes(score: Score, step: string, cue: string, late = 0) {
  const at = score.secondsAt(score.beatOf(step, cue) + late);
  return { '--d': seconds(at), '--again': seconds(at + score.loopStart) };
}

/** The step a piece of the world belongs to: the first one named by the nearest data-in or data-step. */
export function stepOfPiece(piece: Element) {
  const owner = piece.closest<HTMLElement>('[data-in],[data-step-id]');
  const id = owner?.dataset.in?.split(' ')[0] ?? owner?.dataset.stepId;
  if (!id) throw new Error(`A piece with data-cue="${(piece as HTMLElement).dataset.cue}" is outside every step`);
  return id;
}

/** Turns data-cue="fall" data-late="0.5" into the delays story.css reads. */
export function bindCues(root: Element, score: Score) {
  for (const piece of root.querySelectorAll<HTMLElement | SVGElement>('[data-cue]')) {
    const { cue = '', late = '0' } = piece.dataset;
    for (const [name, value] of Object.entries(cueTimes(score, stepOfPiece(piece), cue, Number(late)))) {
      piece.style.setProperty(name, value);
    }
  }
}

/** Splits a title so it can be spoken word by word, on the beat. */
export function splitWords(title: Element) {
  const words = (title.textContent ?? '').trim().split(/\s+/);
  title.replaceChildren(
    ...words.flatMap((word, i) => {
      const span = document.createElement('span');
      span.className = 'word';
      span.style.setProperty('--w', String(i));
      span.textContent = word;
      return i ? [' ', span] : [span];
    }),
  );
}
