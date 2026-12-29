import type { Labels } from './controls';
import { createPlayer, type Sprite, type Track } from './player';

/** What tool/sound/mixer.py adds after a step so its last notes ring over the next one. RING_OUT there. */
const RING_OUT = 2.5;
const CHOICE = 'story-sound';

type Options = {
  story: HTMLElement;
  button: HTMLElement;
  labels: Labels['sound'];
  signal: AbortSignal;
  /** One per step, in story order, each as long as its step. */
  pieces: Omit<Track, 'fileLength'>[];
  /** Someone who asked for less motion gets silence until they ask for sound. */
  startsOn: boolean;
};
type Scene = { step: number; startedAt: number };

/** The story's music and effects. Most browsers keep a page quiet until a tap or a click, so it tries right
 *  away and again on the first of those in the scene. The button shows what can be heard, not what is wanted. */
export function createSoundtrack({ story, button, labels, signal, pieces, startsOn }: Options) {
  const tracks = pieces.map((piece): Track => ({ ...piece, fileLength: piece.length + RING_OUT }));
  const player = createPlayer(render);
  const choice = readChoice();
  let wanted = choice ? choice === 'on' : startsOn;
  let unlocked = false;
  /** The touch that made the browser let sound through: it is heard as soon as it may. */
  let waiting: Parameters<typeof player.strike> | undefined;
  let attempt = 0;
  let present = true;
  let scene: Scene = { step: 0, startedAt: 0 };

  function render() {
    // The sound sleeps then, which is not the browser blocking it.
    if (wanted && !present) return;
    const state = wanted ? player.status() : 'off';
    button.dataset.state = state;
    button.setAttribute('aria-label', labels[state]);
    button.title = labels[state];
  }

  function sync(fade: number | null = 0) {
    render();
    if (!unlocked) return;
    if (!wanted || !present) {
      player.stop();
      return;
    }
    void player.play(tracks[scene.step], scene.startedAt, fade);
    const next = tracks[scene.step + 1];
    if (next) player.prepare(next);
  }

  async function unlock() {
    const own = ++attempt;
    // A blocked attempt stays open until a later one gets through, and then both would start the music.
    const allowed = player.unlock();
    player.prepare(tracks[scene.step]);
    if (!(await allowed) || own !== attempt || signal.aborted) return;
    unlocked = true;
    sync();
    if (waiting) void player.strike(...waiting);
    waiting = undefined;
  }

  function onFirstGesture({ target }: Event) {
    // Whoever presses pause, or walks the page by keyboard, did not ask for music.
    const isScene = target instanceof Element && story.contains(target) && !target.closest('button:not([data-of]),a');
    if (isScene && wanted && present && player.status() === 'blocked') void unlock();
  }
  for (const gesture of ['touchend', 'click']) addEventListener(gesture, onFirstGesture, { signal, passive: true });

  // Some browsers let the sound through as soon as the press begins, before the click tells about it.
  let shown: string | undefined;
  const onPress = () => (shown = button.dataset.state);
  for (const press of ['pointerdown', 'keydown']) button.addEventListener(press, onPress, { signal });
  button.addEventListener('click', () => {
    const state = shown ?? button.dataset.state;
    shown = undefined;
    wanted = state === 'off' || state === 'blocked';
    saveChoice(wanted ? 'on' : 'off');
    if (wanted) void unlock();
    else sync();
  }, { signal });
  signal.addEventListener('abort', player.close);
  sync();
  if (wanted) void unlock();

  return {
    /** `fade`: seconds the step before takes to go quiet, or null to let it ring out. */
    enter(step: number, startedAt: number, fade: number | null) {
      scene = { step, startedAt };
      sync(fade);
    },
    setPresent(value: boolean) {
      if (value === present) return;
      present = value;
      sync();
      // Only what was already playing comes back. By now a press elsewhere on the page may let sound through, and nobody asked.
      if (present && wanted && unlocked) void unlock();
    },
    strike(sprite: Sprite, index: number, level: number) {
      if (!wanted) return;
      if (unlocked) void player.strike(sprite, index, level);
      else waiting = [sprite, index, level];
    },
    prepare: (sprite: Sprite) => player.prepare(sprite),
  };
}

function readChoice() {
  try {
    return localStorage.getItem(CHOICE);
  } catch {
    return null;
  }
}

function saveChoice(choice: 'on' | 'off') {
  try {
    localStorage.setItem(CHOICE, choice);
  } catch {
    // Private mode: the choice lasts for this visit.
  }
}
