// Every time in the film, in seconds. The times live in timeline.json so scripts/make-audio.py can
// put each click, tick and chime on the same frame as the picture.
import t from './timeline.json';

export const FPS = t.fps;
export const DURATION = t.duration;
export const T = t;

/** The ten checks, in the doctor's order. `fail` checks fail on the first run and pass after pairing. */
export const CHECKS: {title: string; ok: string; result: 'ok' | 'warn' | 'fail' | 'skip'; fixed?: string; bad?: string}[] = [
  {title: 'adb binary', result: 'ok', ok: 'Using ~/Android/Sdk/platform-tools/adb'},
  {title: 'adb server', result: 'ok', ok: 'adb server is responding'},
  {title: 'Devices adb already knows', result: 'warn', ok: 'No phone connected yet', fixed: 'Connected over Wi‑Fi: Pixel 8 Pro'},
  {title: 'Wi‑Fi discovery (mDNS)', result: 'ok', ok: 'Found a phone at 192.168.0.23'},
  {title: 'Connect', result: 'fail', ok: 'Every advertised phone is connected', bad: 'The phone refused the connection'},
  {title: 'Pairing', result: 'fail', ok: 'Paired again', bad: 'The phone no longer trusts this computer'},
  {title: 'Network', result: 'skip', ok: 'Not needed'},
  {title: 'Local network access', result: 'skip', ok: 'Not needed'},
  {title: 'Router', result: 'skip', ok: 'Not needed'},
  {title: 'USB fallback', result: 'skip', ok: 'Not needed'},
];
export const checkAt = (i: number) => T.checkStart + i * T.checkStep;

/** Captions: short and plain. */
export const CAPTIONS: {from: number; to: number; text: string}[] = [
  {from: 3.3, to: 5.4, text: 'Phone not showing up over Wi‑Fi?'},
  {from: 7.55, to: 9.4, text: 'Press Run Doctor.'},
  {from: 9.6, to: 12.0, text: 'It runs every check, in order.'},
  {from: 12.35, to: 14.4, text: 'Finds the cause, and the one fix.'},
  {from: 14.6, to: 17.6, text: 'Type the code your phone shows.'},
  {from: 18.1, to: 20.0, text: 'Connected. Back to work.'},
  {from: 20.5, to: 22.4, text: 'macOS, Windows and Linux.'},
];

/** What the close-up camera looks at (screen points), in order. Each move eases over ~0.9 s. */
export const FOCUS: {at: number; x: number; y: number}[] = [
  {at: 0, x: 1040, y: 230},
  {at: 9.3, x: 1040, y: 560},
  {at: 12.2, x: 1040, y: 300},
  {at: 14.1, x: 1040, y: 400},
  {at: 17.85, x: 1040, y: 260},
];
