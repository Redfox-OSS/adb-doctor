# Marketplace screenshots

`1-one-click.png` … `4-report.png` are the listing images for JetBrains Marketplace (2560×1600, 16:10). Upload them,
in order, on the plugin page under **Edit › Media**; Marketplace has no API for this, so it is the one manual step.

They are rendered from `src/slides.html`, which frames the real panel captures in `docs/images/` with the logo and a
headline. To change the copy or swap a capture, edit `src/slides.html` (or replace the image in `docs/images/`), then:

```bash
docs/marketplace/render.sh
```

It needs Google Chrome (headless) and uses the system font, so render on macOS. Check every image by eye before
uploading: headlines on two lines, nothing cut off, no real serial numbers or user names in the captures.

## Promo video

`video/adb-wifi-doctor.mp4` (17 s, 1920×1080, about 3 MB, with music) and `video/adb-wifi-doctor-silent.mp4` are for
X/Twitter, LinkedIn and the like. Six cards from `video/frames.html` with a slow zoom and crossfades.

The music is made from scratch by `video/make-music.py` (plain sine synthesis, no samples or loops), so there is no
third-party copyright in it. Rebuild both files with:

```bash
docs/marketplace/video/render.sh
```

Needs Google Chrome, ffmpeg and python3; takes about a minute.
