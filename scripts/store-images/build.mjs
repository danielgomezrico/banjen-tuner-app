// Usage: node scripts/store-images/build.mjs [playOutDir] [appStoreOutDir]   needs macOS and the `browser` command
import { execFile } from 'node:child_process';
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '../..');
const playOut = resolve(process.argv[2] ?? join(root, 'android/fastlane/metadata/android'));
const appStoreOut = resolve(process.argv[3] ?? join(root, 'ios/store-images'));
const base64 = (path) => readFileSync(path).toString('base64');
const uri = (path, type) => `data:${type};base64,${base64(path)}`;

const catSource = readFileSync(join(root, 'web/src/cat.ts'), 'utf8');
const CAT = JSON.parse(catSource.slice(catSource.indexOf('{'), catSource.lastIndexOf('}') + 1));
const INK = '#3a1c12';
const SCENES = [
  { capture: 'standard-dgbd', ios: 'standard', pose: 'stand', panel: '#bfe0ee' },
  { capture: 'open-g', ios: 'openg', pose: 'laugh', panel: '#f4c169' },
  { capture: 'tunings', ios: 'tunings', pose: 'sit', panel: '#bfe0ee' },
  { capture: 'plectrum', ios: 'plectrum', pose: 'dance', panel: '#f28a45' },
];
// Drawn 1080 wide and scaled up to each size App Store Connect takes.
const APPLE = {
  iphone: {
    size: [1206, 2622], title: 138, line: 53, top: 120,
    frame: { width: 760, padding: 15, radius: 112 }, cat: [204, 2262, 1.12],
    panel: 'M30 1330L560 1240L540 2240L96 2296Z',
  },
  ipad: {
    size: [2064, 2752], title: 100, line: 41, top: 72,
    frame: { width: 716, padding: 20, radius: 48 }, cat: [196, 1372, 1.06],
    panel: 'M30 720L520 652L500 1360L86 1400Z',
  },
};

const cat = (pose, x, y, size) =>
  `<g transform="translate(${x} ${y}) scale(${size / 3})">${Object.values(CAT[pose])
    .map(({ ink, paper }) => `${paper && `<path d="${paper}" fill="#fff8ea"/>`}<path d="${ink}" fill="${INK}" fill-rule="evenodd"/>`)
    .join('')}</g>`;

const page = (width, height, css, body, scale = 1) => `<!doctype html><meta charset="utf-8"><style>
@font-face{font-family:"Young Serif";src:url(${uri(join(root, 'web/public/fonts/young-serif.woff2'), 'font/woff2')})}
@font-face{font-family:"DM Sans";src:url(${uri(join(root, 'web/public/fonts/dm-sans.woff2'), 'font/woff2')});font-weight:100 1000}
*{box-sizing:border-box;margin:0}html,body{width:${width}px;height:${height}px;overflow:hidden}
${scale === 1 ? '' : `body{width:${width / scale}px;height:${height / scale}px;transform:scale(${scale});transform-origin:0 0}`}body{position:relative;background:#fdf3e3;color:${INK};font-family:"DM Sans"}
body:after{content:"";position:absolute;inset:0;background:url(${uri(join(root, 'web/public/grain.png'), 'image/png')}) 0 0/220px;opacity:.5}
h1{font:400 1px/1.04 "Young Serif";letter-spacing:-.015em;text-wrap:balance}
svg{position:absolute;inset:0}${css}</style>${body}<script type="module">
await document.fonts.ready;
const title = document.querySelector('h1');
const tooBig = (size) => title.offsetHeight > size * 2.5 || title.getBoundingClientRect().right > innerWidth - 32;
for (let size = parseFloat(getComputedStyle(title).fontSize); tooBig(size) && size > 60; size -= 2) title.style.fontSize = size - 2 + 'px';
</script>`;

const shot = ({ title, line }, { capture, pose, panel }) => page(1080, 1920, `
header{position:absolute;left:76px;right:76px;top:92px}h1{font-size:122px}
p{margin-top:30px;font-size:47px;line-height:1.28;font-weight:500;text-wrap:balance}
.phone{position:absolute;right:70px;bottom:70px;width:578px;padding:15px;border-radius:78px;background:#160d0a;box-shadow:0 34px 60px #3a1c1247}
.phone img{display:block;width:100%;border-radius:64px}`, `
<svg viewBox="0 0 1080 1920"><path d="M34 1140L560 1062L540 1800L88 1842Z" fill="${panel}"/></svg>
<header><h1>${title}</h1><p>${line}</p></header>
<div class="phone"><img src="${uri(join(here, `app-screens/${capture}.png`), 'image/png')}"></div>
<svg viewBox="0 0 1080 1920">${cat(pose, 222, 1806, 1.0)}</svg>`);

const appleShot = ({ title, line }, { ios, pose, panel }, device, language, [width, height]) => {
  const look = APPLE[device];
  const { width: frame, padding, radius } = look.frame;
  const logical = (1080 * height) / width;
  return page(width, height, `
header{position:absolute;left:76px;right:76px;top:${look.top}px}h1{font-size:${look.title}px}
p{margin-top:.6em;font-size:${look.line}px;line-height:1.28;font-weight:500;text-wrap:balance}
.device{position:absolute;right:60px;bottom:62px;width:${frame}px;padding:${padding}px;border-radius:${radius}px;background:#160d0a;box-shadow:0 34px 60px #3a1c1247}
.device img{display:block;width:100%;border-radius:${radius - padding}px}
.iphone:after{content:"";position:absolute;left:50%;top:${padding + 27}px;width:210px;height:60px;border-radius:30px;background:#000;translate:-50% 0}`, `
<svg viewBox="0 0 1080 ${logical}"><path d="${look.panel}" fill="${panel}"/></svg>
<header><h1>${title}</h1><p>${line}</p></header>
<div class="device ${device}"><img src="${uri(join(here, `app-screens/ios/${device}-${ios}-${language}.jpg`), 'image/jpeg')}"></div>
<svg viewBox="0 0 1080 ${logical}">${cat(pose, ...look.cat)}</svg>`, width / 1080);
};

const banner = ({ title, line }) => page(1024, 500, `
header{position:absolute;left:484px;top:50%;translate:0 -50%}h1{font-size:88px}
p{margin-top:22px;font-size:35px;line-height:1.25;font-weight:600;color:#c23f0c}`, `
<svg viewBox="0 0 1024 500"><path d="M36 66L430 44L404 446L62 458Z" fill="#bfe0ee"/>${cat('dance', 234, 462, 1.0)}</svg>
<header><h1>${title}</h1><p>${line}</p></header>`);

const run = promisify(execFile);
const work = mkdtempSync(join(tmpdir(), 'store-images-'));
const jobs = [];
const draw = (html, size, targets) => jobs.push({ html, size, targets });

async function render({ html, size, targets }, id) {
  const [source, png, jpg] = ['html', 'png', 'jpg'].map((type) => join(work, `${id}.${type}`));
  writeFileSync(source, html);
  await run('browser', ['shot', `file://${source}`, png, size]);
  // The paper grain makes these 2 MB each as PNG.
  await run('sips', ['-s', 'format', 'jpeg', '-s', 'formatOptions', '92', png, '--out', jpg]);
  for (const target of targets) {
    mkdirSync(dirname(target), { recursive: true });
    copyFileSync(jpg, target);
  }
}

for (const { locales, banner: words, shots, appStore } of Object.values(JSON.parse(readFileSync(join(here, 'copy.json'), 'utf8')))) {
  const images = locales.map((locale) => join(playOut, locale, 'images'));
  draw(banner(words), '1024x500', images.map((dir) => join(dir, 'featureGraphic.jpg')));
  shots.forEach((words, i) => draw(shot(words, SCENES[i]), '1080x1920', images.flatMap((dir) =>
    ['phoneScreenshots', 'sevenInchScreenshots', 'tenInchScreenshots'].map((kind) => join(dir, kind, `${i + 1}.jpg`)))));
  for (const [device, { size }] of Object.entries(APPLE)) appStore.shots.forEach((words, i) =>
    draw(appleShot(words, SCENES[i], device, appStore.screens, size), size.join('x'),
      appStore.locales.map((locale) => join(appStoreOut, locale, `${device}-${i + 1}.jpg`))));
}

const queue = jobs.entries();
await Promise.all(Array.from({ length: 5 }, async () => {
  for (const [id, job] of queue) await render(job, id);
}));
rmSync(work, { recursive: true });
