#!/usr/bin/env bash
# Renders the story's soundtrack: build.sh soundtrack.py score.json music/ [step ids to render only those]
set -euo pipefail

command -v uv >/dev/null || { echo "Install uv: brew install uv" >&2; exit 1; }
command -v ffmpeg >/dev/null || { echo "Install ffmpeg: brew install ffmpeg" >&2; exit 1; }
EARSHOT=613c86743cc912c1dbbbf7a8c54ac472184b5b05
here=$(cd "$(dirname "$0")" && pwd)
script=$1 SCORE=$2 OUT=$3
shift 3
mkdir -p "$OUT"
export SCORE OUT PYTHONPATH="$here"
exec uv run --quiet --no-project --python 3.12 --with pyloudnorm \
  --with "earshot @ git+https://github.com/Leonxlnx/earshot@$EARSHOT" python "$script" "$@"
