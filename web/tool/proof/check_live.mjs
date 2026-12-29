// What only this landing promises, on top of the skill's check_live.py: node tool/proof/check_live.mjs [URL]
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';

const url = process.argv[2] ?? 'http://127.0.0.1:4173/';
const run = promisify(execFile);
const STORES = ['https://play.google.com/store/apps/details?id=com.makingiants.android.banjotuner', 'https://apps.apple.com/app/id6788381631'];

/** The only code here that knows which browser it is. */
async function visit(name, js, flags = '') {
  const session = `banjen-${process.pid}-${name}`;
  const env = { ...process.env, BROWSER_SESSION: session, CHROME_DEVTOOLS_AXI_SESSION: session, CHROME_DEVTOOLS_AXI_CHROME_ARGS: flags };
  const call = async (...args) => (await run('browser', ['chrome', ...args], { env, timeout: 60_000 })).stdout;
  try {
    await call('open', `${url}#lab`);
    let value = /^result: (.*)$/m.exec(await call('eval', `async () => JSON.stringify(await (${js})())`))?.[1];
    while (typeof value === 'string') value = JSON.parse(value);
    return value;
  } finally {
    await call('stop').catch(() => {});
  }
}

const results = [];
const expect = (what, ok, seen) => results.push(`${ok ? 'ok  ' : 'FAIL'} ${what}${ok ? '' : `: ${JSON.stringify(seen)}`}`);

async function links() {
  const strays = await visit('links', `() => [...document.querySelectorAll('.cta,.get')].map((a) => a.href).filter((href) => !${JSON.stringify(STORES)}.some((store) => href.startsWith(store)))`);
  expect('every action goes to a store', !strays.length, strays);
}

/** Every drawn number on the beats where a voice has not entered yet, plays, and repeats. */
async function drawing() {
  const broken = await visit('drawing', `async () => { const bad = new Set();
    for (const [step, beats] of [['cover', [0.2, 6.1, 12]], ['play', [0.2, 7.1, 9, 13]], ['sour', [4.2]], ['match', [5]]]) for (const beat of beats) { await window.lab.freeze(step, beat);
      for (const el of document.querySelectorAll('.scene [transform],.scene [d]')) if (/NaN|Infinity/.test((el.getAttribute('transform') ?? '') + (el.getAttribute('d') ?? ''))) bad.add(step + ' ' + beat + ' ' + el.getAttribute('class')); }
    return [...bad]; }`);
  expect('the strings and the roda are drawn on every beat', !broken.length, broken);
}

/** The bird bows and the drum in the sky swells on their strokes, and not between them. */
async function strokes() {
  const seen = await visit('strokes', `async () => { const turn = () => Number(/rotate\\(([-\\d.]+)/.exec(document.querySelector('.pecks').getAttribute('transform'))[1]); const swell = () => Number(/scale\\(([\\d.]+)/.exec(document.querySelector('.beaten').getAttribute('transform'))[1]);
    const at = async (beat) => { await window.lab.freeze('play', beat); return [turn(), swell()]; };
    return { tap: (await at(14.01))[0], between: (await at(14.35))[0], open: (await at(15.01))[1], shut: (await at(14.95))[1] }; }`);
  expect('the bird taps on its strokes', seen.tap > 30 && seen.between < 10, seen);
  expect('the drum in the sky beats with the surdo', seen.open > 1.04 && Math.abs(seen.shut - 1) < 0.01, seen);
}

/** The last step asks for a tap, the strings are there to be tapped, and after one it stops asking. */
async function invitation() {
  const seen = await visit('invitation', `async () => { await window.lab.freeze('rest', 8); const asks = () => Number(getComputedStyle(document.querySelector('.turn')).opacity); const before = asks();
    const taps = [...document.querySelectorAll('.disc')].map((disc) => { const { left, top, width, height } = disc.getBoundingClientRect(); const [clientX, clientY] = [left + width / 2, top + height / 2];
      const target = document.elementFromPoint(clientX, clientY); for (const type of ['pointerdown', 'pointerup']) target.dispatchEvent(new PointerEvent(type, { clientX, clientY, bubbles: true, pointerType: 'touch' }));
      return !!target.closest('.scene'); });
    await window.lab.freeze('rest', 8.2); await new Promise((done) => setTimeout(done, 500)); return { before, taps, after: asks() }; }`);
  expect('the last step asks for a tap until it gets one', seen.before === 1 && seen.taps.every(Boolean) && seen.after === 0, seen);
}

/** An English page offers a German reader German, opens the menu with all languages, and starts no music for it. */
async function languages() {
  const seen = await visit('languages', `async () => { const own = document.querySelector('.langs .own'), menu = document.querySelector('.languages'), button = document.querySelector('.langs button');
    button.click(); const open = menu.matches(':popover-open'); const links = [...menu.querySelectorAll('a')]; await Promise.all(menu.getAnimations().map(({ finished }) => finished));
    const inside = links.every((link) => { const { left, right, top, bottom, height } = link.getBoundingClientRect(); return left >= 0 && right <= innerWidth && top >= 0 && bottom <= innerHeight && height >= 44; });
    const missing = []; for (const { href, lang } of links) { const text = await (await fetch(href)).text(); if (!text.includes('<html lang="' + lang + '">')) missing.push(lang); }
    return { offer: own.hidden ? '' : own.lang, to: new URL(own.href, location).pathname, open, inside, count: links.length, missing, sound: document.querySelector('.ctl.sound').dataset.state }; }`, '--lang=de --accept-lang=de-AT,de');
  expect('a reader is offered their own language', seen.offer === 'de' && seen.to === '/de/', seen);
  expect('the menu opens, fits, and every language is there', seen.open && seen.inside && seen.count === 8 && !seen.missing.length, seen);
  expect('the menu starts no music', seen.sound !== 'playing', seen);
}

/** After the last step the way on leads to the answers. */
async function wayOn() {
  const top = await visit('way-on', `async () => { document.querySelector('.bars button:last-child').click(); await new Promise((done) => setTimeout(done, 300)); document.querySelector('.ctl.next').click(); await new Promise((done) => setTimeout(done, 1500)); return Math.round(document.querySelector('.after').getBoundingClientRect().top); }`);
  expect('after the last step, next goes to the answers', Math.abs(top) < 5, top);
}

async function calm() {
  const moving = await visit('calm', `async () => { const d = () => [...document.querySelectorAll('.line-of')].map((el) => el.getAttribute('d')).join(); const one = d(); await new Promise((done) => setTimeout(done, 500)); return one !== d(); }`, '--force-prefers-reduced-motion');
  expect('less motion: the strings rest', moving === false, moving);
}

await Promise.all([links, drawing, strokes, invitation, languages, wayOn, calm].map((part) => part().catch((error) => expect(`${part.name} runs to the end`, false, String(error).slice(0, 500)))));
console.log(results.join('\n'));
process.exit(results.some((line) => line.startsWith('FAIL')) ? 1 : 0);
