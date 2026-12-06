import React from 'react';
import {CHECKS, T, checkAt} from '../timeline';
import {C, FONT_MONO, FONT_TEXT} from './tokens';
import {easeOutCubic, easeOutStrong, ramp, springAt} from './spring';

/** The ADB Wi-Fi Doctor tool window, redrawn from the plugin's own layout. Everything is driven by `now`. */

export const PANEL = {x: 1056, top: 40, w: 420, pad: 20};
const CARD_NY = 108;
const CARD_PAIR = 262;
const GROW = {response: 0.42, dampingRatio: 0.86};

const grow = (now: number, at: number, until = Infinity) =>
  Math.min(1, springAt(GROW, now - at)) * (now < until ? 1 : 1 - easeOutStrong(ramp(now, until, until + 0.45)));

/** Progress of each part that opens or closes, shared by the panel and the pointer. */
export function panelState(now: number) {
  const needsYou = grow(now, T.needsYou, T.connected + 0.15);
  const pair = grow(now, T.pairOpen, T.connected);
  const device = easeOutStrong(ramp(now, T.connected + 0.25, T.connected + 0.85));
  return {needsYou, pair, device};
}

/** Y of each section (panel coordinates), for the camera and the pointer. */
export function panelLayout(now: number) {
  const s = panelState(now);
  const buttons = 132;
  let y = buttons + 32 + 18;
  const needsYou = y;
  y += (CARD_NY + 12) * s.needsYou;
  const pair = y;
  y += (CARD_PAIR + 12) * s.pair;
  const devices = y;
  y += 30 + 30 + 26 * s.device;
  const checks = y + 14;
  return {buttons, needsYou, pair, devices, checks, s};
}

/** Screen-point targets the pointer moves to. */
export function targets(now: number) {
  const L = panelLayout(now);
  const at = (x: number, y: number) => ({x: PANEL.x + x, y: PANEL.top + y});
  return {
    run: at(PANEL.pad + 56, L.buttons + 17),
    pairRow: at(PANEL.w - PANEL.pad - 44, L.needsYou + 62),
    code: at(PANEL.pad + 168, L.pair + 152),
    pairBtn: at(PANEL.pad + 46, L.pair + 216),
  };
}

const txt = (size: number, color: string, weight = 400, extra: React.CSSProperties = {}): React.CSSProperties => ({
  fontFamily: FONT_TEXT, fontSize: size, fontWeight: weight, color, lineHeight: 1.35, letterSpacing: 0, ...extra,
});

export const Spinner: React.FC<{now: number; size?: number; color?: string}> = ({now, size = 14, color = C.muted}) => (
  <svg width={size} height={size} viewBox="0 0 20 20" style={{display: 'block', transform: `rotate(${now * 540}deg)`}}>
    <circle cx="10" cy="10" r="7.5" stroke={color} strokeOpacity={0.25} strokeWidth="2.4" fill="none" />
    <path d="M10 2.5a7.5 7.5 0 0 1 7.5 7.5" stroke={color} strokeWidth="2.4" fill="none" strokeLinecap="round" />
  </svg>
);

export const Icon: React.FC<{kind: 'ok' | 'warn' | 'fail' | 'skip'; size?: number}> = ({kind, size = 16}) => {
  if (kind === 'ok')
    return (
      <svg width={size} height={size} viewBox="0 0 20 20" style={{display: 'block'}}>
        <path d="M4 10.5l4 4 8-9" stroke={C.green} strokeWidth="2.4" fill="none" strokeLinecap="round" strokeLinejoin="round" />
      </svg>
    );
  if (kind === 'skip')
    return (
      <svg width={size} height={size} viewBox="0 0 20 20" style={{display: 'block'}}>
        <circle cx="10" cy="10" r="7" stroke={C.faint} strokeWidth="1.8" fill="none" />
        <path d="M5.2 14.8l9.6-9.6" stroke={C.faint} strokeWidth="1.8" />
      </svg>
    );
  const color = kind === 'fail' ? C.red : C.amber;
  return (
    <svg width={size} height={size} viewBox="0 0 20 20" style={{display: 'block'}}>
      <circle cx="10" cy="10" r="8.5" fill={color} />
      <path d="M10 5.6v5.4" stroke="#1E1F22" strokeWidth="2.4" strokeLinecap="round" />
      <circle cx="10" cy="14.2" r="1.4" fill="#1E1F22" />
    </svg>
  );
};

const Button: React.FC<{label: React.ReactNode; primary?: boolean; w: number; press?: number}> = ({label, primary, w, press = 0}) => (
  <div
    style={{
      width: w, height: 32, borderRadius: 6, boxSizing: 'border-box', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: 8,
      background: primary ? C.blue : 'transparent', boxShadow: primary ? 'none' : `inset 0 0 0 1px ${C.border}`,
      transform: `scale(${1 - 0.05 * press})`, filter: `brightness(${1 - 0.12 * press})`,
      ...txt(13, primary ? '#fff' : C.text, 500),
    }}
  >
    {label}
  </div>
);

const press = (now: number, at: number) => Math.max(0, 1 - Math.abs(now - at) / 0.1);

const SectionHead: React.FC<{title: string; link?: string}> = ({title, link}) => (
  <div style={{display: 'flex', alignItems: 'center', gap: 10, height: 26}}>
    <span style={txt(13, C.text, 500)}>{title}</span>
    <div style={{flex: 1, height: 1, background: C.line}} />
    {link && <span style={txt(13, C.link)}>{link}</span>}
  </div>
);

/** Fades and slides new content in from a given time. */
const enter = (now: number, at: number, dy = 6): React.CSSProperties => {
  const p = easeOutStrong(ramp(now, at, at + 0.4));
  return {opacity: p, transform: `translateY(${(1 - p) * dy}px)`};
};

const Status: React.FC<{now: number}> = ({now}) => {
  let icon: React.ReactNode = <div style={{width: 10, height: 10, borderRadius: 5, background: C.faint, margin: 4}} />;
  let title = 'Ready';
  let sub = 'Run the doctor to find out why the phone won’t connect.';
  let changed = 0;
  if (now >= T.runClick + 0.05) {
    icon = <Spinner now={now} size={18} />;
    title = 'Checking…';
    sub = `Running check ${Math.min(10, Math.floor((now - T.checkStart) / T.checkStep) + 1)} of 10`;
    changed = T.runClick + 0.05;
  }
  if (now >= T.doctorDone) {
    icon = <Icon kind="fail" size={18} />;
    title = 'Not connected';
    sub = 'Pair this computer with the phone again.';
    changed = T.doctorDone;
  }
  if (now >= T.connected) {
    icon = <Icon kind="ok" size={20} />;
    title = 'Connected';
    sub = 'Connected over Wi‑Fi: Pixel 8 Pro. It’s in the device picker.';
    changed = T.connected;
  }
  const pop = changed ? springAt({response: 0.38, dampingRatio: 0.55}, now - changed) : 1;
  const glow = now >= T.connected ? Math.max(0, 1 - (now - T.connected) / 1.4) : 0;
  return (
    <div style={{position: 'absolute', left: PANEL.pad, top: 50, right: PANEL.pad}}>
      <div style={{display: 'flex', alignItems: 'center', gap: 10, transform: `scale(${0.92 + 0.08 * pop})`, transformOrigin: '0 50%'}}>
        <div style={{width: 22, display: 'flex', justifyContent: 'center', position: 'relative'}}>
          {glow > 0 && <div style={{position: 'absolute', left: 11 - 30, top: 11 - 30, width: 60, height: 60, borderRadius: 30,
            transform: `scale(${0.4 + 1.2 * (1 - glow)})`, boxShadow: `0 0 0 2px rgba(95,184,101,${glow * 0.8})`}} />}
          {icon}
        </div>
        <span style={txt(21, C.text, 650)}>{title}</span>
      </div>
      <div style={{...txt(13, C.muted), marginTop: 6, opacity: 0.4 + 0.6 * pop}}>{sub}</div>
    </div>
  );
};

const CheckRow: React.FC<{now: number; i: number}> = ({now, i}) => {
  const c = CHECKS[i];
  const at = checkAt(i);
  if (now < at) return <div style={{height: c.result === 'skip' ? 28 : 44}} />;
  const settled = now >= at + T.checkStep * 0.8;
  const after = now >= T.connected + 0.1 + (i === 5 ? 0.15 : 0);
  let kind: 'ok' | 'warn' | 'fail' | 'skip' = c.result;
  let detail = c.result === 'fail' ? c.bad! : c.ok;
  if (after && (c.result === 'fail' || c.result === 'warn')) {
    kind = 'ok';
    detail = c.result === 'warn' ? c.fixed! : c.ok;
  }
  const flip = after && c.result !== 'ok' && c.result !== 'skip' ? springAt({response: 0.36, dampingRatio: 0.6}, now - (T.connected + 0.1 + (i === 5 ? 0.15 : 0))) : 1;
  const iconEl = settled ? <div style={{transform: `scale(${flip})`}}><Icon kind={kind} /></div> : <Spinner now={now} size={15} />;
  const skip = c.result === 'skip';
  return (
    <div style={{...enter(now, at), display: 'flex', gap: 10, height: skip ? 28 : 44, alignItems: skip ? 'center' : 'flex-start'}}>
      <div style={{width: 18, paddingTop: skip ? 0 : 2, display: 'flex', justifyContent: 'center'}}>{iconEl}</div>
      {skip ? (
        <div style={{display: 'flex', gap: 8, alignItems: 'baseline'}}>
          <span style={txt(13.5, C.faint, 600)}>{c.title}</span>
          {settled && <span style={txt(12.5, C.faint)}>{detail}</span>}
        </div>
      ) : (
        <div>
          <div style={txt(13.5, C.text, 600)}>{c.title}</div>
          <div style={{...txt(12.5, kind === 'fail' ? '#E9939B' : C.muted), opacity: settled ? 1 : 0}}>{detail}</div>
        </div>
      )}
    </div>
  );
};

export const Panel: React.FC<{now: number}> = ({now}) => {
  const L = panelLayout(now);
  const {s} = L;
  const dots = Math.max(0, Math.min(6, Math.floor((now - T.typeStart) / T.typeStep) + 1));
  const pairing = now >= T.pairBtnClick + 0.05 && now < T.connected;
  const caret = now >= T.codeClick && now < T.pairBtnClick && Math.floor(now * 2.2) % 2 === 0;
  return (
    <div style={{position: 'absolute', left: 0, top: 0, width: PANEL.w, height: '100%', background: C.panel, overflow: 'hidden'}}>
      {/* Header */}
      <div style={{position: 'absolute', left: PANEL.pad, right: PANEL.pad - 4, top: 0, height: 40, display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
        <span style={txt(13, C.text, 650)}>ADB Wi‑Fi Doctor</span>
        <span style={txt(15, C.muted, 600, {letterSpacing: 2})}>⋮ —</span>
      </div>
      <Status now={now} />
      {/* Buttons */}
      <div style={{position: 'absolute', left: PANEL.pad, top: L.buttons, display: 'flex', gap: 10}}>
        <Button primary w={112} label="Run Doctor" press={press(now, T.runClick)} />
        <Button w={104} label="Check Only" />
        <Button w={32} label="⋮" />
      </div>
      {/* Needs you */}
      {s.needsYou > 0.001 && (
        <div style={{position: 'absolute', left: PANEL.pad, right: PANEL.pad, top: L.needsYou, height: CARD_NY * s.needsYou, overflow: 'hidden'}}>
          <div style={{height: CARD_NY, boxSizing: 'border-box', borderRadius: 8, boxShadow: `inset 0 0 0 1px ${C.border}`, padding: '12px 14px', opacity: Math.min(1, s.needsYou * 1.4)}}>
            <div style={txt(13.5, C.text, 650)}>Needs you</div>
            <div style={{display: 'flex', gap: 12, alignItems: 'center', marginTop: 8}}>
              <div style={{...txt(13, C.text), flex: 1}}>The phone no longer trusts this computer. Pair again with the code on the phone.</div>
              <Button w={74} label="Pair…" press={press(now, T.pairClick)} />
            </div>
          </div>
        </div>
      )}
      {/* Pair form */}
      {s.pair > 0.001 && (
        <div style={{position: 'absolute', left: PANEL.pad, right: PANEL.pad, top: L.pair, height: CARD_PAIR * s.pair, overflow: 'hidden'}}>
          <div style={{height: CARD_PAIR, boxSizing: 'border-box', borderRadius: 8, boxShadow: `inset 0 0 0 1px ${C.border}`, padding: '12px 14px', opacity: Math.min(1, s.pair * 1.4)}}>
            <div style={txt(13.5, C.text, 650)}>Pair this computer with the phone</div>
            <div style={{...txt(12.5, C.muted), marginTop: 6}}>On the phone: Developer options › Wireless debugging › Pair device with pairing code.</div>
            {[
              ['IP address & port', <span style={{fontFamily: FONT_MONO, fontSize: 13, color: C.text}}>192.168.0.23:37011</span>, 0, 196],
              ['6‑digit code', (
                <span style={{display: 'flex', alignItems: 'center', gap: 5}}>
                  {Array.from({length: dots}).map((_, k) => (
                    <span key={k} style={{width: 8, height: 8, borderRadius: 4, background: C.text, transform: `scale(${easeOutStrong(ramp(now, T.typeStart + k * T.typeStep, T.typeStart + k * T.typeStep + 0.15))})`}} />
                  ))}
                  {caret && <span style={{width: 1.5, height: 15, background: C.text}} />}
                </span>
              ), 1, 110],
            ].map(([label, value, idx, w]) => {
              const focused = idx === 1 && now >= T.codeClick && now < T.pairBtnClick;
              return (
                <div key={idx as number} style={{display: 'flex', alignItems: 'center', gap: 12, marginTop: idx === 0 ? 14 : 10}}>
                  <span style={{...txt(13, C.text), width: 120}}>{label as string}</span>
                  <div style={{width: w as number, height: 30, borderRadius: 5, boxSizing: 'border-box', padding: '0 10px', display: 'flex', alignItems: 'center',
                    background: '#1E1F22', boxShadow: focused ? `inset 0 0 0 2px ${C.blue}` : `inset 0 0 0 1px ${C.border}`}}>
                    {value as React.ReactNode}
                  </div>
                </div>
              );
            })}
            <div style={{display: 'flex', gap: 10, marginTop: 18}}>
              <Button primary w={92} press={press(now, T.pairBtnClick)} label={pairing ? <><Spinner now={now} size={13} color="#fff" />Pairing</> : 'Pair'} />
              <Button w={80} label="Cancel" />
            </div>
          </div>
        </div>
      )}
      {/* Devices */}
      <div style={{position: 'absolute', left: PANEL.pad, right: PANEL.pad, top: L.devices}}>
        <SectionHead title="Devices" link="Connect by IP…" />
        <div style={{position: 'relative', height: 30 + 26 * s.device}}>
          <div style={{...txt(12.5, C.faint), position: 'absolute', top: 8, opacity: 1 - s.device}}>No devices yet</div>
          {s.device > 0 && (
            <div style={{position: 'absolute', top: 6, left: 0, right: 0, display: 'flex', gap: 10, opacity: s.device, transform: `translateY(${(1 - s.device) * 8}px)`}}>
              <svg width={18} height={18} viewBox="0 0 24 24" style={{marginTop: 2}}>
                <path d="M12 19.5l2.4-2.9a3.7 3.7 0 0 0-4.8 0z" fill={C.text} />
                <path d="M6.2 12.6a8.6 8.6 0 0 1 11.6 0M2.8 8.8a13.6 13.6 0 0 1 18.4 0" stroke={C.text} strokeWidth="2" fill="none" strokeLinecap="round" />
              </svg>
              <div style={{flex: 1}}>
                <div style={txt(13.5, C.text, 650)}>Pixel 8 Pro</div>
                <div style={txt(12.5, C.greenText)}>Connected · Wi‑Fi · 192.168.0.23:41235</div>
              </div>
              <span style={txt(13, C.link)}>Disconnect</span>
            </div>
          )}
        </div>
      </div>
      {/* Checks */}
      <div style={{position: 'absolute', left: PANEL.pad, right: PANEL.pad, top: L.checks}}>
        <div style={enter(now, T.checkStart - 0.2, 4)}>
          <SectionHead title="Checks" link={now >= T.doctorDone ? 'Copy report' : undefined} />
        </div>
        <div style={{marginTop: 8}}>
          {CHECKS.map((_, i) => <CheckRow key={i} now={now} i={i} />)}
        </div>
      </div>
      {/* The panel's left border */}
      <div style={{position: 'absolute', left: 0, top: 0, bottom: 0, width: 1, background: '#3C3F44', opacity: easeOutCubic(1)}} />
    </div>
  );
};
