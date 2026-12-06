import React from 'react';
import {SCREEN_H, SCREEN_W} from '../ui/tokens';

/** Pixels per point. The screen is laid out in points and zoomed by K so the close-up stays sharp. */
export const K = 2.5;

// A generic laptop, in points. No logo, no marks.
export const BEZEL = {side: 12, top: 12, chin: 20};
export const LID = {w: SCREEN_W + 2 * BEZEL.side, h: SCREEN_H + BEZEL.top + BEZEL.chin, t: 6, r: 20};
export const BASE = {w: LID.w + 16, d: LID.h + 30, t: 15};
/** How far the open lid leans back from vertical. */
export const LID_OPEN_TILT = 13;

const px = (pt: number) => pt * K;

const ALU_TOP = 'linear-gradient(180deg, #d9dbe0 0%, #c9ccd2 40%, #b9bcc3 100%)';

const face = (w: number, h: number, extra: React.CSSProperties): React.CSSProperties => ({
  position: 'absolute',
  width: px(w),
  height: px(h),
  backfaceVisibility: 'hidden',
  ...extra,
});

/** The keyboard deck: keys in a well, a large trackpad, all drawn flat on the top face. */
const Deck: React.FC<{glow: number}> = ({glow}) => {
  const rows = [14, 14, 14, 13, 12, 10];
  const kw = 1160;
  return (
    <div style={{position: 'absolute', inset: 0, borderRadius: `0 0 ${px(22)}px ${px(22)}px`, background: ALU_TOP, overflow: 'hidden'}}>
      {/* Keyboard well */}
      <div
        style={{
          position: 'absolute', left: px((BASE.w - kw) / 2 - 10), top: px(70), width: px(kw + 20), height: px(470), borderRadius: px(10),
          background: '#2a2c31', boxShadow: `inset 0 ${px(1)}px ${px(3)}px rgba(0,0,0,0.5)`, padding: px(10), boxSizing: 'border-box',
          display: 'flex', flexDirection: 'column', gap: px(8),
        }}
      >
        {rows.map((n, r) => (
          <div key={r} style={{display: 'flex', gap: px(8), height: r === 0 ? px(38) : px(64), justifyContent: 'space-between'}}>
            {Array.from({length: n}).map((_, i) => {
              const wide = (r === 5 && i === 4) ? 5.2 : (i === 0 || i === n - 1) && r > 0 && r < 5 ? 1.5 : 1;
              return <div key={i} style={{flex: wide, borderRadius: px(6), background: 'linear-gradient(180deg, #17181b, #101113)', boxShadow: `0 ${px(0.5)}px 0 rgba(255,255,255,0.06) inset`}} />;
            })}
          </div>
        ))}
      </div>
      {/* Speaker grilles either side */}
      {[0, 1].map((s) => (
        <div key={s} style={{position: 'absolute', top: px(80), left: s === 0 ? px(28) : undefined, right: s === 1 ? px(28) : undefined, width: px(150), height: px(450), opacity: 0.55,
          backgroundImage: `radial-gradient(circle, rgba(40,42,48,0.55) ${px(1.1)}px, transparent ${px(1.4)}px)`, backgroundSize: `${px(7)}px ${px(7)}px`}} />
      ))}
      {/* Trackpad */}
      <div style={{position: 'absolute', left: px(BASE.w / 2 - 330), top: px(580), width: px(660), height: px(420), borderRadius: px(16),
        background: 'linear-gradient(180deg, #c6c9cf, #bdc0c6)', boxShadow: `inset 0 0 0 ${px(1)}px rgba(0,0,0,0.08)`}} />
      {/* Light from the screen falling on the keys */}
      <div style={{position: 'absolute', inset: 0, opacity: glow, background: 'radial-gradient(60% 40% at 50% 0%, rgba(61,220,132,0.22), rgba(60,120,255,0.10) 50%, rgba(0,0,0,0) 80%)'}} />
    </div>
  );
};

export const Laptop: React.FC<{lidAngle: number; screen: React.ReactNode; glow: number; glass: number}> = ({lidAngle, screen, glow, glass}) => {
  // lidAngle: -90 closed (lying on the deck), +LID_OPEN_TILT fully open.
  const open = (lidAngle + 90) / (90 + LID_OPEN_TILT);
  // Fake lighting: the shell catches a key light from above as it rises.
  const shellLight = 0.75 + 0.25 * Math.cos(((lidAngle + 20) * Math.PI) / 180);
  return (
    <div style={{position: 'absolute', left: 0, top: 0, transformStyle: 'preserve-3d'}}>
      {/* Contact shadow on the floor */}
      <div
        style={{
          position: 'absolute', left: px(-BASE.w * 0.62), top: 0, width: px(BASE.w * 1.24), height: px(BASE.d * 1.3),
          transformOrigin: '50% 0', transform: `translate3d(0, ${px(BASE.t + 1)}px, ${px(-BASE.d * 0.15)}px) rotateX(90deg)`,
          background: 'radial-gradient(closest-side, rgba(0,0,0,0.85), rgba(0,0,0,0.5) 60%, rgba(0,0,0,0) 100%)',
        }}
      />
      {/* Deck (top face) */}
      <div style={face(BASE.w, BASE.d, {left: px(-BASE.w / 2), top: 0, transformOrigin: '50% 0', transform: 'rotateX(90deg)'})}>
        <Deck glow={glow * open} />
      </div>
      {/* Front edge */}
      <div style={face(BASE.w - 30, BASE.t, {left: px(-(BASE.w - 30) / 2), top: 0, transform: `translateZ(${px(BASE.d)}px)`,
        backfaceVisibility: 'visible', background: 'linear-gradient(180deg, #e9ebee 0%, #a9adb4 30%, #868a92 100%)', borderRadius: `0 0 ${px(8)}px ${px(8)}px`})}>
        <div style={{position: 'absolute', left: '50%', top: 0, width: px(110), height: px(5), marginLeft: px(-55), borderRadius: `0 0 ${px(6)}px ${px(6)}px`, background: 'rgba(60,62,68,0.65)'}} />
      </div>
      {/* Sides */}
      {[-1, 1].map((s) => (
        <div key={s} style={face(BASE.d, BASE.t, {left: px(-BASE.d / 2), top: 0,
          transform: `translateX(${px((s * BASE.w) / 2)}px) translateZ(${px(BASE.d / 2)}px) rotateY(${s * 90}deg)`,
          backfaceVisibility: 'visible', background: 'linear-gradient(180deg, #d8dade, #8d9198)'})} />
      ))}
      {/* Back edge */}
      <div style={face(BASE.w, BASE.t, {left: px(-BASE.w / 2), top: 0, transform: 'rotateY(180deg)', background: '#6d7178'})} />

      {/* Lid, hinged along the back edge of the deck */}
      <div style={{position: 'absolute', left: 0, top: 0, transformStyle: 'preserve-3d', transform: `translate3d(0, ${px(-1)}px, ${px(4)}px) rotateX(${lidAngle}deg)`}}>
        {/* Inner face: aluminium rim, black glass, the display */}
        <div style={face(LID.w, LID.h, {left: px(-LID.w / 2), top: px(-LID.h), borderRadius: px(LID.r), background: 'linear-gradient(180deg, #8f939a, #6f737a)', overflow: 'hidden'})}>
          <div style={{position: 'absolute', inset: px(1.6), borderRadius: px(LID.r - 2), background: '#050506', overflow: 'hidden'}}>
            <div style={{position: 'absolute', left: BEZEL.side - 1.6, top: BEZEL.top - 1.6, width: SCREEN_W, height: SCREEN_H, zoom: K, borderRadius: '10px 10px 0 0', overflow: 'hidden'}}>
              {screen}
            </div>
            {/* A whisper of reflection across the glass */}
            <div style={{position: 'absolute', inset: 0, opacity: glass, background: 'linear-gradient(115deg, rgba(255,255,255,0) 35%, rgba(255,255,255,0.035) 48%, rgba(255,255,255,0) 62%)'}} />
          </div>
        </div>
        {/* Outer shell */}
        <div style={face(LID.w, LID.h, {left: px(-LID.w / 2), top: px(-LID.h), borderRadius: px(LID.r),
          transform: `translateZ(${px(-LID.t)}px) rotateY(180deg)`,
          background: `linear-gradient(160deg, rgb(${Math.round(226 * shellLight)},${Math.round(228 * shellLight)},${Math.round(233 * shellLight)}) 0%, rgb(${Math.round(190 * shellLight)},${Math.round(193 * shellLight)},${Math.round(200 * shellLight)}) 55%, rgb(${Math.round(150 * shellLight)},${Math.round(153 * shellLight)},${Math.round(160 * shellLight)}) 100%)`,
          boxShadow: `inset 0 0 0 ${px(1.2)}px rgba(255,255,255,0.35)`})}>
          <div style={{position: 'absolute', inset: 0, borderRadius: px(LID.r), background: `linear-gradient(115deg, rgba(255,255,255,0) ${20 + 30 * shellLight}%, rgba(255,255,255,0.22) ${32 + 30 * shellLight}%, rgba(255,255,255,0) ${46 + 30 * shellLight}%)`}} />
        </div>
        {/* Top edge of the lid */}
        <div style={face(LID.w - 2 * LID.r, LID.t, {left: px(-(LID.w - 2 * LID.r) / 2), top: px(-LID.h), transformOrigin: '50% 0',
          transform: `rotateX(-90deg)`, backfaceVisibility: 'visible', background: 'linear-gradient(180deg, #e4e6ea, #9a9ea5)'})} />
      </div>
    </div>
  );
};
