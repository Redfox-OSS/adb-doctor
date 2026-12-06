export type SpringToken = {response: number; dampingRatio: number};

/**
 * Closed-form unit-mass spring released from rest at 0 toward 1, matching CASpringAnimation with
 * stiffness (2π/response)² and damping 4πζ/response (SpringToken in MotionTokens.swift).
 * Returns the progress at `t` seconds; 0 before the start.
 */
export function springAt(token: SpringToken, t: number): number {
  if (t <= 0) return 0;
  const w0 = (2 * Math.PI) / token.response;
  const z = token.dampingRatio;
  if (z < 1) {
    const wd = w0 * Math.sqrt(1 - z * z);
    const env = Math.exp(-z * w0 * t);
    return 1 - env * (Math.cos(wd * t) + ((z * w0) / wd) * Math.sin(wd * t));
  }
  return 1 - (1 + w0 * t) * Math.exp(-w0 * t);
}

export const lerp = (a: number, b: number, t: number) => a + (b - a) * t;

/** Smooth, unhurried ease for camera moves (quintic in-out with a gentle start). */
export function easeInOut(t: number): number {
  const x = Math.min(1, Math.max(0, t));
  return x < 0.5 ? 16 * x ** 5 : 1 - (-2 * x + 2) ** 5 / 2;
}
/** cubic-bezier(0.65, 0, 0.35, 1)-like, softer than quintic; used for long camera dollies. */
export function easeInOutSine(t: number): number {
  const x = Math.min(1, Math.max(0, t));
  return -(Math.cos(Math.PI * x) - 1) / 2;
}
export function easeOutCubic(t: number): number {
  const x = Math.min(1, Math.max(0, t));
  return 1 - (1 - x) ** 3;
}
/** Strong UI ease-out, cubic-bezier(0.23, 1, 0.32, 1), solved numerically. */
export function easeOutStrong(t: number): number {
  return bezier(0.23, 1, 0.32, 1, t);
}
export function easeInOutStrong(t: number): number {
  return bezier(0.65, 0, 0.35, 1, t);
}

function bezier(x1: number, y1: number, x2: number, y2: number, t: number): number {
  const x = Math.min(1, Math.max(0, t));
  const cx = 3 * x1, bx = 3 * (x2 - x1) - cx, ax = 1 - cx - bx;
  const cy = 3 * y1, by = 3 * (y2 - y1) - cy, ay = 1 - cy - by;
  let u = x;
  for (let i = 0; i < 8; i++) {
    const xu = ((ax * u + bx) * u + cx) * u - x;
    const d = (3 * ax * u + 2 * bx) * u + cx;
    if (Math.abs(d) < 1e-6) break;
    u -= xu / d;
  }
  u = Math.min(1, Math.max(0, u));
  return ((ay * u + by) * u + cy) * u;
}

/** 0→1 linear ramp between two times (seconds). */
export function ramp(t: number, start: number, end: number): number {
  if (end <= start) return t >= end ? 1 : 0;
  return Math.min(1, Math.max(0, (t - start) / (end - start)));
}
