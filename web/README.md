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

## The samba

A four-string banjo is at home in a roda de samba, so that is what the story sounds like: banjo, guitar, surdo, pandeiro,
tamborim and a cuica over I-VI7-ii7-V7. `samba` in `src/score.json` holds the strokes of each voice, in sixteenths, and the
cue it enters on. `tool/sound/soundtrack.py` plays them and `src/samba.ts` moves the picture with them: the drum in the sky
is the surdo, the bird taps the tamborim, the pandeiro shakes itself. `swing` (beats) brings the third and fourth sixteenths
forward. That they come early is documented (Naveda et al. 2011, doi:10.1080/09298215.2011.603833); how much is set by craft.

## Checks

With the site served (needs the `browser` command and the `build-landing-scrolable` skill, in `$SKILL_DIR`):

```bash
python3 $SKILL_DIR/scripts/pacing.py src/score.json        # how long each step needs, from what it shows
python3 $SKILL_DIR/scripts/check_score.py src/score.json
tool/proof/probe.sh /tmp/probe        # what is seen is heard, on phone and desktop
python3 $SKILL_DIR/scripts/check_live.py http://127.0.0.1:4173/ src/score.json   # wheel, swipe, keys, pause, sound, layout
node tool/proof/check_live.mjs        # what only this landing has: the roda, the links, strings at rest
uv run --with numpy --with scipy python tool/proof/check_wobble.py   # the two notes really beat as written
tool/proof/share.sh                   # new share pictures
```
