// Can everybody use it? axe-core on every step and language, then what axe cannot see: check_a11y.mjs [URL] [part…]
import { createServer } from 'node:http';
import { mkdtemp, readFile, readdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { browse, check, visit } from './visit.mjs';

const [site = 'http://127.0.0.1:4173/', ...only] = process.argv.slice(2);
const here = (path) => new URL(`../../${path}`, import.meta.url);
const copies = await Promise.all((await readdir(here('copy/'))).map(async (file) => JSON.parse(await readFile(here(`copy/${file}`), 'utf8'))));
const english = copies.find(({ path }) => !path);
const STEPS = Object.keys(english.steps);

/** Gives the pages axe and their own pictures. */
const pictures = await mkdtemp(join(tmpdir(), 'banjen-a11y-'));
const server = createServer(async ({ url }, response) => {
  const file = url === '/axe.js' ? here('node_modules/axe-core/axe.min.js') : join(pictures, url.replace(/[^\w.-]/g, ''));
  response.writeHead(200, { 'access-control-allow-origin': '*', 'content-type': url === '/axe.js' ? 'text/javascript' : 'image/png' }).end(await readFile(file));
});
await new Promise((ready) => server.listen(0, '127.0.0.1', ready));
const local = `http://127.0.0.1:${server.address().port}/`;

const withAxe = (js) => `async () => {
  await new Promise((done, fail) => document.head.append(Object.assign(document.createElement('script'), { src: '${local}axe.js', onload: done, onerror: fail })));
  const found = {}; const audit = async (where) => { for (const { id, nodes } of (await axe.run(document, { resultTypes: ['violations'] })).violations) (found[id] ??= []).push(where + ' ' + nodes[0].target); };
  ${js}
  return found; }`;
const axe = ({ path, steps, size }) => async (expect) => {
  const found = await visit(`${site}${path}#lab`, `axe${path.replace('/', '')}${size}`, withAxe(`
    for (const { id, beats } of window.lab.steps) if (${JSON.stringify(steps)}.includes(id)) { await window.lab.freeze(id, beats[2]); await audit(id); }
    document.querySelector('.langs button').click(); await audit('menu');`), { size });
  expect(`/${path} ${size}: axe finds nothing in ${steps.length} steps and the menu`, !Object.keys(found).length, found);
};
async function notFound(expect) {
  const found = await visit(`${site}404.html`, 'axe404', withAxe(`await audit('404');`));
  expect('404: axe finds nothing', !Object.keys(found).length, found);
}
const terms = ({ path }) => async (expect) => {
  const found = await visit(`${site}${path}terms/`, `axeterms${path.replace('/', '')}`, withAxe(`
    await audit('terms');
    if (document.documentElement.scrollWidth > innerWidth) found.wide = [document.documentElement.scrollWidth + ' > ' + innerWidth];`), { size: '320x640' });
  expect(`/${path}terms/ 320x640: axe finds nothing, nothing is cut off`, !Object.keys(found).length, found);
};

/** Everything is told in the page's language: no English left over, nothing missing. */
async function words(expect) {
  const missing = copies.flatMap(({ lang, skip, strings, steps }) => [
    ...(skip && strings?.label && strings.each?.length === 4 ? [] : [`${lang} strings`]),
    ...Object.entries(steps).filter(([id, { scene }]) => !scene || (lang !== 'en' && scene === english.steps[id].scene)).map(([id]) => `${lang} ${id}`),
  ]);
  expect('every language describes every step and names the strings', !missing.length, missing);
}

const FOCUS = `() => { const el = document.activeElement, { width, height, left, top } = el.getBoundingClientRect(), style = getComputedStyle(el);
  return { tag: el.tagName, name: el.getAttribute('aria-label') ?? el.textContent.trim(), ring: style.outlineStyle !== 'none' && parseFloat(style.outlineWidth) >= 2, seen: width > 0 && left >= 0 && left + width <= innerWidth + 1 && top >= 0 && top + height <= innerHeight + 1, size: Math.min(width, height), string: el.dataset.of }; }`;

/** With nothing but a keyboard: past the story, or to its end, where the strings are pressed one by one. */
async function keyboard(expect) {
  await browse(site, 'keys', { size: '1280x800' }, async ({ run, press }) => {
    await press('Tab');
    const first = await run(FOCUS);
    expect('the first Tab offers to skip the story, in sight', first.name === english.skip && first.seen && first.ring, first);
    await press('Enter');
    const landed = await run(`async () => { await new Promise((done) => setTimeout(done, 300)); return { id: document.activeElement.id, top: Math.round(document.querySelector('#more').getBoundingClientRect().top) }; }`);
    expect('and lands on the answers', landed.id === 'more' && Math.abs(landed.top) < 5, landed);
    await run(`async () => { scrollTo(0, 0); document.querySelector('.skip').focus(); document.querySelector('.bars button:last-child').click(); await new Promise((done) => setTimeout(done, 1500)); }`);
    const stops = [];
    for (let i = 0; i < 24 && stops.at(-1)?.tag !== 'BODY'; i++) {
      await press('Tab');
      stops.push(await run(FOCUS));
      if (stops.at(-1).string === '0') break;
    }
    const strings = stops.filter(({ string }) => string);
    expect('Tab reaches the four strings by name', strings.map(({ name }) => name).join() === english.strings.each.join(), stops.map(({ name }) => name));
    expect('every stop shows its focus, in sight and big enough', stops.every(({ ring, seen, size }) => ring && seen && size >= 24), stops.filter(({ ring, seen, size }) => !(ring && seen && size >= 24)));
    const asks = `() => ({ turn: getComputedStyle(document.querySelector('.turn')).opacity, step: document.querySelector('.story').dataset.step, sound: document.querySelector('.ctl.sound').dataset.state })`;
    const before = await run(asks);
    await press('Enter');
    const after = await run(`async () => { await new Promise((done) => setTimeout(done, 700)); return (${asks})(); }`);
    expect('Enter plucks the string', before.turn === '1' && after.turn === '0' && after.step === 'rest' && after.sound === 'playing', { before, after });
  });
}

/** What a screen reader is told: the picture of the step, the step the visitor asked for, and never one that came by itself. */
async function told(expect) {
  const seen = await visit(site, 'told', `async () => { const wait = (ms) => new Promise((done) => setTimeout(done, ms));
    const said = () => document.querySelector('.said').textContent, scene = () => document.querySelector('.scene').getAttribute('aria-label'), step = () => document.querySelector('.story').dataset.step;
    const alone = { scene: new DOMParser().parseFromString(await (await fetch('')).text(), 'text/html').querySelector('.scene').getAttribute('aria-label') }; for (let i = 0; i < 100 && step() === 'cover'; i++) await wait(200); const itself = { step: step(), said: said(), scene: scene() };
    document.querySelector('.ctl.next').click(); await wait(100); const asked = { step: step(), said: said(), scene: scene() };
    return { alone, itself, asked, live: document.querySelector('.said').getAttribute('aria-live') }; }`);
  const { sour, pile, cover } = english.steps;
  expect('the picture is described, and follows the story', seen.alone.scene === cover.scene && seen.itself.scene === sour.scene && seen.asked.scene === pile.scene, seen);
  expect('a step that comes by itself does not interrupt', seen.itself.step === 'sour' && !seen.itself.said, seen);
  expect('a step that was asked for is read aloud', seen.asked.said === `${pile.title} ${pile.line} ${pile.scene}`, seen);
}

/** The menu closes with Escape and gives the focus back. */
async function menu(expect) {
  await browse(site, 'menu', { size: '390x844' }, async ({ run, press }) => {
    await press('Tab');
    await run(`async () => { for (let i = 0; i < 7; i++) dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp' })); await new Promise((done) => setTimeout(done, 700)); document.querySelector('.langs button').focus(); }`);
    await press('Enter');
    const open = await run(`() => document.querySelector('.languages').matches(':popover-open')`);
    await press('Escape');
    const shut = await run(`() => !document.querySelector('.languages').matches(':popover-open') && document.activeElement.matches('.langs button')`);
    expect('the menu opens with Enter, and Escape goes back to its button', open && shut, { open, shut });
  });
}

/** Zoomed to 400 % there is nothing to scroll sideways for, and the controls are still there. */
async function zoomed(expect) {
  const seen = await visit(site, 'zoom', `() => ({ wide: document.documentElement.scrollWidth, inner: innerWidth, out: [...document.querySelectorAll('.ctl,.cta,.dock .get')].filter((el) => { const { left, right, width } = el.getBoundingClientRect(); return width && (left < 0 || right > innerWidth); }).map((el) => el.className) })`, { size: '320x256' });
  expect('at 400 % nothing is cut sideways', seen.wide <= seen.inner && !seen.out.length, seen);
}

/** Words on the drawing: axe cannot tell what is behind them, so the picture without them is measured pixel by pixel. */
const contrast = (size) => async (expect) => {
  const measured = await browse(`${site}#lab`, `contrast${size}`, { size }, async ({ run, picture }) => {
    const found = [];
    for (const step of STEPS) {
      const boxes = await run(`async () => { document.querySelector('#bare')?.remove(); await window.lab.freeze('${step}', window.lab.steps.find(({ id }) => id === '${step}').beats[2]);
        const texts = [...document.querySelectorAll('.brand,.langs button span,.step.on .caption :is(h1,h2,p),.bars i')].filter((el) => el.checkVisibility({ visibilityProperty: true, opacityProperty: true }));
        const boxes = texts.map((el) => { let opacity = 1; for (let up = el; up; up = up.parentElement) opacity *= Number(getComputedStyle(up).opacity); const { color, fontSize, fontWeight } = getComputedStyle(el), px = parseFloat(fontSize);
          const range = document.createRange(); range.selectNodeContents(el); const lines = el.matches('.bars i') ? [el.getBoundingClientRect()] : [...range.getClientRects()];
          return { what: el.className || el.tagName, color, opacity, need: el.matches('.bars i') || px >= 24 || (px >= 18.66 && Number(fontWeight) >= 700) ? 3 : 4.5, lines: lines.map(({ left, top, width, height }) => [left, top, width, height]) }; });
        document.head.append(Object.assign(document.createElement('style'), { id: 'bare', textContent: '.brand,.langs,.caption,.bars,.dock{visibility:hidden!important}.caption *{visibility:hidden!important}' })); return boxes; }`);
      const name = `${size}-${step}.png`;
      await picture(join(pictures, name));
      found.push(...await run(`async () => { const img = await new Promise((done, fail) => { const img = Object.assign(new Image(), { crossOrigin: 'anonymous', onload: () => done(img), onerror: fail }); img.src = '${local}${name}'; });
        const canvas = Object.assign(document.createElement('canvas'), { width: img.width, height: img.height }), pen = canvas.getContext('2d'); pen.drawImage(img, 0, 0); const scale = img.width / innerWidth;
        const light = (rgb) => { const [r, g, b] = rgb.map((v) => (v /= 255) <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
        return ${JSON.stringify(boxes)}.map(({ what, color, opacity, need, lines }) => { const ink = color.match(/[\\d.]+/g).slice(0, 3).map(Number), ratios = [];
          for (const [x, y, w, h] of lines) { const { data } = pen.getImageData(Math.max(0, x * scale), Math.max(0, y * scale), Math.max(1, w * scale), Math.max(1, h * scale));
            for (let i = 0; i < data.length; i += 28) { const back = [data[i], data[i + 1], data[i + 2]], a = light(back), b = light(ink.map((v, c) => v * opacity + back[c] * (1 - opacity))); ratios.push((Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)); } }
          ratios.sort((a, b) => a - b); return { at: '${step} ' + what, need, worst: Number(ratios[Math.floor(ratios.length * 0.02)].toFixed(2)) }; }); }`));
    }
    return found;
  });
  const weak = measured.filter(({ worst, need }) => worst < need);
  const least = (need) => Math.min(...measured.filter((words) => words.need === need).map(({ worst }) => worst));
  expect(`${size}: ${measured.length} texts stand out from the picture (least: ${least(4.5)} small, ${least(3)} large)`, !weak.length, weak);
};

const parts = {
  words, keyboard, told, menu, zoomed, notFound,
  ...Object.fromEntries(copies.map((copy) => [`terms-${copy.lang}`, terms(copy)])),
  ...Object.fromEntries(['390x844', '1280x800'].flatMap((size) => [[`contrast-${size}`, contrast(size)], [`axe-${size}`, axe({ path: '', steps: STEPS, size })]])),
  ...Object.fromEntries(copies.filter(({ path }) => path).map(({ lang, path }) => [`axe-${lang}`, axe({ path, steps: ['cover', 'rest'], size: '390x844' })])),
};
await check(Object.entries(parts).filter(([name]) => !only.length || only.some((wanted) => name.startsWith(wanted))).map(([, part]) => part), 3);
server.close();
await rm(pictures, { recursive: true });
