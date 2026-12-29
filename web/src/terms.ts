import type { Page } from './page';

const inline = (text: string) =>
  text.replaceAll('&', '&amp;').replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>').replace(/\[(.+?)\]\((.+?)\)/g, '<a href="$2">$1</a>');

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
  const links = locales.map(({ lang, path, name }) => `<a href="${root}${path}terms/" lang="${lang}" hreflang="${lang}"${lang === copy.lang ? ' aria-current="page"' : ''}>${name}</a>`).join('');
  return `<!doctype html>
<html lang="${copy.lang}">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${copy.after.terms} | Banjen</title>
<meta name="theme-color" content="#fdf3e3">
<link rel="icon" href="${root}icon.png">
<link rel="canonical" href="${site}${copy.path}terms/">
<link rel="stylesheet" href="${root}style.css">
</head>
<body>
<main class="terms">
<a class="home" href="../">BANJEN</a>
${toHtml(markdown)}
</main>
<footer class="foot"><nav aria-label="${copy.languages}">${links}</nav></footer>
</body>
</html>
`;
}
