// What only this landing promises, on top of the skill's check_live.py: node tool/proof/check_live.mjs [URL] [part…]
import { check, visit as open } from './visit.mjs';

const [url = 'http://127.0.0.1:4173/', ...only] = process.argv.slice(2);
const STORES = ['https://play.google.com/store/apps/details?id=com.makingiants.android.banjotuner', 'https://apps.apple.com/app/id6788381631'];

const visit = (name, js, flags) => open(`${url}#lab`, name, js, { flags });

async function links(expect) {
  const strays = await visit('links', `() => [...document.querySelectorAll('.cta,.get')].map((a) => a.href).filter((href) => !${JSON.stringify(STORES)}.some((store) => href.startsWith(store)))`);
  expect('every action goes to a store', !strays.length, strays);
}

/** Every way to a store says where it came from, on an iPhone too, and in the prompt of Chrome on Android. */
async function tags(expect) {
  const read = `async () => { const tagged = (search, campaign) => search.get('utm_source') === 'banjen.app' && search.get('utm_medium') === 'website' && !!search.get('utm_content') && search.get('utm_campaign') === campaign(search.get('utm_content'));
    const step = () => 'landing-anim-step' + (1 + [...document.querySelectorAll('.step')].findIndex((el) => el.classList.contains('on')));
    const whole = () => 'landing', button = (content) => ({ cover: 'landing-anim-step1', rest: 'landing-anim-step7', dock: step(), end: 'landing-end', 'install-prompt': 'landing-install-prompt' })[/(cover|rest|dock|end|install-prompt)$/.exec(content)?.[0]];
    const ok = (href) => { const { host, searchParams } = new URL(href); return host === 'apps.apple.com' ? tagged(searchParams, whole) && searchParams.get('ct') === 'landing' && searchParams.get('pt') === '129047011' : tagged(searchParams, button) && tagged(new URLSearchParams(searchParams.get('referrer')), button); };
    const { related_applications: apps } = await (await fetch('manifest.webmanifest')).json(); const all = (selector) => [...document.querySelectorAll(selector)].map(({ href }) => href), links = all('.cta,.get');
    return { links, banner: document.querySelector('[name=apple-itunes-app]').content, story: all('.story [data-store]'), bad: [...links, ...apps.map(({ url }) => url)].filter((href) => !ok(href)) }; }`;
  const [other, iphone] = [await visit('tags', read), await visit('tags-iphone', read, '--user-agent=iPhone')];
  expect('every way to a store is tagged', other.links.length === 5 && !other.bad.length, other);
  expect('the banner of Safari is tagged', iphone.banner === 'app-id=6788381631, affiliate-data=pt=129047011&ct=landing&mt=8', iphone.banner);
  expect('an iPhone gets tagged App Store links', !iphone.bad.length && iphone.story.length === 3 && iphone.story.every((href) => href.startsWith(STORES[1])), iphone);
}

/** The link that stays through the story counts for the step on screen, going on and going back. */
async function steps(expect) {
  const read = `async () => { const seen = []; for (const id of ['cover', 'sour', 'pile', 'hush', 'match', 'play', 'rest', 'hush', 'cover']) { await window.lab.freeze(id, 1);
    const { host, searchParams } = new URL(document.querySelector('[data-dock]').href); seen.push([host, searchParams.get('utm_campaign'), new URLSearchParams(searchParams.get('referrer') ?? '').get('utm_campaign')].join(' ')); }
    return seen; }`;
  const [other, iphone] = [await visit('steps', read), await visit('steps-iphone', read, '--user-agent=iPhone')];
  expect('the link that stays names the step on screen', other.join() === [1, 2, 3, 4, 5, 6, 7, 4, 1].map((n) => `play.google.com landing-anim-step${n} landing-anim-step${n}`).join(), other);
  expect('on an iPhone it stays in the one campaign', iphone.length === 9 && iphone.every((link) => link === 'apps.apple.com landing '), iphone);
}

/** Every drawn number on the beats where a voice has not entered yet, plays, and repeats. */
async function drawing(expect) {
  const broken = await visit('drawing', `async () => { const bad = new Set();
    for (const [step, beats] of [['cover', [0.2, 6.1, 12]], ['play', [0.2, 7.1, 9, 13]], ['sour', [4.2]], ['pile', [0.2, 3, 8]], ['hush', [0.2, 3, 9]], ['match', [5]], ['rest', [0.2, 5, 12]]]) for (const beat of beats) { await window.lab.freeze(step, beat);
      for (const el of document.querySelectorAll('.scene [transform],.scene [d]')) if (/NaN|Infinity/.test((el.getAttribute('transform') ?? '') + (el.getAttribute('d') ?? ''))) bad.add(step + ' ' + beat + ' ' + el.getAttribute('class')); }
    return [...bad]; }`);
  expect('the strings and the roda are drawn on every beat', !broken.length, broken);
}

/** In units of the scene, whatever the size of the window: where the middle of a drawn piece is. */
const WHERE = `const scene = document.querySelector('.scene'); const where = (el) => { const { x, y, width, height } = el.getBBox(); const at = new DOMPoint(x + width / 2, y + height / 2).matrixTransform(scene.getScreenCTM().inverse().multiply(el.getScreenCTM())); return [at.x, at.y]; };
  const part = (name) => document.querySelector('[data-actor=cat] [data-part=' + name + ']'); const apart = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1]);`;

/** The paws are where the sound comes from: on the screen, on the string and on the peg while it turns. */
async function paws(expect) {
  const seen = await visit('paws', `async () => { ${WHERE} const far = {};
    await window.lab.freeze('hush', 3); far.tap = apart(where(part('handL')), where(document.querySelector('.ring[data-cue=tap]')));
    await window.lab.freeze('match', 1); const [x, y] = where(part('handL')); const line = document.querySelector('[data-string="0"] .line-of').getAttribute('d').slice(1).split('L').map((point) => point.split(' ').map(Number));
    far.pluck = Math.min(...line.map((point) => apart(point, [x, y])));
    for (const beat of [4, 4.3, 4.6, 7, 7.3, 7.6, 9, 9.3, 9.6, 11]) { await window.lab.freeze('match', beat); far['peg ' + beat] = apart(where(part('handR')), where(document.querySelector('.peg-ear'))); }
    const under = []; for (const from of ['cover', 'sour', 'rest']) { await window.lab.freeze(from, 8); await window.lab.freeze('play', 2); const [phone, cat] = ['[data-actor=phone] .glass', '[data-actor=cat] .tilt'].map((name) => document.querySelector(name).getBoundingClientRect()); if (phone.right > cat.left) under.push(from); }
    return { far, under }; }`);
  expect('whoever jumps to the notes finds the cat beside the phone', !seen.under.length, seen.under);
  expect('the paws touch what sounds', Object.values(seen.far).every((far) => far < 32), seen.far);
}

/** From every step to the next, back, and across the story: every number is one, and nothing leaps from one frame to the next. */
const passages = (name, pairs) => Object.defineProperty(async (expect) => {
  const seen = await visit(name, `async () => { ${WHERE} const bad = new Set(), worst = { far: 0 };
    const all = () => ['handL', 'handR', 'tie', 'head'].map((name) => where(part(name)));
    for (const [from, leaves, to] of ${JSON.stringify(pairs)}) { await window.lab.freeze(from, leaves); let last = all();
      for (let beat = -0.15; beat < 1.7; beat += 0.05) { await window.lab.freeze(to, Number(beat.toFixed(2)));
        for (const el of document.querySelectorAll('.scene [transform],.scene [d]')) if (/NaN|Infinity|undefined/.test((el.getAttribute('transform') ?? '') + (el.getAttribute('d') ?? ''))) bad.add([from, to, beat.toFixed(2), el.getAttribute('data-part') ?? el.getAttribute('class')].join(' '));
        const now = all(); now.forEach((at, i) => { const far = apart(at, last[i]); if (far > worst.far) Object.assign(worst, { far, from, to, beat: beat.toFixed(2), part: i }); }); last = now; } }
    return { bad: [...bad], worst }; }`);
  expect(`${name}: every number is one`, !seen.bad.length, seen.bad.slice(0, 5));
  expect(`${name}: the cat never leaps between two frames`, seen.worst.far < 60, seen.worst);
}, 'name', { value: name });
const ENDS = [['cover', 21.9], ['sour', 11.9], ['pile', 9.9], ['hush', 13.9], ['match', 17.9], ['play', 19.9], ['rest', 15.9]];
const ways = [
  passages('going-on', ENDS.slice(1).map(([to], i) => [...ENDS[i], to])),
  passages('going-back', ENDS.slice(1).map((from, i) => [...from, ENDS[i][0]])),
  passages('leaving-halfway', [['sour', 3.4, 'pile'], ['hush', 2.9, 'match'], ['match', 4.3, 'play'], ['match', 11.3, 'cover'], ['play', 5.2, 'rest'], ['rest', 1, 'hush'], ['pile', 5.4, 'play']]),
];

/** The bird bows and the drum in the sky swells on their strokes, and not between them. */
async function strokes(expect) {
  const seen = await visit('strokes', `async () => { const turn = () => Number(/rotate\\(([-\\d.]+)/.exec(document.querySelector('.pecks').getAttribute('transform'))[1]); const swell = () => Number(/scale\\(([\\d.]+)/.exec(document.querySelector('.beaten').getAttribute('transform'))[1]);
    const at = async (beat) => { await window.lab.freeze('play', beat); return [turn(), swell()]; };
    return { tap: (await at(14.01))[0], between: (await at(14.35))[0], open: (await at(15.01))[1], shut: (await at(14.95))[1] }; }`);
  expect('the bird taps on its strokes', seen.tap > 30 && seen.between < 10, seen);
  expect('the drum in the sky beats with the surdo', seen.open > 1.04 && Math.abs(seen.shut - 1) < 0.01, seen);
}

/** The last step asks for a tap, the strings are there to be tapped, and after one it stops asking. */
async function invitation(expect) {
  const seen = await visit('invitation', `async () => { await window.lab.freeze('rest', 8); const asks = () => Number(getComputedStyle(document.querySelector('.turn')).opacity); const before = asks();
    const taps = [...document.querySelectorAll('.disc')].map((disc) => { const { left, top, width, height } = disc.getBoundingClientRect(); const [clientX, clientY] = [left + width / 2, top + height / 2];
      const target = document.elementFromPoint(clientX, clientY); for (const type of ['pointerdown', 'pointerup']) target.dispatchEvent(new PointerEvent(type, { clientX, clientY, bubbles: true, pointerType: 'touch' }));
      return !!target.closest('.scene'); });
    await window.lab.freeze('rest', 8.2); await new Promise((done) => setTimeout(done, 500)); return { before, taps, after: asks() }; }`);
  expect('the last step asks for a tap until it gets one', seen.before === 1 && seen.taps.every(Boolean) && seen.after === 0, seen);
}

/** An English page offers a German reader German, opens the menu with all languages, and starts no music for it. */
async function languages(expect) {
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
async function wayOn(expect) {
  const top = await visit('way-on', `async () => { document.querySelector('.bars button:last-child').click(); await new Promise((done) => setTimeout(done, 300)); document.querySelector('.ctl.next').click(); await new Promise((done) => setTimeout(done, 1500)); return Math.round(document.querySelector('.after').getBoundingClientRect().top); }`);
  expect('after the last step, next goes to the answers', Math.abs(top) < 5, top);
}

async function calm(expect) {
  const moving = await visit('calm', `async () => { const d = () => [...document.querySelectorAll('.line-of')].map((el) => el.getAttribute('d')).join(); const one = d(); await new Promise((done) => setTimeout(done, 500)); return one !== d(); }`, '--force-prefers-reduced-motion');
  expect('less motion: the strings rest', moving === false, moving);
}

/** A phone paints its own blue box over what is tapped, unless told not to. */
async function taps(expect) {
  const boxed = await visit('taps', `() => [...document.querySelectorAll('a,button,.scene,.scene *')].filter((el) => getComputedStyle(el).webkitTapHighlightColor !== 'rgba(0, 0, 0, 0)').map((el) => el.tagName + '.' + el.getAttribute('class'))`);
  expect('a tap leaves no box of the browser', !boxed.length, boxed.slice(0, 5));
}

/** The phone is over the cat's left shoulder, what it sounds travels to the cat, and the words do what the phone does. */
async function phone(expect) {
  const seen = await visit('phone', `async () => { const box = (selector) => document.querySelector(selector).getBoundingClientRect(); const on = (step) => document.querySelector('[data-step-id=' + step + '] .caption');
    const numbers = (text) => (text.match(/-?[\\d.]+/g) ?? []).map(Number); const said = {};
    for (const [step, beat] of [['hush', 5], ['match', 3], ['play', 3.3]]) { await window.lab.freeze(step, beat);
      const [phone, cat, wave] = [box('[data-actor=phone] .glass'), box('[data-actor=cat] .tilt'), box('.waves path:nth-child(2)')];
      const [, lift, grown] = numbers(on(step).style.transform.replace('translateY', 'translate(0,')), [, up, swollen] = numbers(document.querySelector('.speaks').getAttribute('transform'));
      said[step] = { left: phone.right < cat.left, above: phone.top < cat.top, between: wave.left > phone.left && wave.right < cat.right, together: Math.abs(lift - (up + 130)) < 0.2 && Math.abs((grown - 1) * 2 - (swollen - 1)) < 0.003 }; }
    const apart = []; for (const beat of [2, 5, 8, 10, 12]) { await window.lab.freeze('match', beat); apart.push(Number(document.querySelector('[data-step-id=match] [data-words]').style.getPropertyValue('--apart'))); }
    return { said, apart }; }`);
  expect('the phone sounds from the top left to the cat, and its words move with it', Object.values(seen.said).every((all) => Object.values(all).every(Boolean)), seen.said);
  expect('the two titles become one', seen.apart[0] > 0.3 && seen.apart[3] < 0.2 && Math.abs(seen.apart[4]) < 0.01, seen.apart);
}

const parts = [links, taps, phone, tags, steps, drawing, paws, ...ways, strokes, invitation, languages, wayOn, calm];
await check(parts.filter(({ name }) => !only.length || only.includes(name)), 4);
