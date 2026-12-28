# Banjen landing

The story of a banjo getting in tune, in seven full-screen steps with sound. English and Portuguese, static.

## Status

- **Stage:** WIP
- **Deployed:** nowhere

## Commands

```bash
npm install
npm run build        # dist/ ; SITE=https://example.com/ sets the public address
npm run serve        # http://127.0.0.1:4173/
npm run sound        # public/music/ from src/score.json and tool/sound/soundtrack.py (uv, ffmpeg, earshot)
npm run cat          # src/cat.ts, traced from the store art
```

`src/score.json` says on which beat everything happens. The picture and the music both read it: change a beat there, then run `sound` and `build`.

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
