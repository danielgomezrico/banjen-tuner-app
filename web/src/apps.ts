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

const PLAY = `https://play.google.com/store/apps/details?id=${ANDROID.id}`;
const APP_STORE = `https://apps.apple.com/app/id${IOS.id}`;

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

type Page = { lang: string; path: string; title: string; description: string };

export function appTags(copy: Page, site: string, root: string) {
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
    offers: { '@type': 'Offer', price: '0', priceCurrency: 'USD' },
    installUrl: [PLAY, APP_STORE],
    sameAs: [PLAY, APP_STORE],
  };
  return `<meta name="apple-itunes-app" content="app-id=${IOS.id}, affiliate-data=${query(APPLE_TAGS).replaceAll('&', '&amp;')}">
<link rel="manifest" href="${root}manifest.webmanifest">
<script type="application/ld+json">${JSON.stringify(app)}</script>`;
}

export function appFiles(pages: Page[], site: string): Record<string, string> {
  const json = (value: unknown) => `${JSON.stringify(value, null, 2)}\n`;
  const alternates = [...pages.map(({ lang, path }) => [lang, path]), ['x-default', '']]
    .map(([lang, path]) => `<xhtml:link rel="alternate" hreflang="${hreflang(lang)}" href="${site}${path}"/>`).join('');
  return {
    '.well-known/assetlinks.json': json([{
      relation: ['delegate_permission/common.handle_all_urls'],
      target: { namespace: 'android_app', package_name: ANDROID.id, sha256_cert_fingerprints: [ANDROID.signedBy] },
    }]),
    '.well-known/apple-app-site-association': json({
      applinks: { details: [{ appIDs: [`${IOS.team}.${IOS.bundle}`], components: [{ '/': '*' }] }] },
    }),
    'app-ads.txt': `google.com, ${ADMOB_PUBLISHER}, DIRECT, f08c47fec0942fa0\n`,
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
${pages.map(({ path }) => `<url><loc>${site}${path}</loc>${alternates}</url>`).join('\n')}
</urlset>
`,
    _headers: `/*
  X-Content-Type-Options: nosniff
  Referrer-Policy: strict-origin-when-cross-origin
/.well-known/apple-app-site-association
  Content-Type: application/json
/fonts/*
  Cache-Control: public, max-age=604800
/music/*
  Cache-Control: public, max-age=86400
`,
  };
}
