export type Labels = {
  steps: string;
  next: string;
  auto: Record<'playing' | 'paused' | 'ended', string>;
  /** What a press does, by what can be heard now. */
  sound: Record<'playing' | 'starting' | 'blocked' | 'off', string>;
};

const SVG = {
  auto: `<svg viewBox="0 0 52 52" aria-hidden="true"><circle class="dial" cx="26" cy="26" r="21" pathLength="1" fill="none" stroke="currentColor" stroke-width="3"/>
<path class="i-playing" d="M18 16H24V36H18ZM28 16H34V36H28Z" fill="currentColor"/><path class="i-paused" d="M20 15L38 26L20 37Z" fill="currentColor" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/>
<path class="i-ended" d="M17 20A11 11 0 1 1 15 27M16 12V21H25" fill="none" stroke="currentColor" stroke-width="3.5" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  sound: `<svg viewBox="0 0 52 52" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="3.5" stroke-linecap="round" stroke-linejoin="round"><path d="M14 22H19L27 15V37L19 30H14Z" fill="currentColor"/>
<path class="w1" d="M32 21.5Q35 26 32 30.5"/><path class="w2" d="M36.5 17.5Q42 26 36.5 34.5"/><path class="x" d="M33 22L41 30M41 22L33 30"/></svg>`,
  next: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 9l7 7 7-7" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
};

function button(kind: string, html: string, label?: string) {
  const el = document.createElement('button');
  el.type = 'button';
  el.className = `ctl ${kind}`;
  el.innerHTML = html;
  if (label) el.setAttribute('aria-label', label);
  return el;
}

/** One bar per step after the cover, a pause button, a sound button and the way on. The story's own `[data-dock]` link
 *  joins them, so the action stays in reach in the steps that have none. */
export function addControls(story: HTMLElement, names: string[], labels: Labels) {
  const nav = document.createElement('nav');
  nav.className = 'bars';
  nav.setAttribute('aria-label', labels.steps);
  const bars = names.slice(1).map((name) => {
    const bar = document.createElement('button');
    bar.type = 'button';
    bar.innerHTML = '<i></i>';
    bar.setAttribute('aria-label', name);
    nav.append(bar);
    return bar;
  });
  const dock = document.createElement('div');
  dock.className = 'dock';
  const sound = button('sound', `${SVG.sound}<span aria-hidden="true"><b></b></span>`);
  sound.querySelector('b')!.textContent = labels.sound.blocked;
  const auto = button('auto', SVG.auto);
  const next = button('next', SVG.next, labels.next);
  const action = story.querySelector<HTMLElement>(':scope > [data-dock]');
  dock.append(sound, auto, ...(action ? [action] : []), next);
  story.append(nav, dock);
  return {
    nav, bars, sound, auto, next,
    remove() {
      if (action) story.append(action);
      nav.remove();
      dock.remove();
    },
  };
}
