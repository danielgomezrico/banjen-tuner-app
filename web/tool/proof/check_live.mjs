// Uses the running page as a visitor would and says what does not work: node tool/proof/check_live.mjs [URL]
// Five browsers at once: one moves around, one goes back, one only watches, one listens, one is a phone that asks for less motion.
import { execFile } from 'node:child_process';
import { readFile } from 'node:fs/promises';
import { promisify } from 'node:util';

const url = process.argv[2] ?? 'http://127.0.0.1:4173/';
const run = promisify(execFile);
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** The only code here that knows which browser it is. */
async function open(session, flags = '') {
  const env = { ...process.env, BROWSER_SESSION: session, CHROME_DEVTOOLS_AXI_SESSION: session, CHROME_DEVTOOLS_AXI_CHROME_ARGS: flags };
  const call = async (...args) => (await run('browser', ['chrome', ...args], { env, timeout: 60_000 })).stdout;
  return {
    call,
    async ask(js) {
      const out = await call('eval', `async () => JSON.stringify(await (${js})())`);
      let value = /^result: (.*)$/m.exec(out)?.[1];
      while (typeof value === 'string') {
        try {
          value = JSON.parse(value);
        } catch {
          return value;
        }
      }
      return value;
    },
    stop: () => call('stop').catch(() => {}),
  };
}

const results = [];
const expect = (what, ok, seen) => results.push(`${ok ? 'ok  ' : 'FAIL'} ${what}${ok ? '' : `: ${JSON.stringify(seen)}`}`);
const state = (kind) => `() => document.querySelector('.ctl.${kind}').dataset.state`;

const score = JSON.parse(await readFile(new URL('../../src/score.json', import.meta.url), 'utf8'));
const order = score.steps.map(({ id }) => id);
const lasts = Object.fromEntries(score.steps.map(({ id, stay }) => [id, ((stay ?? score.beats) * 60_000) / score.bpm]));

const SHIFT = `async () => { let sum = 0; new PerformanceObserver((list) => list.getEntries().forEach((entry) => (sum += entry.value))).observe({ type: 'layout-shift', buffered: true }); await new Promise((done) => setTimeout(done, 200)); return sum; }`;
const settles = async (page, size) => {
  const shift = await page.ask(SHIFT);
  expect(`${size}: nothing jumps while it loads`, shift < 0.02, shift);
  expect(`${size}: nothing is wider than the window`, (await page.ask(`() => document.documentElement.scrollWidth <= innerWidth`)) === true, 'overflow');
};

/** Runs in the page, in one call: each call to the browser costs seconds. */
const WATCH = `async () => { const story = document.querySelector('.story'); const seen = []; const since = performance.now(); let last = story.dataset.step;
  while (performance.now() - since < 24000 && seen.length < 2) { if (story.dataset.step !== last) { last = story.dataset.step; seen.push([last, performance.now()]); } await new Promise(requestAnimationFrame); } return seen; }`;
const USE = `async () => {
  const story = document.querySelector('.story'), at = () => story.dataset.step, wait = (ms) => new Promise((done) => setTimeout(done, ms)), seen = {};
  const wheel = (deltaY) => { const event = new WheelEvent('wheel', { deltaY, bubbles: true, cancelable: true }); window.dispatchEvent(event); return event.defaultPrevented; };
  const key = (name) => window.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }));
  const swipe = (from, to) => { const touch = (y) => [new Touch({ identifier: 1, target: story, clientX: 200, clientY: y })];
    for (const [kind, y] of [['touchstart', from], ['touchmove', (from + to) / 2], ['touchmove', to], ['touchend', to]]) story.dispatchEvent(new TouchEvent(kind, { touches: kind === 'touchend' ? [] : touch(y), changedTouches: touch(y), bubbles: true, cancelable: true })); };
  const press = (selector) => document.querySelector(selector).click();
  press('.ctl.auto'); seen.paused = document.querySelector('.ctl.auto').dataset.state;
  press('.bars button:nth-child(1)'); await wait(700);
  for (let i = 0; i < 12; i++) { wheel(60); await wait(12); } seen.ticks = at(); await wait(900);
  wheel(-60); seen.wheelBack = at(); await wait(900);
  key('ArrowDown'); seen.arrow = at(); await wait(100); key('ArrowUp'); seen.arrowBack = at(); await wait(900);
  swipe(600, 300); seen.swipe = at(); await wait(900); swipe(300, 600); seen.swipeBack = at(); await wait(900);
  for (const i of [1, 2, 3, 4, 5, 6]) { press('.bars button:nth-child(' + i + ')'); await wait(1700); const boxes = [...document.querySelectorAll('.step.on .cta,.dock .get')].map((el) => el.getBoundingClientRect()); if (!boxes.some((box) => box.height >= 44 && box.bottom <= innerHeight && box.right <= innerWidth)) seen.lost = [...(seen.lost ?? []), at()]; }
  press('.bars button:nth-child(5)'); seen.bar = at(); press('.ctl.next'); seen.next = at(); await wait(900);
  seen.held = wheel(60); seen.links = [...document.querySelectorAll('.cta,.get')].every((a) => a.href.startsWith('https://play.google.com/store/apps/details?id=com.makingiants.android.banjotuner') || a.href === 'https://apps.apple.com/app/id6788381631');
  return seen; }`;

async function moves() {
  const page = await open(`live-${process.pid}-a`);
  try {
    await page.call('open', 'about:blank');
    await page.call('resize', '1280', '800');
    await page.call('open', url);
    const auto = (await page.ask(WATCH)) ?? [];
    if (auto.length === 2) {
      const [[first, from], [second, to]] = auto;
      expect('plays by itself, in order', order.indexOf(second) === order.indexOf(first) + 1, auto);
      const late = Math.round(to - from - lasts[first]);
      expect(`leaves ${first} within 100 ms of the bar (${late} ms)`, Math.abs(late) < 100, late);
    } else expect('plays by itself', false, auto);
    const seen = (await page.ask(USE)) ?? {};
    const wanted = { paused: 'paused', ticks: 'pile', wheelBack: 'sour', arrow: 'pile', arrowBack: 'sour', swipe: 'pile', swipeBack: 'sour', bar: 'play', next: 'rest', held: false, links: true, lost: undefined };
    const says = { paused: 'pauses', ticks: 'twelve wheel ticks move one step', held: 'past the last step the page scrolls', links: 'every action goes to the store', lost: 'the store is one press away on every step' };
    for (const [name, value] of Object.entries(wanted)) expect(says[name] ?? `${name} moves one step`, seen[name] === value, seen[name]);
    await settles(page, '1280x800');
    const log = await page.call('console');
    const bad = log.split('\n').filter((line) => /\[(error|warn)/i.test(line) && !line.includes('AudioContext was not allowed to start'));
    expect('no errors in the console', !bad.length, bad);
  } finally {
    await page.stop();
  }
}

const cues = Object.fromEntries(score.steps.map(({ id, cues }) => [id, Object.keys(cues)]));
/** Goes back into every step from the next one: what the sound says again, the picture has to do again. */
const BACK = `async () => { const story = document.querySelector('.story'), cues = ${JSON.stringify(cues)}, order = Object.keys(cues), old = [];
  const wait = (ms) => new Promise((done) => setTimeout(done, ms)), press = (i) => document.querySelector('.bars button:nth-child(' + i + ')').click();
  document.querySelector('.ctl.auto').click();
  for (let i = 1; i < order.length - 1; i++) { press(i); await wait(500); press(i + 1); await wait(500); const since = performance.now(); press(i); await wait(250);
    for (const animation of story.getAnimations({ subtree: true })) { const piece = animation.effect.target; const cue = piece.dataset.cue;
      if (!(animation instanceof CSSAnimation) || !cue || piece.closest('.bye') || !cues[order[i]].includes(cue) || cues[order[i + 1]].includes(cue)) continue;
      if (animation.startTime !== null && animation.startTime < since - 50) old.push(order[i] + '.' + cue + ' ' + animation.animationName); } }
  return [...new Set(old)]; }`;

async function back() {
  const page = await open(`live-${process.pid}-d`);
  try {
    await page.call('open', 'about:blank');
    await page.call('resize', '844', '390');
    await page.call('open', url);
    const out = await page.ask(`() => [...document.querySelectorAll('.ctl')].filter((el) => el.getBoundingClientRect().bottom > innerHeight).map((el) => el.className)`);
    expect('844x390: every control fits', Array.isArray(out) && !out.length, out);
    const old = await page.ask(BACK);
    expect('going back, everything heard happens again', Array.isArray(old) && !old.length, old);
  } finally {
    await page.stop();
  }
}

/** Watches the story play itself from the second step to the last. */
const TOUR = `async () => { const story = document.querySelector('.story'); document.querySelector('.bars button').click(); const seen = [[story.dataset.step, performance.now()]]; const since = performance.now();
  while (performance.now() - since < 50000 && seen.length < ${order.length - 1}) { if (story.dataset.step !== seen.at(-1)[0]) seen.push([story.dataset.step, performance.now()]); await new Promise(requestAnimationFrame); } return seen; }`;

async function tour() {
  const page = await open(`live-${process.pid}-e`);
  try {
    await page.call('open', url);
    const seen = (await page.ask(TOUR)) ?? [];
    expect('plays itself to the end', seen.map(([name]) => name).join() === order.slice(1).join(), seen);
    const stays = seen.slice(1).map(([, at], i) => ({ name: seen[i][0], took: Math.round(at - seen[i][1]) }));
    const late = stays.filter(({ name, took }) => Math.abs(took - lasts[name]) > 100);
    expect(`every step leaves on its own beat (${stays.map(({ name, took }) => `${name} ${(took / 1000).toFixed(1)} s`).join(', ')})`, stays.length > 0 && !late.length, late);
    expect('no two neighbours last the same', stays.every(({ took }, i) => !i || Math.abs(took - stays[i - 1].took) > 300), stays);
  } finally {
    await page.stop();
  }
}

async function sounds() {
  const page = await open(`live-${process.pid}-b`);
  try {
    await page.call('open', url);
    await wait(900);
    const before = await page.ask(state('sound'));
    expect('sound starts blocked', before === 'blocked', before);
    for (const kind of ['auto', 'next']) {
      await page.ask(`() => document.querySelector('.ctl.${kind}').focus()`);
      await page.call('press', 'Enter');
    }
    await page.call('press', 'Tab');
    await wait(700);
    const quiet = await page.ask(state('sound'));
    expect('pause, next and Tab start no music', quiet === 'blocked', quiet);
    // A real key press: the browser lets no scripted click start the sound.
    await page.ask(`() => document.querySelector('.ctl.sound').focus()`);
    await page.call('press', 'Enter');
    await wait(2500);
    const after = await page.ask(state('sound'));
    expect('a real press makes it play', after === 'playing', after);
    await page.ask(`() => document.querySelector('.ctl.sound').click()`);
    await page.call('open', url);
    await wait(900);
    const reloaded = await page.ask(state('sound'));
    expect('off stays off after a reload', reloaded === 'off', reloaded);
  } finally {
    await page.stop();
  }
}

async function calm() {
  const page = await open(`live-${process.pid}-c`, '--force-prefers-reduced-motion');
  try {
    await page.call('open', 'about:blank');
    await page.call('resize', '390', '844');
    await page.call('open', url);
    await wait(1200);
    const [auto, sound] = [await page.ask(state('auto')), await page.ask(state('sound'))];
    expect('less motion: starts paused', auto === 'paused', auto);
    expect('less motion: starts silent', sound === 'off', sound);
    const moving = await page.ask(`async () => { const d = () => [...document.querySelectorAll('.line-of')].map((el) => el.getAttribute('d')).join(); const one = d(); await new Promise((done) => setTimeout(done, 500)); return one !== d(); }`);
    expect('less motion: the strings rest', moving === false, moving);
    await settles(page, '390x844');
  } finally {
    await page.stop();
  }
}

await Promise.all([moves(), back(), tour(), sounds(), calm()].map((part) => part.catch((error) => expect('runs to the end', false, String(error).slice(0, 500)))));
console.log(results.join('\n'));
process.exit(results.some((line) => line.startsWith('FAIL')) ? 1 : 0);
