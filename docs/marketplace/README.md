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

The promo film lives in [`marketing/video/`](../../marketing/video/README.md): a 27-second animated film drawn in code
with Remotion, with an original synthesised soundtrack. Wide (1920×1080) and square (1080×1080) cuts.
