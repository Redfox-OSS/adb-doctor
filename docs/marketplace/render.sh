#!/usr/bin/env bash
# Renders src/slides.html into the Marketplace screenshots (2560x1600) with headless Chrome.
set -euo pipefail
cd "$(dirname "$0")"
chrome="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
names=(1-one-click 2-every-check 3-fixes 4-report)
for i in 1 2 3 4; do
  page="src/.render-$i.html"
  sed "s/class=\"slide\" id=\"s$i\"/class=\"slide on\" id=\"s$i\"/" src/slides.html > "$page"
  "$chrome" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=1 \
    --allow-file-access-from-files --user-data-dir="${TMPDIR:-/tmp}/adb-doctor-render" --window-size=2560,1600 --virtual-time-budget=2000 \
    --screenshot="$PWD/${names[$((i-1))]}.png" "file://$PWD/$page" >/dev/null 2>&1
  rm -f "$page"
done
ls -1 ./*.png
