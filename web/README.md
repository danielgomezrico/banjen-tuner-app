# Banjen landing

The story of a banjo getting in tune, in seven full-screen steps with sound. Static, in every language of the store listings.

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
```

From the repo root, `make deploy-web` installs, deploys and checks in one go.

`src/score.json` says on which beat everything happens. The picture and the music both read it: change a beat there, then run `sound` and `build`.

## The phone and the words

The phone hangs at the top left, next to the words, and what it sounds travels to the cat. `speak` in `src/banjo.ts` moves both
as one: they float and swell together, the title of `match` has a double that closes as the wobble slows, and each note name
in `play` hops when the phone sounds it.

## The cat

One drawing that moves, not a set of poses. `src/cat-motion.ts` says what it does on each beat and is the only thing that moves
it; `src/cat-rig.ts` turns that into limbs that bend and reach; `src/cat-drawing.ts` is its first markup. The head is the
store art (`src/cat-head.json`, from `scripts/store-images/trace_cat.py`), the rest is drawn by the code. The body faces the
reader and only the head turns, so no step needs a mirrored cat. The store images keep the traced poses.

A step starts from whatever the cat was doing, and its paws are on the phone, the string and the peg when those sound:
`tool/proof/check_live.mjs` measures both.

## Languages

One file each in `copy/`, listed in `build.mjs`: English, Spanish (Latin America, Spain), Portuguese (Brazil, Portugal), Italian,
French and German. The steps last what the longest of them needs to be read, so a new or longer text goes through
`tool/proof/languages.sh`.

The terms of service are in `terms/`, one file per language, served at `terms/` under each page. The version in a reader's
language is the one that binds, so a change goes into all of them, with a new date: section 10 keeps old readers on the old text.

## Accessibility

WCAG 2.2 AA. What the drawing adds to the axe rules:

- `steps.*.scene` in each copy describes the picture of a step. It names the drawing, and `src/speak.ts` reads title, line and
  scene aloud when a step was asked for, never when the story moves on by itself.
- `strings.each` names the four strings. The buttons lie on the drawn ones in the last step: Tab reaches them, Enter plucks.
- The first Tab offers to skip the story. Tab pauses it, so nothing moves away from under the focus.
- Less motion: the same story, settled and quiet.

`tool/proof/check_a11y.mjs` checks all of it, with axe-core and with a real keyboard, and measures the words on the drawing from
its pixels.

## The samba

A four-string banjo is at home in a roda de samba, so that is what the story sounds like: banjo, guitar, surdo, pandeiro,
tamborim and a cuica over I-VI7-ii7-V7. `samba` in `src/score.json` holds the strokes of each voice, in sixteenths, and the
cue it enters on. `tool/sound/soundtrack.py` plays them and `src/samba.ts` moves the picture with them: the drum in the sky
is the surdo, the bird taps the tamborim, the pandeiro shakes itself. `swing` (beats) brings the third and fourth sixteenths
forward. That they come early is documented (Naveda et al. 2011, doi:10.1080/09298215.2011.603833); how much is set by craft.

## Links with the store apps

`src/apps.ts` holds the app ids and writes the files that tie the site to them:

- `.well-known/assetlinks.json`: Android App Links, matched by the `banjen.app` filter in `AndroidManifest.xml`. The fingerprint is Google Play's signing key.
- `.well-known/apple-app-site-association`: iOS Universal Links. Works once the app has the Associated Domains entitlement.
- `app-ads.txt`: AdMob seller file. Both store listings name `banjen.app` as their website.
- `manifest.webmanifest`: makes Chrome on Android offer the Play app. `src/install.ts` opens that offer from the page's own button.
- Campaign tags: `playLink` and `appStoreLink`. Play Console reports `utm_source` (`banjen.app`, the whole site) and `utm_campaign`
  (`landing-anim-step<1-7>`, the step on screen when a button of the story was pressed, `landing-end` under it, and
  `landing-install-prompt`), and an install keeps them in `referrer`. `utm_content` is `<language>-<place>`: there `dock`, the
  button that stays through the story, is told apart from those in `cover` and `rest`. The App Store ignores UTM: it reads `ct`, always `landing`, next to the account's
  provider token (`pt`). App Store Connect shows it under Analytics > Acquisition > Campaigns after 5 installs.
- `apple-itunes-app` tag (Safari's app banner), `MobileApplication`, `Organization` and `WebSite` data, `robots.txt`, `sitemap.xml`, `llms.txt`.

## Checks

With the site served (needs the `browser` command and the `build-landing-scrolable` skill, in `$SKILL_DIR`):

```bash
python3 $SKILL_DIR/scripts/pacing.py src/score.json        # how long each step needs, from what it shows
python3 $SKILL_DIR/scripts/check_score.py src/score.json
tool/proof/probe.sh /tmp/probe        # what is seen is heard, on phone and desktop
python3 $SKILL_DIR/scripts/check_live.py http://127.0.0.1:4173/ src/score.json   # wheel, swipe, keys, pause, sound, layout
node tool/proof/check_live.mjs        # what only this landing has: the roda, the links, strings at rest
node tool/proof/check_a11y.mjs        # axe, keyboard, screen reader texts, contrast; add part names to run only those
uv run --with numpy --with scipy python tool/proof/check_wobble.py   # the two notes really beat as written
tool/proof/languages.sh /tmp/languages   # every language: words cut, or too many to read
tool/proof/share.sh                   # new share pictures, one per language
```
