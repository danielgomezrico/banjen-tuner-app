#!/usr/bin/env bash
# Takes the share pictures, a frame of the moment all four strings ring, from the running site: share.sh [URL]
set -euo pipefail
url=${1:-http://127.0.0.1:4173/}
cd "$(dirname "$0")/../.."
shots=$(mktemp -d)
for page in $(jq -r '"\(.lang):\(.path)"' copy/*.json); do
  lang=${page%%:*}
  export BROWSER_SESSION="share-$lang" CHROME_DEVTOOLS_AXI_SESSION="share-$lang"
  browser chrome open about:blank >/dev/null
  browser chrome resize 1200 630 >/dev/null
  browser chrome open "$url${page#*:}#lab" >/dev/null
  browser chrome eval '() => window.lab.freeze("play", 11.1)' >/dev/null
  browser chrome eval '() => { const style = document.createElement("style"); style.textContent = ".ctl,.bars,.get{display:none!important}.story .brand{visibility:visible!important}"; document.head.append(style); return 1; }' >/dev/null
  browser chrome screenshot "$shots/$lang.png" >/dev/null
  browser chrome stop >/dev/null
  ffmpeg -v error -y -i "$shots/$lang.png" -vf scale=1200:630 -q:v 3 "public/share-$lang.jpg"
done
