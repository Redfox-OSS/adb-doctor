import React from 'react';
import {Img, staticFile} from 'remotion';
import {Panel, PANEL, targets} from '../ui/Panel';
import {C, FONT_MONO, FONT_TEXT, SCREEN_H, SCREEN_W} from '../ui/tokens';
import {easeInOutStrong, easeOutCubic, easeOutStrong, lerp, ramp, springAt} from '../ui/spring';
import {T} from '../timeline';

/** A generic dark IDE (no product marks) with the doctor's tool window docked on the right. */

const TITLE_H = 40;
const STRIP_W = 40;
const TREE_W = 250;
const RSTRIP_W = 36;
const STATUS_H = 26;

const txt = (size: number, color: string, weight = 400, extra: React.CSSProperties = {}): React.CSSProperties => ({
  fontFamily: FONT_TEXT, fontSize: size, fontWeight: weight, color, lineHeight: 1.3, whiteSpace: 'nowrap', ...extra,
});

const CODE: [string, string][][] = [
  [['kw', 'package '], ['tx', 'com.example.app']],
  [],
  [['kw', 'import '], ['tx', 'android.os.Bundle']],
  [['kw', 'import '], ['tx', 'androidx.activity.ComponentActivity']],
  [['kw', 'import '], ['tx', 'androidx.activity.compose.setContent']],
  [],
  [['kw', 'class '], ['ty', 'MainActivity'], ['tx', ' : '], ['ty', 'ComponentActivity'], ['tx', '() {']],
  [['tx', '    '], ['kw', 'override fun '], ['fn', 'onCreate'], ['tx', '(savedInstanceState: '], ['ty', 'Bundle'], ['tx', '?) {']],
  [['tx', '        '], ['kw', 'super'], ['tx', '.onCreate(savedInstanceState)']],
  [['tx', '        '], ['fn', 'setContent'], ['tx', ' {']],
  [['tx', '            '], ['ty', 'AppTheme'], ['tx', ' {']],
  [['tx', '                '], ['fn', 'HomeScreen'], ['tx', '(onRefresh = viewModel::refresh)']],
  [['tx', '            }']],
  [['tx', '        }']],
  [['tx', '    }']],
  [['tx', '}']],
  [],
  [['an', '@Composable']],
  [['kw', 'fun '], ['fn', 'HomeScreen'], ['tx', '(onRefresh: () -> '], ['ty', 'Unit'], ['tx', ') {']],
  [['tx', '    '], ['kw', 'val '], ['tx', 'state '], ['kw', 'by '], ['tx', 'viewModel.state.'], ['fn', 'collectAsState'], ['tx', '()']],
  [['tx', '    '], ['ty', 'Column'], ['tx', '(modifier = '], ['ty', 'Modifier'], ['tx', '.'], ['fn', 'fillMaxSize'], ['tx', '()) {']],
  [['tx', '        '], ['ty', 'Text'], ['tx', '('], ['st', '"Hello from my phone"'], ['tx', ')']],
  [['tx', '        '], ['ty', 'Button'], ['tx', '(onClick = onRefresh) { '], ['ty', 'Text'], ['tx', '('], ['st', '"Refresh"'], ['tx', ') }']],
  [['tx', '    }']],
  [['tx', '}']],
];
const TOK: Record<string, string> = {kw: '#CF8E6D', tx: '#BCBEC4', ty: '#BCBEC4', fn: '#56A8F5', st: '#6AAB73', an: '#B3AE60'};

const Editor: React.FC = () => (
  <div style={{position: 'absolute', left: STRIP_W + TREE_W, top: TITLE_H, right: RSTRIP_W, bottom: STATUS_H, background: C.editor}}>
    <div style={{height: 36, display: 'flex', alignItems: 'flex-end', paddingLeft: 12, borderBottom: `1px solid ${C.line}`}}>
      <div style={{...txt(13, C.text), padding: '0 14px 9px', borderBottom: `2px solid ${C.blue}`}}>MainActivity.kt</div>
      <div style={{...txt(13, C.muted), padding: '0 14px 9px'}}>build.gradle.kts</div>
    </div>
    <div style={{padding: '14px 0 0 0'}}>
      {CODE.map((line, i) => (
        <div key={i} style={{display: 'flex', height: 22, alignItems: 'center'}}>
          <span style={{width: 52, textAlign: 'right', paddingRight: 20, fontFamily: FONT_MONO, fontSize: 13, color: '#4B5059'}}>{i + 1}</span>
          <span style={{fontFamily: FONT_MONO, fontSize: 13.5, whiteSpace: 'pre'}}>
            {line.map(([k, s], j) => <span key={j} style={{color: TOK[k]}}>{s}</span>)}
          </span>
        </div>
      ))}
    </div>
  </div>
);

const Tree: React.FC = () => {
  const rows: [number, string, boolean?][] = [
    [0, 'my-app'], [1, 'app'], [2, 'src/main'], [3, 'java'], [4, 'MainActivity.kt', true], [4, 'HomeViewModel.kt'], [3, 'res'],
    [2, 'build.gradle.kts'], [1, 'gradle'], [1, 'settings.gradle.kts'],
  ];
  return (
    <div style={{position: 'absolute', left: STRIP_W, top: TITLE_H, width: TREE_W, bottom: STATUS_H, background: C.bg, borderRight: `1px solid ${C.line}`}}>
      <div style={{...txt(13, C.text, 600), padding: '10px 14px'}}>Project</div>
      {rows.map(([d, name, sel], i) => (
        <div key={i} style={{height: 26, display: 'flex', alignItems: 'center', paddingLeft: 14 + d * 16, background: sel ? '#2E436E' : 'transparent'}}>
          <div style={{width: 12, height: 10, borderRadius: 2, marginRight: 8, background: name.includes('.') ? '#7A7E85' : '#A8ADB5', opacity: 0.7}} />
          <span style={txt(13, C.text)}>{name}</span>
        </div>
      ))}
    </div>
  );
};

const TitleBar: React.FC<{now: number}> = ({now}) => {
  const connected = now >= T.connected + 0.3;
  const flip = easeOutStrong(ramp(now, T.connected + 0.3, T.connected + 0.7));
  return (
    <div style={{position: 'absolute', left: 0, top: 0, width: SCREEN_W, height: TITLE_H, background: '#2B2D30', borderBottom: `1px solid ${C.line}`, display: 'flex', alignItems: 'center'}}>
      <div style={{display: 'flex', gap: 8, paddingLeft: 16}}>
        {['#FF5F57', '#FEBC2E', '#28C840'].map((c) => <div key={c} style={{width: 12, height: 12, borderRadius: 6, background: c}} />)}
      </div>
      <div style={{...txt(13, C.text, 600), marginLeft: 26}}>my-app</div>
      <div style={{...txt(13, C.muted), marginLeft: 18}}>⎇ main</div>
      <div style={{marginLeft: 'auto', marginRight: 16, display: 'flex', alignItems: 'center', gap: 12}}>
        <div style={{height: 26, padding: '0 12px', borderRadius: 6, display: 'flex', alignItems: 'center', gap: 8, background: '#393B40'}}>
          <div style={{width: 8, height: 8, borderRadius: 4, background: connected ? C.green : C.faint, transform: `scale(${connected ? 0.6 + 0.4 * flip : 1})`}} />
          <span style={txt(13, connected ? C.text : C.muted, 500)}>{connected ? 'Pixel 8 Pro' : 'No devices'}</span>
          <span style={txt(10, C.muted)}>▾</span>
        </div>
        <svg width={18} height={18} viewBox="0 0 20 20"><path d="M6 4l10 6-10 6z" fill={connected ? C.green : C.faint} /></svg>
        <svg width={18} height={18} viewBox="0 0 20 20"><circle cx="10" cy="10" r="6" stroke={C.faint} strokeWidth="2" fill="none" /></svg>
      </div>
    </div>
  );
};

const ICON_Y = TITLE_H + 66;

const RightStrip: React.FC<{open: number}> = ({open}) => (
  <div style={{position: 'absolute', right: 0, top: TITLE_H, width: RSTRIP_W, bottom: STATUS_H, background: '#2B2D30', borderLeft: `1px solid ${C.line}`}}>
    {[0, 1, 2].map((i) => {
      const ours = i === 1;
      return (
        <div key={i} style={{position: 'absolute', left: 6, top: 16 + i * 40, width: 24, height: 24, borderRadius: 6, display: 'flex', alignItems: 'center', justifyContent: 'center',
          background: ours && open > 0 ? `rgba(53,116,240,${0.45 * open})` : 'transparent'}}>
          {ours ? <Img src={staticFile('logo.svg')} style={{width: 18, height: 18}} /> : <div style={{width: 14, height: 14, borderRadius: 3, boxShadow: `inset 0 0 0 1.6px ${C.faint}`}} />}
        </div>
      );
    })}
  </div>
);

const StatusBar: React.FC = () => (
  <div style={{position: 'absolute', left: 0, bottom: 0, width: SCREEN_W, height: STATUS_H, background: '#2B2D30', borderTop: `1px solid ${C.line}`, display: 'flex', alignItems: 'center', paddingLeft: 16}}>
    <span style={txt(12, C.muted)}>my-app › app › MainActivity.kt</span>
    <span style={{...txt(12, C.muted), marginLeft: 'auto', marginRight: 18}}>UTF-8   4 spaces   Kotlin</span>
  </div>
);

const Pointer: React.FC = () => (
  <svg width={17} height={17 * 1.45} viewBox="0 0 20 29" style={{display: 'block', overflow: 'visible', filter: 'drop-shadow(0 1.5px 2px rgba(0,0,0,0.5))'}}>
    <path d="M1.5 1.6v21.6l5.2-5 3.5 8.2 3.6-1.5-3.5-8.1h7.3z" fill="#000" stroke="#fff" strokeWidth={1.6} strokeLinejoin="round" />
  </svg>
);

type Pt = {x: number; y: number};
const arc = (a: Pt, b: Pt, t: number, bend = 0.1): Pt => {
  const k = Math.sin(t * Math.PI) * bend;
  return {x: lerp(a.x, b.x, t) + (b.y - a.y) * k, y: lerp(a.y, b.y, t) - (b.x - a.x) * k};
};

function pointerAt(now: number): {p: Pt; press: number; visible: boolean} {
  const tg = targets(now);
  const icon = {x: SCREEN_W - RSTRIP_W / 2, y: ICON_Y};
  const P0 = {x: 1050, y: 560};
  const REST = {x: 760, y: 640};
  const legs: [number[], Pt][] = [
    [T.pointerToIcon, icon],
    [T.pointerToRun, tg.run],
    [T.pointerToPair, tg.pairRow],
    [T.pointerToCode, tg.code],
    [T.pointerToPairBtn, tg.pairBtn],
    [[T.connected + 0.3, T.connected + 1.1], REST],
  ];
  let p = P0;
  let from = P0;
  for (const [[a, b], to] of legs) {
    if (now < a) break;
    p = arc(from, to, easeInOutStrong(ramp(now, a, b)), 0.08);
    from = to;
  }
  // Inside a leg the target can still move (cards opening), so re-aim at it while travelling.
  const clicks = [T.iconClick, T.runClick, T.pairClick, T.codeClick, T.pairBtnClick];
  const press = Math.max(...clicks.map((c) => Math.max(0, 1 - Math.abs(now - c) / 0.09)));
  return {p, press, visible: now < T.pullBack[0] + 0.5};
}

export const Screen: React.FC<{now: number; wake: number}> = ({now, wake}) => {
  const open = springAt({response: 0.42, dampingRatio: 0.9}, now - T.panelOpen);
  const {p, press, visible} = pointerAt(now);
  return (
    <div style={{position: 'absolute', left: 0, top: 0, width: SCREEN_W, height: SCREEN_H, overflow: 'hidden', background: '#000'}}>
      <div style={{position: 'absolute', inset: 0, opacity: wake, filter: `brightness(${0.4 + 0.6 * wake})`}}>
        <div style={{position: 'absolute', inset: 0, background: C.bg}} />
        <Tree />
        <Editor />
        {/* Left tool strip */}
        <div style={{position: 'absolute', left: 0, top: TITLE_H, width: STRIP_W, bottom: STATUS_H, background: '#2B2D30', borderRight: `1px solid ${C.line}`}}>
          {[0, 1, 2, 3].map((i) => <div key={i} style={{position: 'absolute', left: 12, top: 18 + i * 40, width: 16, height: 16, borderRadius: 3, boxShadow: `inset 0 0 0 1.6px ${C.faint}`}} />)}
        </div>
        {/* The doctor's tool window slides in from the right strip */}
        <div style={{position: 'absolute', top: TITLE_H, bottom: STATUS_H, left: PANEL.x + (1 - open) * (PANEL.w + 10), width: PANEL.w, boxShadow: '-12px 0 30px rgba(0,0,0,0.35)', opacity: now >= T.panelOpen ? 1 : 0}}>
          <Panel now={now} />
        </div>
        <RightStrip open={easeOutCubic(ramp(now, T.panelOpen, T.panelOpen + 0.3))} />
        <TitleBar now={now} />
        <StatusBar />
      </div>
      {visible && wake > 0.9 && (
        <div style={{position: 'absolute', left: p.x - 2, top: p.y - 2, transform: `scale(${1 - 0.1 * press})`, transformOrigin: '2px 2px'}}>
          <Pointer />
        </div>
      )}
    </div>
  );
};
