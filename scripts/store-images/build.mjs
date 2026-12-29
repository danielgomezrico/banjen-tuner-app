// Usage: node scripts/store-images/build.mjs [outDir]   needs macOS and the `browser` command
import { execFileSync } from 'node:child_process';
import { copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '../..');
const out = resolve(process.argv[2] ?? join(root, 'android/fastlane/metadata/android'));
const base64 = (path) => readFileSync(path).toString('base64');
const uri = (path, type) => `data:${type};base64,${base64(path)}`;

const catSource = readFileSync(join(root, 'web/src/cat.ts'), 'utf8');
const CAT = JSON.parse(catSource.slice(catSource.indexOf('{'), catSource.lastIndexOf('}') + 1));
const INK = '#3a1c12';
const SCENES = [
  { capture: 'standard-dgbd', pose: 'stand', panel: '#bfe0ee' },
  { capture: 'open-g', pose: 'laugh', panel: '#f4c169' },
  { capture: 'tunings', pose: 'sit', panel: '#bfe0ee' },
  { capture: 'plectrum', pose: 'dance', panel: '#f28a45' },
];

const cat = (pose, x, y, size) =>
  `<g transform="translate(${x} ${y}) scale(${size / 3})">${Object.values(CAT[pose])
    .map(({ ink, paper }) => `${paper && `<path d="${paper}" fill="#fff8ea"/>`}<path d="${ink}" fill="${INK}" fill-rule="evenodd"/>`)
    .join('')}</g>`;

const page = (width, height, css, body) => `<!doctype html><meta charset="utf-8"><style>
@font-face{font-family:"Young Serif";src:url(${uri(join(root, 'web/public/fonts/young-serif.woff2'), 'font/woff2')})}
@font-face{font-family:"DM Sans";src:url(${uri(join(root, 'web/public/fonts/dm-sans.woff2'), 'font/woff2')});font-weight:100 1000}
*{box-sizing:border-box;margin:0}html,body{width:${width}px;height:${height}px;overflow:hidden}
body{position:relative;background:#fdf3e3;color:${INK};font-family:"DM Sans"}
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

const banner = ({ title, line }) => page(1024, 500, `
header{position:absolute;left:484px;top:50%;translate:0 -50%}h1{font-size:88px}
p{margin-top:22px;font-size:35px;line-height:1.25;font-weight:600;color:#c23f0c}`, `
<svg viewBox="0 0 1024 500"><path d="M36 66L430 44L404 446L62 458Z" fill="#bfe0ee"/>${cat('dance', 234, 462, 1.0)}</svg>
<header><h1>${title}</h1><p>${line}</p></header>`);

const work = mkdtempSync(join(tmpdir(), 'store-images-'));
function render(html, target, size) {
  const source = join(work, 'page.html');
  writeFileSync(source, html);
  mkdirSync(dirname(target), { recursive: true });
  const png = join(work, 'page.png');
  execFileSync('browser', ['shot', `file://${source}`, png, size]);
  // The paper grain makes these 2 MB each as PNG.
  execFileSync('sips', ['-s', 'format', 'jpeg', '-s', 'formatOptions', '92', png, '--out', target]);
}

for (const { locales, banner: words, shots } of Object.values(JSON.parse(readFileSync(join(here, 'copy.json'), 'utf8')))) {
  const [first, ...rest] = locales.map((locale) => join(out, locale, 'images'));
  const files = ['featureGraphic.jpg'];
  render(banner(words), join(first, files[0]), '1024x500');
  shots.forEach((words, i) => {
    const name = `${i + 1}.jpg`;
    render(shot(words, SCENES[i]), join(first, 'phoneScreenshots', name), '1080x1920');
    files.push(`phoneScreenshots/${name}`);
    for (const tablet of ['sevenInchScreenshots', 'tenInchScreenshots']) {
      mkdirSync(join(first, tablet), { recursive: true });
      copyFileSync(join(first, 'phoneScreenshots', name), join(first, tablet, name));
      files.push(`${tablet}/${name}`);
    }
  });
  for (const other of rest) for (const file of files) {
    mkdirSync(dirname(join(other, file)), { recursive: true });
    copyFileSync(join(first, file), join(other, file));
  }
}
rmSync(work, { recursive: true });
