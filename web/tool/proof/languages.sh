#!/usr/bin/env bash
# Measures every language as probe.sh does the first, without pictures: words cut or too many to read. languages.sh OUT [URL]
set -euo pipefail
scripts=${SKILL_DIR:-$HOME/.aip-cli/plugins/software-engineer/skills/build-landing-scrolable}/scripts
out=$1 url=${2:-http://127.0.0.1:4173/}
cd "$(dirname "$0")/../.."
export scripts out

# Two at a time: with more browsers the clock of the page slips, and it is what is measured.
# The path of English is empty, and xargs would join a line that ends in a space to the next: hence the full address.
jq -r --arg url "$url" '"\(.lang) \($url)\(.path)"' ${LANGS:-copy/*.json} | xargs -P 2 -L 1 bash -c '
  python3 "$scripts/probe.py" "$1" --out "$out/$0" --no-strip >/dev/null
  said=$(python3 "$scripts/check_sync.py" src/score.json public/music "$out/$0"/*/probe.json) || true
  echo "$0: $(tail -1 <<<"$said")"
  grep FAIL <<<"$said" | grep -v "^sync" | sed "s/^/  /"
  grep -q "sync: OK" <<<"$said"'
