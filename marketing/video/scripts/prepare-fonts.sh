#!/bin/sh
# Copies macOS's own SF Pro and SF Pro Rounded into public/fonts for local renders.
# Apple's fonts are not redistributable, so public/fonts is git-ignored: run this on a Mac before rendering.
set -e
cd "$(dirname "$0")/.."
mkdir -p public/fonts
cp /System/Library/Fonts/SFNS.ttf public/fonts/SFNS.ttf
cp /System/Library/Fonts/SFNSRounded.ttf public/fonts/SFNSRounded.ttf
echo "Fonts ready in public/fonts"
