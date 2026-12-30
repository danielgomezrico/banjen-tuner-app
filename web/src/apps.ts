import { createHash } from 'node:crypto';
import { hreflang } from './languages';

/** The published apps this site speaks for, and the public files that let the stores, Google and the phones confirm it. */
const ANDROID = {
  id: 'com.makingiants.android.banjotuner',
  /** Google Play's app signing key, not the upload key: installs from the store carry this one. */
  signedBy: '2E:07:AA:9F:FC:19:F2:86:95:21:5C:12:E8:E7:DC:E7:BE:13:D2:47:D8:2B:0B:3E:CB:AA:84:B5:85:21:FB:0D',
};
const IOS = {
  id: '6788381631',
  bundle: 'com.banjen.ios',
  team: 'C4ZVKS5KLX',
  /** `pt` in the links App Store Connect makes: the account, the same in every campaign. */
  provider: '129047011',
};
const ADMOB_PUBLISHER = 'pub-1572359805006702';

export const REPO = 'https://github.com/danielgomezrico/banjen-tuner-app';
export const PLAY = `https://play.google.com/store/apps/details?id=${ANDROID.id}`;
export const APP_STORE = `https://apps.apple.com/app/id${IOS.id}`;

/** Before the first paint: set by main.js alone, the first step would jump from its place in a plain page to the full screen. */
export const LIVE_JS = "document.currentScript.parentElement.dataset.live='';addEventListener('error',e=>e.target?.src?.endsWith('/main.js')&&delete document.querySelector('.story').dataset.live,true)";

const CAMPAIGN = 'landing';
const utm = (campaign: string, content: string) => ({ utm_source: 'banjen.app', utm_medium: 'website', utm_campaign: campaign, utm_content: content });
const query = (values: Record<string, string>) => new URLSearchParams(values).toString();

/** Play Console reports only source and campaign, so the campaign says where the button was. It reads them from the address; `referrer` is what an install keeps. */
export function playLink(place: string, page?: { lang: string; store: string }, campaign = `${CAMPAIGN}-${place}`) {
  const tags = utm(campaign, page ? `${page.lang}-${place}` : place);
  return `${PLAY}&${query({ ...(page && { hl: page.store }), ...tags, referrer: query(tags) })}`;
}

/** App Store Connect reads no UTM, only these. One campaign for all links: it hides each one until it has 5 installs. */
const APPLE_TAGS = { pt: IOS.provider, ct: CAMPAIGN, mt: '8' };
export const appStoreLink = (from: string) => `${APP_STORE}?${query({ ...utm(CAMPAIGN, from), ...APPLE_TAGS })}`;

type Page = { lang: string; path: string; name: string; title: string; description: string; after: { terms: string } };

export function orgAndSiteSchemas(copy: Pick<Page, 'description'>, locales: Pick<Page, 'lang'>[], site: string) {
  const org = {
    '@context': 'https://schema.org',
    '@type': 'Organization',
    '@id': `${site}#organization`,
    name: 'Banjen',
    url: site,
    logo: { '@type': 'ImageObject', url: `${site}icon-512.png`, width: 512, height: 512 },
    description: copy.description,
    founder: { '@type': 'Person', name: 'Daniel Gomez Rico' },
    sameAs: [PLAY, APP_STORE, REPO],
  };
  const webSite = {
    '@context': 'https://schema.org',
    '@type': 'WebSite',
    '@id': `${site}#website`,
    name: 'Banjen',
    alternateName: 'banjen.app',
    url: site,
    description: copy.description,
    inLanguage: locales.map(({ lang }) => lang),
    isAccessibleForFree: true,
    publisher: { '@id': `${site}#organization` },
  };
  return [org, webSite];
}

export function appTags(copy: Page, locales: Page[], site: string, root: string) {
  const app = {
    '@context': 'https://schema.org',
    '@type': 'MobileApplication',
    '@id': `${site}#app`,
    name: 'Banjen',
    description: copy.description,
    url: `${site}${copy.path}`,
    image: `${site}icon-512.png`,
    inLanguage: copy.lang,
    applicationCategory: 'MusicApplication',
    operatingSystem: 'Android, iOS',
    isAccessibleForFree: true,
    publisher: { '@id': `${site}#organization` },
    offers: { '@type': 'Offer', price: '0', priceCurrency: 'USD' },
    installUrl: [PLAY, APP_STORE],
    sameAs: [PLAY, APP_STORE],
  };
  const schemas = [app, ...orgAndSiteSchemas(copy, locales, site)]
    .map((block) => `<script type="application/ld+json">${JSON.stringify(block)}</script>`)
    .join('\n');
  return `<meta name="apple-itunes-app" content="app-id=${IOS.id}, affiliate-data=${query(APPLE_TAGS).replaceAll('&', '&amp;')}">
<link rel="manifest" href="${root}manifest.webmanifest">
${schemas}`;
}

function llmsTxt(pages: Page[], site: string) {
  return `# Banjen

> Free banjo and cavaquinho tuner by ear for Android and iPhone. Tap a string, hear a steady synthesized reference tone, and turn the peg until both sounds match. No microphone required, works offline, no account, no subscription.

## Product facts

- Category: Music tuner app (ear-training reference tone tuner)
- Platforms: Android (Google Play) and iOS / iPadOS 17+ (App Store)
- Price: Free (small idle banner ad hidden while a string plays; no subscription, no sign-up)
- Permissions: No microphone needed to tune by ear; works completely offline
- Reference pitch: Adjustable from A=432 Hz to A=446 Hz (default A=440 Hz)

## Supported tunings

- 4-string banjo and Brazilian cavaquinho / cavaco: Standard D-G-B-D, Plectrum C-G-B-D, Chicago D-G-B-E
- 5-string banjo: Open G (g-D-G-B-D), Double C (g-C-G-C-D), Modal / Sawmill (g-D-G-C-D), Drop C (g-C-G-B-D), Open D (f#-D-F#-A-D)

## Downloads

- [Google Play (Android)](${PLAY})
- [App Store (iPhone and iPad)](${APP_STORE})

## Pages by language

${pages.map(({ name, path, title }) => `- [${name}: ${title}](${site}${path})`).join('\n')}

## Legal and source

- [Terms of service](${site}terms/)
- [Privacy policy](${REPO}/blob/master/docs/PRIVACY_POLICY.md)
- [Open-source repository (MIT)](${REPO})
`;
}

export function appFiles(pages: Page[], site: string): Record<string, string> {
  const json = (value: unknown) => `${JSON.stringify(value, null, 2)}\n`;
  const liveHash = createHash('sha256').update(LIVE_JS).digest('base64');
  const alternates = (suffix = '') =>
    [...pages.map(({ lang, path }) => [lang, `${path}${suffix}`]), ['x-default', suffix]]
      .map(([lang, path]) => `<xhtml:link rel="alternate" hreflang="${hreflang(lang)}" href="${site}${path}"/>`)
      .join('');
  const homeAlternates = alternates();
  const termsAlternates = alternates('terms/');
  const csp = [
    "default-src 'self'",
    `script-src 'self' 'sha256-${liveHash}'`,
    "style-src 'self' 'unsafe-inline'",
    "img-src 'self' data:",
    "font-src 'self'",
    "media-src 'self'",
    "connect-src 'self'",
    "object-src 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'none'",
  ].join('; ');
  return {
    '.well-known/assetlinks.json': json([{
      relation: ['delegate_permission/common.handle_all_urls'],
      target: { namespace: 'android_app', package_name: ANDROID.id, sha256_cert_fingerprints: [ANDROID.signedBy] },
    }]),
    '.well-known/apple-app-site-association': json({
      applinks: { details: [{ appIDs: [`${IOS.team}.${IOS.bundle}`], components: [{ '/': '*' }] }] },
    }),
    'app-ads.txt': `google.com, ${ADMOB_PUBLISHER}, DIRECT, f08c47fec0942fa0\n`,
    'llms.txt': llmsTxt(pages, site),
    'manifest.webmanifest': json({
      name: pages[0].title,
      short_name: 'Banjen',
      description: pages[0].description,
      start_url: '/',
      display: 'browser',
      background_color: '#fdf3e3',
      theme_color: '#fdf3e3',
      icons: [192, 512].map((size) => ({ src: `icon-${size}.png`, sizes: `${size}x${size}`, type: 'image/png' })),
      // Chrome on Android then offers the Play app itself instead of a shortcut to this page.
      prefer_related_applications: true,
      related_applications: [
        { platform: 'play', id: ANDROID.id, url: playLink('install-prompt') },
        { platform: 'itunes', id: IOS.id, url: appStoreLink('manifest') },
      ],
    }),
    'robots.txt': `User-agent: *\nAllow: /\n\nSitemap: ${site}sitemap.xml\n`,
    'sitemap.xml': `<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">
${pages.map(({ path }) => `<url><loc>${site}${path}</loc>${homeAlternates}</url>`).join('\n')}
${pages.map(({ path }) => `<url><loc>${site}${path}terms/</loc>${termsAlternates}</url>`).join('\n')}
</urlset>
`,
    _headers: `/*
  Strict-Transport-Security: max-age=31536000; includeSubDomains
  Content-Security-Policy: ${csp}
  X-Frame-Options: DENY
  X-Content-Type-Options: nosniff
  Referrer-Policy: strict-origin-when-cross-origin
  Permissions-Policy: camera=(), microphone=(), geolocation=()
/.well-known/apple-app-site-association
  Content-Type: application/json
/llms.txt
  Content-Type: text/plain; charset=utf-8
/fonts/*
  Cache-Control: public, max-age=604800
/music/*
  Cache-Control: public, max-age=86400
`,
  };
}
