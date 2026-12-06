import React from 'react';
import {T} from '../timeline';
import {C, FONT_MONO, FONT_TEXT} from '../ui/tokens';
import {easeOutStrong, ramp, springAt} from '../ui/spring';

/** A generic Android phone (no brand marks) showing the Wireless debugging pairing screen, drawn flat. */

const txt = (size: number, color: string, weight = 400, extra: React.CSSProperties = {}): React.CSSProperties => ({
  fontFamily: FONT_TEXT, fontSize: size, fontWeight: weight, color, lineHeight: 1.3, ...extra,
});

export const Phone: React.FC<{now: number; scale: number}> = ({now, scale}) => {
  const W = 340, H = 700;
  const connected = now >= T.connected;
  const swap = easeOutStrong(ramp(now, T.connected, T.connected + 0.45));
  // The code fades a little once it has been typed in, so the eye moves to the panel.
  const typed = easeOutStrong(ramp(now, T.typeStart + 6 * T.typeStep, T.typeStart + 6 * T.typeStep + 0.4));
  return (
    <div style={{width: W, height: H, transform: `scale(${scale})`, transformOrigin: '0 0', borderRadius: 52, padding: 10, boxSizing: 'border-box',
      background: 'linear-gradient(145deg, #3a3d44, #1a1c20)', boxShadow: '0 40px 120px rgba(0,0,0,0.75), 0 0 0 1.5px rgba(61,220,132,0.35), 0 0 80px rgba(61,220,132,0.18), inset 0 0 0 1.5px rgba(255,255,255,0.14)'}}>
      <div style={{position: 'relative', width: '100%', height: '100%', borderRadius: 42, overflow: 'hidden', background: '#111318'}}>
        {/* status bar + camera dot */}
        <div style={{position: 'absolute', top: 14, left: 0, right: 0, display: 'flex', justifyContent: 'center'}}>
          <div style={{width: 12, height: 12, borderRadius: 6, background: '#000', boxShadow: 'inset 0 0 0 2px #22252b'}} />
        </div>
        <div style={{...txt(13, '#E2E2E9', 500), position: 'absolute', top: 12, left: 28}}>9:41</div>
        {/* Wireless debugging page */}
        <div style={{position: 'absolute', top: 52, left: 22, right: 22}}>
          <div style={txt(13, '#A9C7FF', 500)}>← Developer options</div>
          <div style={{...txt(27, '#E2E2E9', 400), marginTop: 16}}>Wireless debugging</div>
          <div style={{marginTop: 18, borderRadius: 26, background: '#A9C7FF', padding: '14px 20px', display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
            <span style={txt(16, '#0A305F', 600)}>Use wireless debugging</span>
            <div style={{width: 46, height: 26, borderRadius: 13, background: '#0A305F', position: 'relative'}}>
              <div style={{position: 'absolute', right: 3, top: 3, width: 20, height: 20, borderRadius: 10, background: '#A9C7FF'}} />
            </div>
          </div>
          <div style={{...txt(13, '#A9C7FF', 600), marginTop: 22}}>Paired devices</div>
          <div style={{marginTop: 10, display: 'flex', gap: 12, alignItems: 'center', opacity: connected ? 1 : 0.35}}>
            <div style={{width: 36, height: 36, borderRadius: 18, background: '#2B3040', display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
              <div style={{width: 16, height: 11, borderRadius: 2, boxShadow: 'inset 0 0 0 2px #C4C6D0'}} />
            </div>
            <div>
              <div style={txt(15, '#E2E2E9', 500)}>{connected ? 'my-laptop' : 'No paired devices'}</div>
              {connected && <div style={{...txt(13, C.brand, 500), opacity: swap}}>Connected</div>}
            </div>
          </div>
        </div>
        {/* Pairing dialog */}
        {now < T.connected + 0.5 && (
          <div style={{position: 'absolute', inset: 0, background: `rgba(0,0,0,${0.55 * (1 - swap)})`}}>
            <div style={{position: 'absolute', left: 20, right: 20, top: 190, borderRadius: 28, background: '#272A31', padding: '24px 24px 20px',
              opacity: 1 - swap, transform: `scale(${1 - 0.06 * swap})`}}>
              <div style={txt(21, '#E2E2E9', 400)}>Pair with device</div>
              <div style={{...txt(13, '#C4C6D0'), marginTop: 18}}>Wi‑Fi pairing code</div>
              <div style={{fontFamily: FONT_MONO, fontSize: 44, fontWeight: 600, color: '#E2E2E9', letterSpacing: 4, marginTop: 4, opacity: 1 - 0.45 * typed}}>482 913</div>
              <div style={{...txt(13, '#C4C6D0'), marginTop: 16}}>IP address &amp; Port</div>
              <div style={{...txt(16, '#E2E2E9'), marginTop: 2}}>192.168.0.23:37011</div>
              <div style={{...txt(15, '#A9C7FF', 600), textAlign: 'right', marginTop: 20}}>Cancel</div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};

/** Slide-in progress for the phone, springing in from off-frame and leaving the same way. */
export const phoneIn = (now: number) => {
  const a = springAt({response: 0.55, dampingRatio: 0.78}, now - T.phoneIn);
  const b = springAt({response: 0.5, dampingRatio: 1}, now - T.phoneOut);
  return Math.max(0, Math.min(1.08, a) - b);
};
