#!/usr/bin/env bash
# Sichert die Download-Zahlen in den Zweig „stats“. Aufruf: tools/download_stats.sh [anlass]
set -euo pipefail
REASON="${1:-zeitplan}"
TOKEN="${GITHUB_TOKEN:-${GH_TOKEN:-}}"
URL="https://x-access-token:${TOKEN}@github.com/${GITHUB_REPOSITORY}.git"
DIR="$(mktemp -d)"
SCRIPT="$(cd "$(dirname "$0")" && pwd)/download_stats.py"
if git ls-remote --exit-code --heads "$URL" stats >/dev/null 2>&1; then
  git clone -q --branch stats --depth 20 "$URL" "$DIR"
else
  git init -q -b stats "$DIR"
  git -C "$DIR" remote add origin "$URL"
fi
cd "$DIR"
git config user.name "MoCam Statistik"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
for i in 1 2 3; do
  python3 "$SCRIPT" "$DIR" "$REASON"
  git add -A
  git diff --cached --quiet && exit 0
  git commit -q -m "Download-Statistik $(date -u '+%Y-%m-%d %H:%M') ($REASON)"
  if git push -q origin stats; then exit 0; fi
  # Jemand war schneller: neu holen und noch einmal erfassen
  git fetch -q origin stats && git reset -q --hard origin/stats
done
exit 1
