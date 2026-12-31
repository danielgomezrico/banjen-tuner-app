// Checks a published site: the pages, and every file that ties them to the store apps. check_site.mjs [URL]
import { readFileSync, readdirSync } from 'node:fs';

const site = process.argv[2] ?? 'https://banjen.app/';
const PLAY = 'com.makingiants.android.banjotuner';
const APPLE = '6788381631';
const hreflang = (lang) => (lang === 'es-419' ? 'es' : lang);
const copies = readdirSync(new URL('../../copy/', import.meta.url)).map((file) => JSON.parse(readFileSync(new URL(`../../copy/${file}`, import.meta.url), 'utf8')));
/** Every language has to promise the same. */
const SECTIONS = readFileSync(new URL('../../terms/en.md', import.meta.url), 'utf8').match(/^## /gm).length;
let failed = 0;
const expect = (name, ok, seen) => { if (!ok) failed++; console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${ok ? '' : `: ${JSON.stringify(seen)}`}`); };
const get = async (path, options) => {
  const response = await fetch(new URL(path, site), { redirect: 'manual', signal: AbortSignal.timeout(15000), ...options });
  return { status: response.status, type: response.headers.get('content-type') ?? '', to: response.headers.get('location'), headers: response.headers, text: await response.text() };
};
const page = async ({ path, lang }) => {
  const { status, headers, text } = await get(path);
  expect(`/${path} answers`, status === 200, status);
  expect(`/${path} is in ${lang}`, text.includes(`<html lang="${lang}">`));
  expect(`/${path} names its own address`, text.includes(`<link rel="canonical" href="${site}${path}">`), text.match(/rel="canonical"[^>]*/)?.[0]);
  expect(`/${path} links Google Play`, text.includes(`id=${PLAY}`));
  expect(`/${path} links the App Store`, text.includes('class="cta apple"') && text.includes(`https://apps.apple.com/app/id${APPLE}`));
  expect(`/${path} links every language`, text.includes('<nav id="langs"') && copies.every((copy) => text.includes(`lang="${copy.lang}" hreflang="${hreflang(copy.lang)}"`)) && text.split('rel="alternate"').length - 1 === copies.length + 1);
  expect(`/${path} offers the iPhone app in Safari`, text.includes(`<meta name="apple-itunes-app" content="app-id=${APPLE}, affiliate-data=pt=`));
  const blocks = [...text.matchAll(/<script type="application\/ld\+json">(.*?)<\/script>/g)].map(([, raw]) => JSON.parse(raw));
  const data = blocks[0] ?? {};
  const types = blocks.map((b) => b['@type']);
  expect(`/${path} describes the app, organization and site as data`, data['@type'] === 'MobileApplication' && data.sameAs?.length === 2 && types.includes('Organization') && types.includes('WebSite'), types);
  if (site.startsWith('https://') && !path) {
    const required = ['strict-transport-security', 'content-security-policy', 'x-frame-options', 'x-content-type-options', 'referrer-policy'];
    const missing = required.filter((h) => !headers.get(h));
    expect('the root response carries all 5 security headers', !missing.length, missing);
  }
  const files = [...text.matchAll(/(?:href|src)="([^":#]+\.(?:css|js|png|woff2|webmanifest))"/g)].map(([, file]) => new URL(file, new URL(path, site)).href);
  const states = await Promise.all([...new Set([...files, `${site}share-${lang}.jpg`])].map(async (file) => [file, (await get(file)).status]));
  expect(`/${path} loads its ${states.length} files`, states.length > 4 && states.every(([, code]) => code === 200), states);
};
const json = async (path, name, right) => {
  const { status, type, text } = await get(path);
  let value;
  try { value = JSON.parse(text); } catch { value = undefined; }
  expect(name, status === 200 && /json/.test(type) && right(value), { status, type, text: text.slice(0, 200) });
};
await Promise.all([
  ...copies.map(page),
  ...copies.map(({ lang }) => json(`copy/${lang}.json`, `copy/${lang}.json is served`, (v) => v?.lang === lang && !!v?.title && !!v?.steps?.cover?.title)),
  get('', { headers: { 'Accept-Language': 'de-AT,de;q=0.9' } }).then(({ status, text }) => expect('/ does not server-redirect on Accept-Language', status === 200 && text.includes('<html lang="en">'), status)),
  json('.well-known/assetlinks.json', 'Android sees its app', (v) => v?.[0].target.package_name === PLAY && v[0].target.sha256_cert_fingerprints[0].length === 95),
  json('.well-known/apple-app-site-association', 'Apple sees its app', (v) => v?.applinks.details[0].appIDs[0] === 'C4ZVKS5KLX.com.banjen.ios'),
  json('manifest.webmanifest', 'the manifest names both apps', (v) => v?.related_applications.length === 2 && v.prefer_related_applications === true),
  ...[192, 512].map((size) => get(`icon-${size}.png`).then(({ status }) => expect(`the ${size} px install icon is there`, status === 200, status))),
  get('app-ads.txt').then(({ status, type, text }) => expect('AdMob sees its publisher', status === 200 && type.startsWith('text/plain') && text.trim() === 'google.com, pub-1572359805006702, DIRECT, f08c47fec0942fa0', { status, type, text })),
  get('robots.txt').then(({ status, text }) => expect('robots may read it', status === 200 && text.includes(`Sitemap: ${site}sitemap.xml`) && !/^Disallow: \/\s*$/m.test(text), text)),
  get('llms.txt').then(({ status, text }) => expect('llms.txt summarizes the product', status === 200 && text.includes('# Banjen') && text.includes(PLAY) && text.includes(APPLE), status)),
  get('sitemap.xml').then(({ status, text }) => expect('the sitemap lists every page', status === 200 && copies.every(({ path }) => text.includes(`<loc>${site}${path}</loc>`) && text.includes(`<loc>${site}${path}terms/</loc>`)), text)),
  get('https://github.com/danielgomezrico/banjen-tuner-app/blob/master/docs/PRIVACY_POLICY.md').then(({ status }) => expect('the privacy policy opens', status === 200, status)),
  ...copies.map(({ path, lang }) => get(`${path}terms/`).then(({ status, text }) => expect(`/${path}terms/ holds all ${SECTIONS} sections in ${lang}`, status === 200 && text.includes(`<html lang="${lang}">`) && text.split('<h2>').length - 1 === SECTIONS, status))),
  get('no-such-page').then(({ status }) => expect('a missing page says so', status === 404, status)),
]);
process.exit(failed ? 1 : 0);
