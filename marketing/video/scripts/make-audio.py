#!/usr/bin/env python3
"""Writes public/audio.wav: the film's music and sound effects, synthesised from scratch (no samples), so the
soundtrack carries no third-party copyright. Every effect sits on a cue from src/timeline.json.

Music: a soft pad (Am7 - Fmaj7 - Cmaj7 - G6) at 100 bpm. The arpeggio joins when Run Doctor is pressed, the
harmony lifts to C major when the phone connects, and it all settles under the end card.
Effects: pointer clicks, a tick per check, key taps, camera whooshes, a chime on connect."""
import json, math, os, random, struct, wave

here = os.path.dirname(os.path.abspath(__file__))
T = json.load(open(os.path.join(here, '..', 'src', 'timeline.json')))
SR = 44100
dur = T['duration']
n = int(dur * SR)
L = [0.0] * n
R = [0.0] * n
random.seed(7)
TAU = 2 * math.pi


def add(i0, samples, gain=1.0, pan=0.0):
    gl, gr = gain * math.sqrt((1 - pan) / 2), gain * math.sqrt((1 + pan) / 2)
    for k, v in enumerate(samples):
        i = i0 + k
        if 0 <= i < n:
            L[i] += v * gl
            R[i] += v * gr


# ---------- music ----------
beat = 60 / 100
bar = beat * 8
chords = [
    (110.00, [220.00, 261.63, 329.63, 392.00]),   # Am7
    (87.31, [220.00, 261.63, 329.63, 349.23]),    # Fmaj7
    (130.81, [261.63, 329.63, 392.00, 493.88]),   # Cmaj7
    (98.00, [246.94, 293.66, 392.00, 440.00]),    # G6
]
lift = (130.81, [261.63, 329.63, 392.00, 523.25])  # C major on "connected"
pattern = [0, 1, 2, 3, 2, 1, 0, 2]
arp_in, arp_out = T['runClick'], T['endCard'][0] + 1.0
connected = T['connected']
music = [0.0] * n
for i in range(n):
    t = i / SR
    if t < connected:
        ci = int(t / bar) % 4
        bass, pad = chords[ci]
        x = t % bar
        env = min(1.0, x / 1.0) * min(1.0, (bar - x) / 0.5)
    else:
        bass, pad = lift
        x = t - connected
        env = min(1.0, x / 0.25)
    s = 0.0
    for f in pad:
        s += math.sin(TAU * f * t) + 0.5 * math.sin(TAU * f * 1.004 * t)
    s *= 0.038 * env
    s += 0.09 * env * math.sin(TAU * bass * t)
    if arp_in <= t:
        step = beat / 2
        k = int(t / step)
        y = t - k * step
        f = pad[pattern[k % 8] % len(pad)] * 2
        a = min(1.0, (t - arp_in) / 0.8) * max(0.0, 1 - max(0.0, t - arp_out) / 2.0)
        s += 0.05 * a * min(1.0, y / 0.004) * math.exp(-9 * y) * (math.sin(TAU * f * t) + 0.25 * math.sin(2 * TAU * f * t))
    music[i] = s
# a little room on the music only
wet = [0.0] * n
for delay, fb in ((0.0297, 0.74), (0.0371, 0.72), (0.0411, 0.70), (0.0437, 0.68)):
    d = int(delay * SR)
    buf = [0.0] * n
    for i in range(n):
        buf[i] = music[i] + (fb * buf[i - d] if i >= d else 0.0)
        wet[i] += buf[i] * 0.1
fade_in, fade_out = 0.8 * SR, 2.5 * SR
for i in range(n):
    v = (music[i] * 0.8 + wet[i]) * min(1.0, i / fade_in) * min(1.0, (n - i) / fade_out)
    L[i] += v
    R[i] += v


# ---------- effects ----------
def click(gain=0.5):
    out = []
    for k in range(int(0.03 * SR)):
        t = k / SR
        out.append((random.uniform(-1, 1) * math.exp(-t * 900) * 0.6 + math.sin(TAU * 2400 * t) * math.exp(-t * 400)) * gain)
    return out


def blip(f, gain, decay=28, length=0.18, f2=None):
    out = []
    for k in range(int(length * SR)):
        t = k / SR
        ff = f if f2 is None else f + (f2 - f) * min(1, t / length)
        out.append(math.sin(TAU * ff * t) * math.exp(-t * decay) * min(1, t / 0.002) * gain)
    return out


def whoosh(length, gain, up=True):
    out, lp, lp2 = [], 0.0, 0.0
    m = int(length * SR)
    for k in range(m):
        x = k / m
        env = math.sin(math.pi * x) ** 2
        cut = 0.02 + 0.10 * (x if up else 1 - x)
        lp += cut * (random.uniform(-1, 1) - lp)
        lp2 += cut * (lp - lp2)
        out.append(lp2 * env * gain * 6)
    return out


def chime(freqs, gain):
    out = [0.0] * int(2.2 * SR)
    for j, f in enumerate(freqs):
        o = int(j * 0.07 * SR)
        for k in range(len(out) - o):
            t = k / SR
            out[o + k] += (math.sin(TAU * f * t) + 0.3 * math.sin(TAU * f * 2.01 * t)) * math.exp(-t * 2.6) * min(1, t / 0.003) * gain
    return out


at = lambda s: int(s * SR)
for c in (T['iconClick'], T['runClick'], T['pairClick'], T['codeClick'], T['pairBtnClick']):
    add(at(c - 0.01), click(0.45), pan=0.2)
results = ['ok', 'ok', 'warn', 'ok', 'fail', 'fail', 'skip', 'skip', 'skip', 'skip']
for i, r in enumerate(results):
    t = T['checkStart'] + (i + 0.8) * T['checkStep']
    if r == 'ok':
        add(at(t), blip(1318.5, 0.16), pan=0.25)
    elif r == 'warn':
        add(at(t), blip(880, 0.13), pan=0.25)
    elif r == 'fail':
        add(at(t), blip(523.25, 0.18, decay=14, length=0.3, f2=440), pan=0.25)
    else:
        add(at(t), blip(1046.5, 0.05, decay=40), pan=0.25)
for k in range(6):
    add(at(T['typeStart'] + k * T['typeStep']), click(0.22), pan=0.25)
add(at(T['zoomIn'][0] + 0.2), whoosh(1.6, 0.5, up=True))
add(at(T['phoneIn'] - 0.15), whoosh(0.7, 0.35, up=True), pan=-0.5)
add(at(T['phoneOut'] - 0.1), whoosh(0.7, 0.3, up=False), pan=-0.5)
add(at(T['pullBack'][0] + 0.2), whoosh(1.8, 0.45, up=False))
add(at(connected), chime([523.25, 659.25, 783.99, 1046.5], 0.12))
add(at(T['endCard'][0] + 0.35), chime([261.63, 392.0, 523.25], 0.1))

# ---------- master ----------
peak = max(max(abs(v) for v in L), max(abs(v) for v in R))
g = 0.85 / peak
frames = bytearray()
for i in range(n):
    frames += struct.pack('<hh', int(math.tanh(L[i] * g * 1.1) * 30000), int(math.tanh(R[i] * g * 1.1) * 30000))
out = os.path.join(here, '..', 'public', 'audio.wav')
with wave.open(out, 'wb') as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes(bytes(frames))
print('wrote', os.path.normpath(out), f'{dur:.1f}s')
