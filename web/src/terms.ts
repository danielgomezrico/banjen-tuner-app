import { orgAndSiteSchemas } from './apps';
import { hreflang } from './languages';
import type { Page } from './page';

const inline = (text: string) =>
  text.replaceAll('&', '&amp;').replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>').replace(/\[(.+?)\]\((.+?)\)/g, '<a href="$2">$1</a>');

const plain = (text: string) =>
  text.replace(/\*\*(.+?)\*\*/g, '$1').replace(/\[(.+?)\]\(.+?\)/g, '$1').replaceAll('"', '&quot;');

/** Only what the files in terms/ use: headings, paragraphs, lists, bold and links. */
const toHtml = (markdown: string) =>
  markdown.trim().split(/\n{2,}/).map((block) => {
    const [, marks, title] = /^(#{1,2}) (.+)$/.exec(block) ?? [];
    if (marks) return `<h${marks.length}>${inline(title)}</h${marks.length}>`;
    if (!block.startsWith('- ')) return `<p>${inline(block)}</p>`;
    return `<ul>${block.split('\n').map((line) => `<li>${inline(line.slice(2))}</li>`).join('')}</ul>`;
  }).join('\n');

export function drawTerms(copy: Page, locales: Page[], site: string, markdown: string) {
  const root = copy.path ? '../../' : '../';
  const links = locales.map(({ lang, path, name }) => `<a href="${root}${path}terms/" lang="${lang}" hreflang="${hreflang(lang)}"${lang === copy.lang ? ' aria-current="page"' : ''}>${name}</a>`).join('');
  const summary = plain(markdown.trim().split(/\n{2,}/).find((block) => !block.startsWith('#') && !block.startsWith('- ') && block.length > 40) ?? copy.description);
  const title = `${copy.after.terms} | Banjen`;
  const url = `${site}${copy.path}terms/`;
  const webPage = {
    '@context': 'https://schema.org',
    '@type': 'WebPage',
    '@id': `${url}#webpage`,
    name: copy.after.terms,
    description: summary.replaceAll('&quot;', '"'),
    url,
    inLanguage: copy.lang,
    isPartOf: { '@id': `${site}#website` },
    publisher: { '@id': `${site}#organization` },
  };
  const schemas = [webPage, ...orgAndSiteSchemas({ description: copy.description }, locales, site)]
    .map((block) => `<script type="application/ld+json">${JSON.stringify(block)}</script>`)
    .join('\n');
  return `<!doctype html>
<html lang="${copy.lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title}</title>
<meta name="description" content="${summary}">
<meta name="theme-color" content="#fdf3e3">
<link rel="icon" href="${root}icon.png">
<link rel="canonical" href="${url}">
${locales.map(({ lang, path }) => `<link rel="alternate" hreflang="${hreflang(lang)}" href="${site}${path}terms/">`).join('\n')}
<link rel="alternate" hreflang="x-default" href="${site}terms/">
<meta property="og:type" content="website"><meta property="og:site_name" content="Banjen"><meta property="og:title" content="${title}"><meta property="og:description" content="${summary}"><meta property="og:url" content="${url}"><meta property="og:image" content="${site}share-${copy.lang}.jpg"><meta property="og:image:alt" content="${copy.steps.play.scene}"><meta name="twitter:card" content="summary_large_image">
${schemas}
<link rel="stylesheet" href="${root}style.css">
</head>
<body>
<main class="terms">
<a class="home" href="../">BANJEN</a>
${toHtml(markdown)}
</main>
<footer class="foot"><nav id="langs" aria-label="${copy.languages}">${links}</nav></footer>
</body>
</html>
`;
}
