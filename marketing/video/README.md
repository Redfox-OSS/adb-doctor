# ADB Wi-Fi Doctor promo film

A 27-second film drawn entirely in code with [Remotion](https://www.remotion.dev) (React → MP4). It uses no screen
recordings or stock footage. A generic laptop opens on a dark stage with an IDE on screen. The camera moves in to the
doctor's tool window: Run Doctor is pressed, the ten checks tick through, pairing is found to be the problem, and the
pair form fills in while a phone shows the code. The phone connects, and the camera pulls back to an end card.

The soundtrack (music, clicks, check ticks, key taps, whooshes, a chime on connect) is synthesised from scratch by
`scripts/make-audio.py`, with no samples, so it is copyright-free. Each sound is on a cue from the timeline.

This folder is self-contained: its own `package.json`, nothing shared with the plugin build.

## Render

Needs macOS (for the SF Pro fonts), Node 18+, python3 and ffmpeg (for the small versions). Remotion downloads its own headless Chrome and ffmpeg.

```sh
cd marketing/video
npm install
./scripts/prepare-fonts.sh   # copies SF Pro from /System/Library/Fonts into public/fonts (git-ignored)
npm run render               # audio, then both cuts
```

| File | Composition | Size |
|---|---|---|
| `out/adb-wifi-doctor-1080p.mp4` | `Doctor` | 1920 × 1080, 60 fps |
| `out/adb-wifi-doctor-square.mp4` | `DoctorSquare` | 1080 × 1080, 60 fps |
| `out/*-small.mp4` | both | the same, re-encoded for X/LinkedIn (about 5 MB and 4 MB) |

`npm run studio` scrubs the film live; `npx remotion still Doctor out/frame.png --frame=600` renders one frame.
After changing any time, run `npm run audio` so the sounds move with the picture.

## How it's built

| File | What it does |
|---|---|
| `src/timeline.json` | Every cue in seconds. The film and `make-audio.py` both read it. |
| `src/timeline.ts` | The checks and their results, captions, and where the close-up camera looks. |
| `src/Film.tsx` | Camera (orbit, dolly in, pull back), phone overlay, captions, end card, soundtrack |
| `src/scene/Laptop.tsx` | Generic CSS-3D laptop, from the Zenith film |
| `src/scene/Screen.tsx` | The IDE (no product marks), the tool window sliding in, the pointer |
| `src/ui/Panel.tsx` | The doctor's tool window, redrawn from the plugin's layout and states |
| `src/scene/Phone.tsx` | A generic Android phone on the Wireless debugging pairing screen |
| `scripts/make-audio.py` | Music and sound effects → `public/audio.wav` (git-ignored, rebuilt by `npm run render`) |

## Changing it

- **Copy:** `CAPTIONS` in `src/timeline.ts`. Keep them short and plain.
- **Timing:** move the cues in `src/timeline.json`, then `npm run audio`.
- **Panel changes:** if the plugin's panel changes (wording, a new check), mirror it in `src/ui/Panel.tsx` and `CHECKS`.
- The pairing code on the phone is made up. Never put a real one here.
