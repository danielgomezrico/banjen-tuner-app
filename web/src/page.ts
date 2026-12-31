import type en from '../copy/en.json';
import { LIVE_JS, REPO, appStoreLink, appTags, playLink } from './apps';
import { stepCampaign } from './campaign';
import { hreflang } from './languages';
import score from './score.json';
import { drawScene } from './scene';
import { STRINGS } from './wire';

export type Page = typeof en;
const LIVE = `<script>${LIVE_JS}</script>`;
const DARK = ['hush', 'match', 'rest'];
const SKIES = ['dawn', 'noon', 'heat', 'dim', 'close', 'bright', 'night'];

/** Thickest string first, as players say them. The same list as TuningModel.kt in the version on Google Play. */
const TUNINGS = { standard: 'D G B D', plectrum: 'C G B D', chicago: 'D G B E', openG: 'g D G B D', doubleC: 'g C G C D', modal: 'g D G C D', dropC: 'g C G B D', openD: 'f♯ D F♯ A D' };
const COLORS = [...STRINGS].reverse().map(({ color }) => color);
const notes = (all: string) => {
  const names = all.split(' ');
  return names.map((name, i) => `<span style="--c:${names.length === 5 ? ['#7d8b4a', ...COLORS][i] : COLORS[i]}">${name}</span>`).join('');
};

/** The names of the notes, lowest first, each on its own: banjo.ts lifts the one the phone sounds. */
const nameNotes = (line: string) => {
  const [names, ...rest] = line.split('.');
  return [names.split(', ').map((name, i) => `<span class="note-name" style="--c:${COLORS[i]}">${name}</span>`).join(', '), ...rest].join('.');
};

export { appFiles } from './apps';
export { drawTerms } from './terms';

export function drawPage(copy: Page, locales: Page[], site: string) {
  const root = copy.path ? '../' : '';
  const href = (url: string) => url.replaceAll('&', '&amp;');
  /** A link to Google Play that install.ts turns into the App Store's on an iPhone. */
  const store = (place: string, campaign?: string) => `data-store="${href(appStoreLink(`${copy.lang}-${place}`))}" href="${href(playLink(place, copy, campaign))}"`;
  // The drawn strings answer a finger. These lie on them for the keyboard and for screen readers; banjo.ts keeps them in place.
  const strings = `<div role="group" aria-label="${copy.strings.label}">${copy.strings.each.map((name, i) => `<button type="button" class="string" data-of="${3 - i}" aria-label="${name}"></button>`).join('')}</div>`;
  const steps = score.steps.map(({ id }, i) => {
    const step = copy.steps[id as keyof Page['steps']] as { name: string; title: string; line: string; scene: string; cta?: string; small?: string };
    const title = i ? 'h2' : 'h1';
    return `<article class="step${i ? '' : ' on'}" data-step-id="${id}" data-tone="${DARK.includes(id) ? 'dark' : 'light'}" data-name="${step.name}" data-scene="${step.scene}" aria-labelledby="title-${id}"><div class="caption"${i === 2 ? ' data-cue="phone" data-late="-0.8"' : ''}>
<${title} id="title-${id}" data-words>${step.title}</${title}><p class="line" style="--after:.4">${id === 'play' ? nameNotes(step.line) : step.line}</p>
${step.cta ? `<a class="cta line" data-cue="cta" ${store(id, stepCampaign(i + 1))}>${step.cta}</a>` : ''}${step.small ? `<p class="small line" style="--after:.6">${step.small}</p>` : ''}</div>${id === 'rest' ? strings : ''}</article>`;
  });
  const links = locales.map(({ lang, path, name }) => `<a href="${root || './'}${path}" lang="${lang}" hreflang="${hreflang(lang)}"${lang === copy.lang ? ' aria-current="page"' : ''}>${name}</a>`).join('');
  const { after } = copy;
  return `<!doctype html>
<html lang="${copy.lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>${copy.title}</title>
<meta name="description" content="${copy.description}">
<meta name="theme-color" content="#fdf3e3">
<link rel="icon" href="${root}icon.png">
<link rel="canonical" href="${site}${copy.path}">
${locales.map(({ lang, path }) => `<link rel="alternate" hreflang="${hreflang(lang)}" href="${site}${path}">`).join('\n')}
<link rel="alternate" hreflang="x-default" href="${site}">
<meta property="og:type" content="website"><meta property="og:site_name" content="Banjen"><meta property="og:locale" content="${copy.lang.replace('-', '_')}"><meta property="og:title" content="${copy.title}"><meta property="og:description" content="${copy.description}">
<meta property="og:url" content="${site}${copy.path}"><meta property="og:image" content="${site}share-${copy.lang}.jpg"><meta property="og:image:width" content="1200"><meta property="og:image:height" content="630"><meta property="og:image:alt" content="${copy.steps.play.scene}"><meta name="twitter:card" content="summary_large_image"><meta name="twitter:title" content="${copy.title}"><meta name="twitter:description" content="${copy.description}"><meta name="twitter:image" content="${site}share-${copy.lang}.jpg"><meta name="twitter:image:alt" content="${copy.steps.play.scene}">
${appTags(copy, locales, site, root)}
<link rel="preload" href="${root}fonts/young-serif.woff2" as="font" type="font/woff2" crossorigin>
<link rel="stylesheet" href="${root}style.css">
</head>
<body>
<a class="skip" href="#more">${copy.skip}</a>
<main>
<section class="story" data-tone="light" data-step="cover" aria-label="${copy.aria}">
${LIVE}
<span class="brand">BANJEN</span>
${steps.join('\n')}
<div class="langs"><a class="own" hidden></a><button type="button" popovertarget="languages" aria-label="${copy.languages}: ${copy.name}"><span>${copy.name.replace(/ \(.*/, '')}</span><svg viewBox="0 0 12 8" aria-hidden="true"><path d="M1 1.500L6 6.500L11 1.500" fill="none" stroke="currentColor" stroke-width="2.500"/></svg></button></div>
<a class="get" data-dock ${store('dock', stepCampaign(1))}>${copy.get}</a>
<div class="world">
${score.steps.map(({ id }, i) => `<div class="sky ${SKIES[i]}${i ? '' : ' on'}" data-in="${id}"></div>`).join('')}
<div class="rig"><div class="camera"><div class="jolt"><svg class="scene" viewBox="0 0 1600 1000" role="img" aria-label="${copy.steps.cover.scene}">${drawScene(copy as never)}</svg></div></div></div>
<div class="grain"></div>
</div>
<p class="said" aria-live="polite"></p>
</section>
<div class="after" id="more" tabindex="-1">
<section class="tunings" aria-labelledby="tunings"><h2 id="tunings">${after.tunings}</h2><ul role="list">${Object.entries(TUNINGS).map(([id, all]) => `<li data-tuning="${id}"><span class="notes" role="img" aria-label="${all.split(' ').join(', ')}">${notes(all)}</span> ${after.names[id as keyof typeof TUNINGS]}</li>`).join('')}</ul></section>
<section class="answers" aria-labelledby="answers"><h2 id="answers">${after.answersTitle}</h2><dl>${after.answers.map(([ask, answer]) => `<div><dt>${ask}</dt><dd>${answer}</dd></div>`).join('')}</dl></section>
<section class="end" aria-labelledby="end"><h2 id="end">${after.endTitle}</h2><p>${after.end}</p><div class="stores"><a class="cta" ${store('end')}>${copy.steps.cover.cta}</a><a class="cta apple" href="${href(appStoreLink(`${copy.lang}-end`))}">${copy.apple}</a></div></section>
</div>
<div class="languages" id="languages" popover role="group" aria-label="${copy.languages}">${links}</div>
</main>
<footer class="foot"><nav id="langs" aria-label="${copy.languages}">${links}</nav><a data-foot="privacy" href="${REPO}/blob/master/docs/PRIVACY_POLICY.md">${after.privacy}</a><a data-foot="terms" href="terms/">${after.terms}</a><a data-foot="code" href="${REPO}">${after.code}</a></footer>
<script type="application/json" id="page">${JSON.stringify({ labels: copy.labels, root, apple: copy.apple, pages: locales.map(({ lang, path, name }) => ({ lang, path, name })) })}</script>
<script type="module" src="${root}main.js"></script>
</body>
</html>
`;
}
