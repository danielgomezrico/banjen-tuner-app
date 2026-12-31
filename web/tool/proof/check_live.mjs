// What only this landing promises, on top of the skill's check_live.py: node tool/proof/check_live.mjs [URL]
import { check, visit as open } from './visit.mjs';

const url = process.argv[2] ?? 'http://127.0.0.1:4173/';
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
    for (const [step, beats] of [['cover', [0.2, 6.1, 12]], ['play', [0.2, 7.1, 9, 13]], ['sour', [4.2]], ['match', [5]]]) for (const beat of beats) { await window.lab.freeze(step, beat);
      for (const el of document.querySelectorAll('.scene [transform],.scene [d]')) if (/NaN|Infinity/.test((el.getAttribute('transform') ?? '') + (el.getAttribute('d') ?? ''))) bad.add(step + ' ' + beat + ' ' + el.getAttribute('class')); }
    return [...bad]; }`);
  expect('the strings and the roda are drawn on every beat', !broken.length, broken);
}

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

/** Root `/` renders the visitor's browser language in-place without changing the URL; non-root locale URLs stay in their own language. */
async function languages(expect) {
  const read = `async () => { const own = document.querySelector('.langs .own'), menu = document.querySelector('.languages'), button = document.querySelector('.langs button');
    button.click(); const open = menu.matches(':popover-open'); const links = [...menu.querySelectorAll('a')]; await Promise.all(menu.getAnimations().map(({ finished }) => finished));
    const inside = links.every((link) => { const { left, right, top, bottom, height } = link.getBoundingClientRect(); return left >= 0 && right <= innerWidth && top >= 0 && bottom <= innerHeight && height >= 44; });
    const missing = []; for (const { href, lang } of links) { const text = await (await fetch(href)).text(); if (!text.includes('<html lang="' + lang + '">')) missing.push(lang); }
    const current = document.querySelector('#langs a[aria-current="page"]')?.lang ?? '';
    return { lang: document.documentElement.lang, path: location.pathname, h1: document.querySelector('h1')?.textContent ?? '', current, offer: own.hidden ? '' : own.lang, open, inside, count: links.length, missing, sound: document.querySelector('.ctl.sound').dataset.state }; }`;
  const [deRoot, enRoot, dePage] = await Promise.all([
    visit('languages-de', read, '--lang=de --accept-lang=de-AT,de'),
    visit('languages-en', read, '--lang=en-US --accept-lang=en-US,en'),
    open(`${new URL('de/', url).href}#lab`, 'languages-de-page', `() => ({ lang: document.documentElement.lang, path: location.pathname, offer: document.querySelector('.langs .own').hidden ? '' : document.querySelector('.langs .own').lang })`, { flags: '--lang=en-US --accept-lang=en-US,en' }),
  ]);
  expect('/ swaps to German in-place without changing the URL', deRoot.lang === 'de' && deRoot.path === '/' && deRoot.h1.includes('Gehör') && deRoot.current === 'de' && !deRoot.offer, deRoot);
  expect('/ stays English for en-US', enRoot.lang === 'en' && enRoot.path === '/' && enRoot.h1.includes('ear') && enRoot.current === 'en', enRoot);
  expect('/de/ stays German even for en-US browser', dePage.lang === 'de' && dePage.path === '/de/' && dePage.offer === 'en', dePage);
  expect('the menu opens, fits, and every language is there', deRoot.open && deRoot.inside && deRoot.count === 8 && !deRoot.missing.length, deRoot);
  expect('the menu starts no music', deRoot.sound !== 'playing', deRoot);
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
      const [phone, cat, wave] = [box('[data-actor=phone] .glass'), box('[data-actor=cat] .pose.on .tilt'), box('.waves path:nth-child(2)')];
      const [, lift, grown] = numbers(on(step).style.transform.replace('translateY', 'translate(0,')), [, up, swollen] = numbers(document.querySelector('.speaks').getAttribute('transform'));
      said[step] = { left: phone.right < cat.left, above: phone.top < cat.top, between: wave.left > phone.left && wave.right < cat.right, together: Math.abs(lift - (up + 130)) < 0.2 && Math.abs((grown - 1) * 2 - (swollen - 1)) < 0.003 }; }
    const apart = []; for (const beat of [2, 5, 8, 10, 12]) { await window.lab.freeze('match', beat); apart.push(Number(document.querySelector('[data-step-id=match] [data-words]').style.getPropertyValue('--apart'))); }
    return { said, apart }; }`);
  expect('the phone sounds from the top left to the cat, and its words move with it', Object.values(seen.said).every((all) => Object.values(all).every(Boolean)), seen.said);
  expect('the two titles become one', seen.apart[0] > 0.3 && seen.apart[3] < 0.2 && Math.abs(seen.apart[4]) < 0.01, seen.apart);
}

await check([links, taps, phone, tags, steps, drawing, strokes, invitation, languages, wayOn, calm]);
