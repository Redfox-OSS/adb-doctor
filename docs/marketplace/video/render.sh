#!/usr/bin/env bash
# Builds the promo video: renders frames.html (6 cards at 3840x2160), then ffmpeg adds a slow zoom, crossfades and
# the self-made music from make-music.py. Output: adb-wifi-doctor.mp4 (with music) and adb-wifi-doctor-silent.mp4.
set -euo pipefail
cd "$(dirname "$0")"
chrome="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
work="${TMPDIR:-/tmp}/adb-doctor-video"; mkdir -p "$work"
for i in 1 2 3 4 5 6; do
  sed "s/class=\"slide\" id=\"s$i\"/class=\"slide on\" id=\"s$i\"/" frames.html > ".frame-$i.html"
  "$chrome" --headless=new --disable-gpu --hide-scrollbars --force-device-scale-factor=2 \
    --allow-file-access-from-files --user-data-dir="$work/chrome" --window-size=1920,1080 \
    --screenshot="$work/f$i.png" "file://$PWD/.frame-$i.html" >/dev/null 2>&1
  rm -f ".frame-$i.html"
done

# seconds each card is on screen (including its fade), and the fade length
D=(2.6 3.6 3.6 3.6 3.6 3.4); F=0.6; FPS=30
inputs=(); zooms=""
for i in 0 1 2 3 4 5; do
  frames=$(printf '%.0f' "$(echo "${D[$i]} * $FPS" | bc)")
  inputs+=(-i "$work/f$((i+1)).png")
  # slow push-in from 100% to 104%, centred
  zooms+="[$i:v]zoompan=z='1+0.04*on/$frames':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=$frames:s=1920x1080:fps=$FPS,setsar=1[z$i];"
done
chain="[z0]"; off=0
for i in 1 2 3 4 5; do
  off=$(echo "$off + ${D[$((i-1))]} - $F" | bc)
  chain+="[z$i]xfade=transition=fade:duration=$F:offset=$off"
  [[ $i -lt 5 ]] && chain+="[x$i];[x$i]" || chain+=",format=yuv420p[v]"
done
total=$(echo "$off + ${D[5]}" | bc)

ffmpeg -y -loglevel error "${inputs[@]}" -filter_complex "${zooms}${chain}" -map "[v]" \
  -c:v libx264 -preset slow -crf 24 -profile:v high -movflags +faststart -r $FPS adb-wifi-doctor-silent.mp4
python3 -I make-music.py "$total" "$work/music.wav"
ffmpeg -y -loglevel error -i adb-wifi-doctor-silent.mp4 -i "$work/music.wav" -c:v copy -af loudnorm=I=-16:TP=-1.5:LRA=7 -ar 44100 -c:a aac -b:a 128k -shortest \
  -movflags +faststart adb-wifi-doctor.mp4
ls -lh ./*.mp4
