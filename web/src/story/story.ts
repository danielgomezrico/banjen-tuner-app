import { createAutoplay } from './autoplay';
import { createClock } from './clock';
import { addControls, type Labels } from './controls';
import { bindCues, splitWords } from './cue';
import type { Draw } from './drawing';
import { isAtTop, listenToGestures } from './gestures';
import { openLab } from './lab';
import type { Cast } from './marks';
import { watchPresence } from './presence';
import { readScore, type ScoreFile } from './score';
import { createSoundtrack } from './soundtrack';
import { createStage } from './stage';
import { answerTouches, type TouchNotes } from './touch';

export type StoryOptions = {
  score: ScoreFile;
  /** One file per step id, rendered by tool/sound. */
  music: Record<string, string>;
  labels: Labels;
  cast?: Cast;
  touch?: TouchNotes;
  /** For a world drawn frame by frame: kit/clay, or your own canvas. */
  draw?: Draw;
  /** A step came up, by itself or by the visitor: analytics. */
  onStep?: (step: string, by: 'auto' | 'visitor') => void;
};

/** A step that starts this close to the end of a repeat, in ms, belongs right on it. */
const SEAM = 100;

/** Plays the markup in `story`: see kit/example/index.html for what it expects. Returns how to stop it. */
export function playStory(story: HTMLElement, options: StoryOptions) {
  const controller = new AbortController();
  const { signal } = controller;
  const score = readScore(options.score);
  const steps = score.steps.map(({ id }) => {
    const el = story.querySelector<HTMLElement>(`.step[data-step-id="${id}"]`);
    if (!el) throw new Error(`The page is missing .step[data-step-id="${id}"]`);
    return el;
  });
  const last = steps.length - 1;
  const calm = matchMedia('(prefers-reduced-motion:reduce)');
  const isCalm = () => calm.matches;

  story.style.setProperty('--beat', `${score.beat}s`);
  story.style.setProperty('--lead', `${score.lead}s`);
  story.style.setProperty('--loop', String(score.beats - score.loopFrom));
  bindCues(story, score);
  story.querySelectorAll('.step [data-words]').forEach(splitWords);
  story.dataset.live = '';

  const { nav, bars, sound, auto, next } = addControls(story, steps.map((el) => el.dataset.name ?? el.dataset.stepId!), options.labels);
  const stage = createStage(story, score, options.cast ?? {}, isCalm);
  const clock = createClock(score);
  const drawing = options.draw?.({ story, score, clock, isCalm });

  let at = 0;
  let startedAt = performance.now();
  let readyTimer = 0;

  /** How long a step stays and how often it repeats while paused, in ms. */
  const paceOf = (index: number) => {
    const { stay } = score.steps[index];
    return stay
      ? { time: stay * score.beat * 1000, repeat: stay * score.beat * 1000 }
      : { time: score.length * 1000, repeat: score.loopLength * 1000 };
  };

  const autoplay = createAutoplay({
    story,
    button: auto,
    labels: options.labels.auto,
    signal,
    startsOn: !isCalm(),
    advance: () => go(at + 1, 'auto'),
    replay: () => go(1),
  });
  const soundtrack = createSoundtrack({
    story,
    button: sound,
    labels: options.labels.sound,
    signal,
    files: score.steps.map(({ id }) => {
      if (!options.music[id]) throw new Error(`No music for step "${id}"`);
      return options.music[id];
    }),
    length: score.length,
    loopStart: score.loopStart,
    startsOn: !isCalm(),
  });
  watchPresence(story, signal, (present) => {
    autoplay.setPresent(present);
    soundtrack.setPresent(present);
    drawing?.setPresent(present);
  });

  const { touch } = options;
  if (touch) {
    const sprite = { url: touch.url, slot: touch.slot, fileLength: touch.slot * touch.notes };
    let ready = false;
    answerTouches({
      story,
      signal,
      calm: isCalm,
      notes: touch.notes,
      strike: (note, level) => soundtrack.strike(sprite, note, level),
      drawnAt: drawing?.touchAt,
    });
    // The first touch also wakes the sound, so by the second the notes are there.
    addEventListener('pointerdown', () => {
      if (!ready) setTimeout(() => soundtrack.prepare(sprite), 300);
      ready = true;
    }, { signal });
  }

  /** On its own the story moves on exactly at the end of a bar, not when the browser got to say so. */
  function startTime(from: number, by: 'auto' | 'visitor') {
    const now = performance.now();
    if (by === 'visitor') return now;
    const { repeat } = paceOf(from);
    const seam = startedAt + Math.round((now - startedAt) / repeat) * repeat;
    return Math.abs(now - seam) < SEAM ? seam : now;
  }

  function go(target: number, by: 'auto' | 'visitor' = 'visitor') {
    const index = Math.max(0, Math.min(last, target));
    if (index === at) return;
    const from = at;
    at = index;
    startedAt = startTime(from, by);
    enter(from, by === 'auto' && !score.steps[from].stay);
    options.onStep?.(score.steps[index].id, by);
  }

  function enter(from?: number, seamless = false) {
    const { id } = score.steps[at];
    steps.forEach((el, i) => {
      el.classList.toggle('on', i === at);
      el.toggleAttribute('inert', i !== at);
    });
    stage.show(id, from === undefined ? undefined : score.steps[from].id);
    // Before the clock moves on: what is still in the air leaves from where it is.
    drawing?.show(id, isCalm() || from === undefined);
    clock.start(id, startedAt);
    story.dataset.tone = steps[at].dataset.tone ?? 'dark';
    nav.classList.toggle('off', at === 0);
    bars.forEach((bar, i) => {
      bar.classList.toggle('full', i + 1 < at || (i + 1 === at && isCalm()));
      bar.toggleAttribute('aria-current', i + 1 === at);
      if (i + 1 === at) bar.setAttribute('aria-current', 'step');
    });
    next.classList.remove('ready');
    clearTimeout(readyTimer);
    readyTimer = window.setTimeout(() => next.classList.add('ready'), at ? score.loopStart * 1000 : 1800);
    stage.startTogether(startedAt);
    autoplay.enter({ bar: bars[at - 1], isLast: at === last, startedAt, ...paceOf(at) });
    soundtrack.enter(at, startedAt, seamless ? null : score.steps[at].turn * score.beat);
  }

  next.addEventListener('click', () => {
    if (at < last) go(at + 1);
    else story.nextElementSibling?.scrollIntoView({ behavior: isCalm() ? 'auto' : 'smooth' });
  }, { signal });
  bars.forEach((bar, i) => bar.addEventListener('click', () => go(i + 1), { signal }));
  listenToGestures({
    signal,
    owns: (direction) => isAtTop() && (direction > 0 ? at < last : at > 0),
    step: (direction) => go(at + direction),
  });

  enter();
  if (location.hash === '#lab') {
    openLab({ story, score, stage, clock, drawing, go, startedAt: () => startedAt, stop: () => autoplay.clear() });
  }

  return () => {
    controller.abort();
    stage.clear();
    drawing?.clear();
    autoplay.clear();
    clearTimeout(readyTimer);
    nav.remove();
    next.parentElement!.remove();
    delete story.dataset.live;
  };
}
