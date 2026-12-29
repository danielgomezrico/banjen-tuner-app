/** What each page has to know about the others: where they are and what their readers call them. */
export type Language = { lang: string; path: string; name: string };

/** Google does not know regions such as 419, so the Latin American page stands for all Spanish that is not from Spain. */
export const hreflang = (lang: string) => (lang === 'es-419' ? 'es' : lang);

/** The page a reader would pick: their exact language first, then the first page in the same one. */
export function preferred(pages: Language[], wanted: readonly string[]) {
  const base = (lang: string) => lang.toLowerCase().split('-')[0];
  for (const want of wanted) {
    const found = pages.find(({ lang }) => lang.toLowerCase() === want.toLowerCase()) ?? pages.find(({ lang }) => base(lang) === base(want));
    if (found) return found;
  }
}

/** Puts the reader's own language next to the menu when this page is in another one. Nobody is sent anywhere unasked. */
export function offerLanguage(link: HTMLAnchorElement, pages: Language[], root: string) {
  const own = preferred(pages, navigator.languages);
  if (!own || own.lang === document.documentElement.lang) return;
  Object.assign(link, { href: `${root || './'}${own.path}`, lang: own.lang, hreflang: own.lang, textContent: own.name.replace(/ \(.*/, ''), hidden: false });
}
