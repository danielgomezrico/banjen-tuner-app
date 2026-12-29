# Banjen landing

The story of a banjo getting in tune, in seven full-screen steps with sound. English and Portuguese, static.

## Status

- **Stage:** Prod
- **Deployed:** <https://banjen.app> (Cloudflare Workers, `wrangler.jsonc`)

## Commands

```bash
npm install
npm run build        # dist/ ; SITE=https://example.com/ sets the public address
npm run deploy       # builds for banjen.app and publishes it (`npx wrangler login` once)
npm run check        # asks the published site for every page and store file
npm run serve        # http://127.0.0.1:4173/
npm run sound        # public/music/ from src/score.json and tool/sound/soundtrack.py (uv, ffmpeg, earshot)
npm run cat          # src/cat.ts, traced from the store art
```

`src/score.json` says on which beat everything happens. The picture and the music both read it: change a beat there, then run `sound` and `build`.

## Links with the store apps

`src/apps.ts` holds the app ids and writes the files that tie the site to them:

- `.well-known/assetlinks.json`: Android App Links, matched by the `banjen.app` filter in `AndroidManifest.xml`. The fingerprint is Google Play's signing key.
- `.well-known/apple-app-site-association`: iOS Universal Links. Works once the app has the Associated Domains entitlement.
- `app-ads.txt`: AdMob seller file. Both store listings name `banjen.app` as their website.
- `manifest.webmanifest`: makes Chrome on Android offer the Play app. `src/install.ts` opens that offer from the page's own button.
- `apple-itunes-app` tag (Safari's app banner), `MobileApplication` data, `robots.txt`, `sitemap.xml`.

## Checks

With the site served (needs the `browser` command and the `build-landing-scrolable` skill):

```bash
tool/proof/probe.sh /tmp/probe        # what is seen is heard, on phone and desktop
node tool/proof/check_live.mjs        # wheel, swipe, keys, pause, sound, less motion, layout
uv run --with numpy --with scipy python tool/proof/check_wobble.py   # the two notes really beat as written
tool/proof/share.sh                   # new share pictures
```

The skill's `check_score.py` reports "not whole bars" for `cover`, `sour`, `hush` and `match`. On purpose: equal steps felt
robotic, so each lasts what its own moment needs, and the bar is only broken where the music is silent or sparse.
