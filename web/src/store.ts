/** The published apps and their store links, shared between the static build and the browser. */
export const ANDROID = {
  id: 'com.makingiants.android.banjotuner',
  /** Google Play's app signing key, not the upload key: installs from the store carry this one. */
  signedBy: '2E:07:AA:9F:FC:19:F2:86:95:21:5C:12:E8:E7:DC:E7:BE:13:D2:47:D8:2B:0B:3E:CB:AA:84:B5:85:21:FB:0D',
};
export const IOS = {
  id: '6788381631',
  bundle: 'com.banjen.ios',
  team: 'C4ZVKS5KLX',
  /** `pt` in the links App Store Connect makes: the account, the same in every campaign. */
  provider: '129047011',
};

export const REPO = 'https://github.com/danielgomezrico/banjen-tuner-app';
export const PLAY = `https://play.google.com/store/apps/details?id=${ANDROID.id}`;
export const APP_STORE = `https://apps.apple.com/app/id${IOS.id}`;

const CAMPAIGN = 'landing';
const utm = (campaign: string, content: string) => ({ utm_source: 'banjen.app', utm_medium: 'website', utm_campaign: campaign, utm_content: content });
export const query = (values: Record<string, string>) => new URLSearchParams(values).toString();

/** Play Console reports only source and campaign, so the campaign says where the button was. It reads them from the address; `referrer` is what an install keeps. */
export function playLink(place: string, page?: { lang: string; store: string }, campaign = `${CAMPAIGN}-${place}`) {
  const tags = utm(campaign, page ? `${page.lang}-${place}` : place);
  return `${PLAY}&${query({ ...(page && { hl: page.store }), ...tags, referrer: query(tags) })}`;
}

/** App Store Connect reads no UTM, only these. One campaign for all links: it hides each one until it has 5 installs. */
export const APPLE_TAGS = { pt: IOS.provider, ct: CAMPAIGN, mt: '8' };
export const appStoreLink = (from: string) => `${APP_STORE}?${query({ ...utm(CAMPAIGN, from), ...APPLE_TAGS })}`;
