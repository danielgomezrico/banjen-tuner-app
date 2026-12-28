#!/usr/bin/env bash
# Measures the running site and checks that what is seen is heard: probe.sh OUT [URL] [BEATS]
# The skill's probe takes minutes on the whole story, so each part of it runs on its own and the results are joined.
set -euo pipefail
scripts=${SKILL_DIR:-$HOME/.aip-cli/plugins/software-engineer/skills/build-landing-scrolable}/scripts
out=$1 url=${2:-http://127.0.0.1:4173/} beats=${3:-3.1,5.7,7.4}
cd "$(dirname "$0")/../.."

for steps in cover,sour pile,hush match,play rest; do
  python3 "$scripts/probe.py" "$url" --out "$out/parts/${steps%%,*}" --beats "$beats" --steps "$steps" >/dev/null &
done
wait
for size in 390x844 1440x860; do
  mkdir -p "$out/$size"
  jq -s add "$out"/parts/{cover,pile,match,rest}/"$size"/probe.json >"$out/$size/probe.json"
  ffmpeg -v error -y -i "$out/parts/cover/$size/strip.png" -i "$out/parts/pile/$size/strip.png" -i "$out/parts/match/$size/strip.png" \
    -i "$out/parts/rest/$size/strip.png" -filter_complex vstack=4 "$out/$size/strip.png"
done
python3 "$scripts/check_sync.py" src/score.json public/music "$out/390x844/probe.json" "$out/1440x860/probe.json"
