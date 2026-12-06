import React from 'react';
import {AbsoluteFill, Audio, Img, staticFile, useCurrentFrame, useVideoConfig} from 'remotion';
import {BASE, BEZEL, K, Laptop, LID, LID_OPEN_TILT} from './scene/Laptop';
import {Screen} from './scene/Screen';
import {Phone, phoneIn} from './scene/Phone';
import {CAPTIONS, FOCUS, T} from './timeline';
import {easeInOutStrong, easeOutCubic, easeOutStrong, lerp, ramp} from './ui/spring';
import {FONT_TEXT, SCREEN_W} from './ui/tokens';
import {loadFonts} from './fonts';

loadFonts();

export type FilmProps = {layout: 'wide' | 'square'};
type Cam = {pitch: number; yaw: number; s: number; x: number; y: number; z: number};

/** World position (points) of a point on the open screen. */
function onScreen(sx: number, sy: number) {
  const a = (LID_OPEN_TILT * Math.PI) / 180;
  const ly = -LID.h + BEZEL.top + sy;
  return {x: sx - SCREEN_W / 2, y: ly * Math.cos(a) - 1, z: ly * Math.sin(a) + 4};
}

function mixCam(a: Cam, b: Cam, t: number): Cam {
  return {
    pitch: lerp(a.pitch, b.pitch, t), yaw: lerp(a.yaw, b.yaw, t),
    s: Math.exp(lerp(Math.log(a.s), Math.log(b.s), t)),
    x: lerp(a.x, b.x, t), y: lerp(a.y, b.y, t), z: lerp(a.z, b.z, t),
  };
}

const PERSPECTIVE = 1900;

/** Where the close-up looks, easing between FOCUS points. Square shifts right while the phone is in. */
function focus(now: number, wide: boolean) {
  let x = FOCUS[0].x, y = FOCUS[0].y;
  for (const f of FOCUS) {
    const p = easeInOutStrong(ramp(now, f.at, f.at + 0.9));
    x = lerp(x, f.x, p);
    y = lerp(y, f.y, p);
  }
  if (!wide) x = 1160;
  // Never look past the screen's top or bottom edge.
  const half = 540 / (wide ? 2.05 : 1.55);
  y = Math.min(982 - half, Math.max(half, y));
  return {x, y};
}

function camera(now: number, wide: boolean): Cam {
  const deck = {x: 0, y: 0, z: BASE.d * 0.45};
  const lidMid = onScreen(SCREEN_W / 2, 470);
  const f = focus(now, wide);
  const close = onScreen(f.x, f.y);
  // A slow drift while close keeps the shot alive.
  const drift = Math.sin(now * 0.5) * 1.2;
  const A: Cam = {pitch: -34, yaw: -30, s: wide ? 0.43 : 0.37, ...deck};
  const B: Cam = {pitch: -16, yaw: -9, s: wide ? 0.52 : 0.44, x: lerp(deck.x, lidMid.x, 0.75) - (wide ? 120 : 140), y: lerp(deck.y, lidMid.y, 0.75) + (wide ? 135 : 0), z: lerp(deck.z, lidMid.z, 0.75)};
  const C: Cam = {pitch: -LID_OPEN_TILT + drift * 0.6, yaw: drift, s: wide ? 2.05 : 1.55, ...close};
  const D: Cam = {pitch: -20, yaw: 22, s: wide ? 0.5 : 0.42, x: lidMid.x, y: lidMid.y + 140, z: lidMid.z + 200};
  let c = mixCam(A, B, easeInOutStrong(ramp(now, T.orbit[0], T.orbit[1])));
  c = mixCam(c, C, easeInOutStrong(ramp(now, T.zoomIn[0], T.zoomIn[1])));
  c = mixCam(c, D, easeInOutStrong(ramp(now, T.pullBack[0], T.pullBack[1])));
  c.yaw += 6 * easeOutCubic(ramp(now, T.pullBack[1], T.endCard[1]));
  return c;
}

const Caption: React.FC<{now: number; wide: boolean}> = ({now, wide}) => {
  const c = CAPTIONS.find((x) => now >= x.from && now <= x.to + 0.3);
  if (!c) return null;
  const inP = easeOutStrong(ramp(now, c.from, c.from + 0.5));
  const outP = easeOutCubic(ramp(now, c.to, c.to + 0.25));
  return (
    <div style={{position: 'absolute', left: 0, right: 0, bottom: wide ? 90 : 80, display: 'flex', justifyContent: 'center', opacity: inP * (1 - outP), transform: `translateY(${(1 - inP) * 14}px)`}}>
      <div style={{fontFamily: FONT_TEXT, fontWeight: 600, fontSize: wide ? 46 : 42, color: 'white', padding: '14px 30px', borderRadius: 999,
        background: 'rgba(10,14,12,0.62)', backdropFilter: 'blur(14px)', boxShadow: '0 0 0 1px rgba(255,255,255,0.08), 0 10px 40px rgba(0,0,0,0.4)'}}>
        {c.text}
      </div>
    </div>
  );
};

const EndCard: React.FC<{now: number; wide: boolean}> = ({now, wide}) => {
  const t0 = T.endCard[0] + 0.35;
  if (now < t0) return null;
  const d = [0, 0.14, 0.26, 0.38, 0.5];
  const step = (i: number) => easeOutStrong(ramp(now, t0 + d[i], t0 + d[i] + 0.7));
  const item = (i: number, dy: number): React.CSSProperties => ({opacity: step(i), transform: `translateY(${(1 - step(i)) * dy}px)`});
  return (
    <AbsoluteFill style={{alignItems: 'center', justifyContent: 'center', flexDirection: 'column', textAlign: 'center'}}>
      <div style={{position: 'absolute', left: '50%', top: '50%', width: 1300, height: 1300, marginLeft: -650, marginTop: -800, opacity: step(0),
        background: 'radial-gradient(closest-side, rgba(61,220,132,0.22), rgba(61,220,132,0.06) 55%, rgba(0,0,0,0) 100%)'}} />
      <div style={{...item(0, 18), transform: `translateY(${(1 - step(0)) * 18}px) scale(${0.92 + 0.08 * step(0)})`}}>
        <Img src={staticFile('logo.svg')} style={{width: 180, height: 180, display: 'block', filter: 'drop-shadow(0 24px 70px rgba(61,220,132,0.35))'}} />
      </div>
      <div style={{...item(1, 14), marginTop: 30, fontFamily: FONT_TEXT, fontWeight: 700, fontSize: wide ? 84 : 72, letterSpacing: '-0.02em', color: 'white', lineHeight: 1}}>ADB Wi‑Fi Doctor</div>
      <div style={{...item(2, 12), marginTop: 18, fontFamily: FONT_TEXT, fontWeight: 500, fontSize: wide ? 32 : 30, color: 'rgba(255,255,255,0.7)'}}>Free and open source, for Android Studio and IntelliJ</div>
      <div style={{...item(3, 10), marginTop: 36, fontFamily: FONT_TEXT, fontWeight: 650, fontSize: wide ? 30 : 28, color: '#04140C', background: '#3DDC84',
        padding: '18px 38px', borderRadius: 999, boxShadow: '0 14px 50px rgba(61,220,132,0.35)'}}>Get it on JetBrains Marketplace</div>
      <div style={{...item(4, 8), marginTop: 22, fontFamily: FONT_TEXT, fontWeight: 500, fontSize: wide ? 24 : 23, color: 'rgba(255,255,255,0.55)'}}>plugins.jetbrains.com/plugin/37118</div>
    </AbsoluteFill>
  );
};

export const Film: React.FC<FilmProps> = ({layout}) => {
  const frame = useCurrentFrame();
  const {fps, width, height} = useVideoConfig();
  const now = frame / fps;
  const wide = layout === 'wide';

  const lidAngle = lerp(-90, LID_OPEN_TILT, easeInOutStrong(ramp(now, T.lidOpen[0], T.lidOpen[1])));
  const wake = easeOutCubic(ramp(now, T.screenWake[0], T.screenWake[1]));
  const cam = camera(now, wide);
  const camZ = PERSPECTIVE - (PERSPECTIVE * K) / cam.s;
  const stageIn = easeOutCubic(ramp(now, T.laptopIn[0], T.laptopIn[1]));
  const endDim = easeInOutStrong(ramp(now, T.endCard[0], T.endCard[0] + 1.1));
  const glass = 1 - easeInOutStrong(ramp(now, T.zoomIn[0], T.zoomIn[0] + 1.6)) + easeInOutStrong(ramp(now, T.pullBack[0] + 0.8, T.pullBack[1]));
  const ph = phoneIn(now);
  const phoneScale = wide ? 1.2 : 0.62;
  const phoneW = 340 * phoneScale, phoneH = 700 * phoneScale;
  const phoneX = wide ? 210 : 40;
  const phoneY = wide ? (height - phoneH) / 2 - 40 : (height - phoneH) / 2 - 60;

  return (
    <AbsoluteFill style={{background: '#000', overflow: 'hidden'}}>
      <AbsoluteFill style={{opacity: stageIn * (1 - endDim), background: 'radial-gradient(70% 70% at 50% 42%, #14201a 0%, #08100c 55%, #000 100%)'}}>
        <div style={{position: 'absolute', inset: 0, perspective: PERSPECTIVE, perspectiveOrigin: '50% 50%'}}>
          <div style={{position: 'absolute', left: width / 2, top: height / 2, width: 0, height: 0, transformStyle: 'preserve-3d',
            transform: `translateZ(${camZ}px) rotateX(${cam.pitch}deg) rotateY(${cam.yaw}deg) translate3d(${-cam.x * K}px, ${-cam.y * K}px, ${-cam.z * K}px)`}}>
            <Laptop lidAngle={lidAngle} glow={wake} glass={glass} screen={<Screen now={now} wake={wake} />} />
          </div>
        </div>
      </AbsoluteFill>
      {/* Vignette in the close-up */}
      <AbsoluteFill style={{opacity: easeOutCubic(ramp(now, T.zoomIn[0] + 1, T.zoomIn[1])) * (1 - easeOutCubic(ramp(now, T.pullBack[0], T.pullBack[0] + 1))),
        background: 'radial-gradient(120% 90% at 60% 45%, rgba(0,0,0,0) 55%, rgba(0,0,0,0.55) 100%)'}} />
      {ph > 0.001 && (
        <div style={{position: 'absolute', left: phoneX, top: phoneY, width: phoneW, height: phoneH, perspective: 1600,
          transform: `translateX(${(1 - ph) * -(phoneX + phoneW + 60)}px)`}}>
          <div style={{transform: `rotateY(${(1 - Math.min(1, ph)) * 25 + 8}deg) rotateZ(${(1 - Math.min(1, ph)) * -6}deg)`, transformOrigin: '50% 50%'}}>
            <Phone now={now} scale={phoneScale} />
          </div>
        </div>
      )}
      <Caption now={now} wide={wide} />
      <EndCard now={now} wide={wide} />
      <Audio src={staticFile('audio.wav')} />
    </AbsoluteFill>
  );
};
