import { stepCampaign } from './campaign';
import type { Page } from './page';
import score from './score.json';
import { appStoreLink, playLink } from './store';
import { STRINGS } from './wire';

/** What each page has to know about the others: where they are and what their readers call them. */
export type Language = { lang: string; path: string; name: string };

const STORAGE_KEY = 'banjen:lang';
const COLORS = [...STRINGS].reverse().map(({ color }) => color);

/** Google does not know regions such as 419, so the Latin American page stands for all Spanish that is not from Spain. */
export const hreflang = (lang: string) => (lang === 'es-419' ? 'es' : lang);

export const isRootPath = () => location.pathname === '/' || location.pathname === '/index.html';

/** The page a reader would pick: their exact language first, then the first page in the same one. */
export function preferred(pages: Language[], wanted: readonly string[]) {
  const base = (lang: string) => lang.toLowerCase().split('-')[0];
  for (const want of wanted) {
    const found = pages.find(({ lang }) => lang.toLowerCase() === want.toLowerCase()) ?? pages.find(({ lang }) => base(lang) === base(want));
    if (found) return found;
  }
}

function savedLanguage(pages: Language[]) {
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    return saved ? preferred(pages, [saved]) : undefined;
  } catch {
    return undefined;
  }
}

export function rememberLanguage(lang: string) {
  try {
    localStorage.setItem(STORAGE_KEY, lang);
  } catch {
    // Ignore storage failures in restricted contexts.
  }
}

/** Saves manual language choices before normal link navigation updates the URL. */
export function bindLanguageLinks() {
  document.addEventListener('click', (event) => {
    const link = (event.target as Element | null)?.closest<HTMLAnchorElement>('#langs a[lang], #languages a[lang], .langs a.own[lang]');
    if (link?.lang) rememberLanguage(link.lang);
  });
}

/** Puts the reader's own language next to the menu when this page is in another one. Nobody is sent anywhere unasked. */
export function offerLanguage(link: HTMLAnchorElement, pages: Language[], root: string) {
  const own = savedLanguage(pages) ?? preferred(pages, navigator.languages);
  if (!own || own.lang === document.documentElement.lang) return;
  Object.assign(link, { href: `${root || './'}${own.path}`, lang: own.lang, hreflang: hreflang(own.lang), textContent: own.name.replace(/ \(.*/, ''), hidden: false });
}

function setPlayLine(el: Element, line: string) {
  const [names, ...rest] = line.split('.');
  const nodes: (string | Node)[] = [];
  names.split(', ').forEach((name, i) => {
    if (i) nodes.push(', ');
    const span = document.createElement('span');
    span.className = 'note-name';
    span.style.setProperty('--c', COLORS[i]);
    span.textContent = name;
    nodes.push(span);
  });
  if (rest.length) nodes.push(`.${rest.join('.')}`);
  el.replaceChildren(...nodes);
}

/** Swaps all rendered copy in-place on `/` without touching the URL or history. */
export function applyCopy(story: HTMLElement, copy: Page) {
  document.documentElement.lang = copy.lang;
  document.title = copy.title;
  document.querySelector('meta[name="description"]')?.setAttribute('content', copy.description);
  const skip = document.querySelector('.skip');
  if (skip) skip.textContent = copy.skip;
  story.setAttribute('aria-label', copy.aria);

  score.steps.forEach(({ id }, i) => {
    const step = copy.steps[id as keyof Page['steps']] as { name: string; title: string; line: string; scene: string; cta?: string; small?: string };
    const article = story.querySelector<HTMLElement>(`.step[data-step-id="${id}"]`);
    if (!article) return;
    article.dataset.name = step.name;
    article.dataset.scene = step.scene;
    const heading = article.querySelector('[data-words]');
    if (heading) heading.textContent = step.title;
    const line = article.querySelector('p.line');
    if (line) {
      if (id === 'play') setPlayLine(line, step.line);
      else line.textContent = step.line;
    }
    const cta = article.querySelector<HTMLAnchorElement>('a.cta.line');
    if (cta && step.cta) {
      cta.textContent = step.cta;
      cta.dataset.store = appStoreLink(`${copy.lang}-${id}`);
      cta.href = playLink(id, copy, stepCampaign(i + 1));
    }
    const small = article.querySelector('p.small.line');
    if (small && step.small) small.textContent = step.small;
  });

  const group = story.querySelector('.step[data-step-id="rest"] [role="group"]');
  if (group) {
    group.setAttribute('aria-label', copy.strings.label);
    group.querySelectorAll<HTMLButtonElement>('button.string').forEach((btn, i) => {
      if (copy.strings.each[i]) btn.setAttribute('aria-label', copy.strings.each[i]);
    });
  }

  const langButton = story.querySelector<HTMLButtonElement>('.langs button');
  if (langButton) {
    langButton.setAttribute('aria-label', `${copy.languages}: ${copy.name}`);
    const span = langButton.querySelector('span');
    if (span) span.textContent = copy.name.replace(/ \(.*/, '');
  }

  const dock = story.querySelector<HTMLAnchorElement>('[data-dock]');
  if (dock) {
    dock.textContent = copy.get;
    dock.dataset.store = appStoreLink(`${copy.lang}-dock`);
    dock.href = playLink('dock', copy, stepCampaign(1));
  }

  const scene = story.querySelector('.scene');
  if (scene) {
    scene.setAttribute('aria-label', copy.steps.cover.scene);
    scene.querySelectorAll<SVGTextElement>('[data-slip]').forEach((el) => {
      const key = el.dataset.slip as keyof Page['slips'];
      if (copy.slips[key]) el.textContent = copy.slips[key];
    });
  }

  const tuningsHeading = document.querySelector('#tunings');
  if (tuningsHeading) tuningsHeading.textContent = copy.after.tunings;
  document.querySelectorAll<HTMLLIElement>('.tunings li[data-tuning]').forEach((li) => {
    const key = li.dataset.tuning as keyof Page['after']['names'];
    const name = copy.after.names[key];
    if (name && li.lastChild?.nodeType === Node.TEXT_NODE) li.lastChild.textContent = ` ${name}`;
  });

  const answersHeading = document.querySelector('#answers');
  if (answersHeading) answersHeading.textContent = copy.after.answersTitle;
  const dl = document.querySelector('.answers dl');
  if (dl) {
    dl.replaceChildren(...copy.after.answers.map(([ask, answer]) => {
      const wrap = document.createElement('div');
      const dt = document.createElement('dt');
      const dd = document.createElement('dd');
      dt.textContent = ask;
      dd.textContent = answer;
      wrap.append(dt, dd);
      return wrap;
    }));
  }

  const endHeading = document.querySelector('#end');
  if (endHeading) endHeading.textContent = copy.after.endTitle;
  const endLine = document.querySelector('.end p');
  if (endLine) endLine.textContent = copy.after.end;
  const endPlay = document.querySelector<HTMLAnchorElement>('.end .stores a.cta:not(.apple)');
  if (endPlay) {
    endPlay.textContent = copy.steps.cover.cta;
    endPlay.dataset.store = appStoreLink(`${copy.lang}-end`);
    endPlay.href = playLink('end', copy);
  }
  const endApple = document.querySelector<HTMLAnchorElement>('.end .stores a.cta.apple');
  if (endApple) {
    endApple.textContent = copy.apple;
    endApple.href = appStoreLink(`${copy.lang}-end`);
  }

  for (const selector of ['#languages', '#langs']) {
    const container = document.querySelector(selector);
    if (!container) continue;
    container.setAttribute('aria-label', copy.languages);
    container.querySelectorAll<HTMLAnchorElement>('a[lang]').forEach((a) => {
      if (a.lang === copy.lang) a.setAttribute('aria-current', 'page');
      else a.removeAttribute('aria-current');
    });
  }

  const privacy = document.querySelector<HTMLAnchorElement>('[data-foot="privacy"]');
  if (privacy) privacy.textContent = copy.after.privacy;
  const terms = document.querySelector<HTMLAnchorElement>('[data-foot="terms"]');
  if (terms) {
    terms.textContent = copy.after.terms;
    terms.href = `${copy.path}terms/`;
  }
  const code = document.querySelector<HTMLAnchorElement>('[data-foot="code"]');
  if (code) code.textContent = copy.after.code;
}

/** On `/` only, swaps copy in-place to stored preference or browser language without changing the URL. */
export async function localizeRoot(story: HTMLElement, pages: Language[], root: string): Promise<Page | undefined> {
  if (!isRootPath()) return undefined;
  const target = savedLanguage(pages) ?? preferred(pages, navigator.languages);
  if (!target || target.lang === document.documentElement.lang) return undefined;
  try {
    const response = await fetch(`${root}copy/${target.lang}.json`);
    if (!response.ok) return undefined;
    const copy = (await response.json()) as Page;
    applyCopy(story, copy);
    return copy;
  } catch {
    return undefined;
  }
}
