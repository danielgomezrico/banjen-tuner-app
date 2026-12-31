// Builds the static site into dist/. SITE is the public address, for canonical links and the share picture.
import { build } from 'esbuild';
import { cp, mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { dirname } from 'node:path';

const site = process.env.SITE ?? 'http://127.0.0.1:4173/';
// The languages of both store listings. The first one of each language also serves its other regions.
const LANGUAGES = ['en', 'es-419', 'es-ES', 'pt-BR', 'pt-PT', 'it', 'fr', 'de'];
const locales = await Promise.all(LANGUAGES.map(async (lang) => JSON.parse(await readFile(`copy/${lang}.json`, 'utf8'))));

await rm('dist', { recursive: true, force: true });
await mkdir('dist', { recursive: true });
const [, page] = await Promise.all([
  build({ entryPoints: ['src/main.ts'], bundle: true, format: 'esm', target: 'es2022', minify: true, outfile: 'dist/main.js' }),
  build({ entryPoints: ['src/page.ts'], bundle: true, platform: 'node', format: 'esm', write: false }),
  build({ stdin: { contents: '@import "./src/story/story.css";@import "./src/scene.css";', loader: 'css', resolveDir: '.' }, bundle: true, minify: true, external: ['fonts/*', '*.png'], outfile: 'dist/style.css' }),
  cp('public', 'dist', { recursive: true, filter: (path) => !path.includes('.traces') }),
]);
const { appFiles, drawPage, drawTerms } = await import(`data:text/javascript;base64,${Buffer.from(page.outputFiles[0].contents).toString('base64')}`);
await mkdir('dist/copy', { recursive: true });
for (const copy of locales) {
  await mkdir(`dist/${copy.path}terms`, { recursive: true });
  await writeFile(`dist/copy/${copy.lang}.json`, JSON.stringify(copy));
  await writeFile(`dist/${copy.path}index.html`, drawPage(copy, locales, site));
  await writeFile(`dist/${copy.path}terms/index.html`, drawTerms(copy, locales, site, await readFile(`terms/${copy.lang}.md`, 'utf8')));
}
for (const [path, text] of Object.entries(appFiles(locales, site))) {
  await mkdir(dirname(`dist/${path}`), { recursive: true });
  await writeFile(`dist/${path}`, text);
}
console.log(`dist/ for ${site}`);
