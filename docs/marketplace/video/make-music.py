#!/usr/bin/env python3
"""Synthesises the promo's background music from scratch (no samples), so it carries no third-party copyright.
Usage: make-music.py <seconds> <out.wav>. A soft pad on Am7-Fmaj7-C-G with a light arpeggio, 100 bpm."""
import math, struct, sys, wave

dur, out = float(sys.argv[1]), sys.argv[2]
SR = 44100
beat = 60 / 100
bar = beat * 4 * 2                      # one chord every two bars
chords = [  # (bass, pad tones, arpeggio tones) in Hz
    (110.00, [220.00, 261.63, 329.63, 392.00], [440.00, 523.25, 659.25, 783.99]),   # Am7
    (87.31,  [220.00, 261.63, 329.63, 349.23], [440.00, 523.25, 659.25, 698.46]),   # Fmaj7
    (130.81, [261.63, 329.63, 392.00, 493.88], [523.25, 659.25, 783.99, 987.77]),   # Cmaj7
    (98.00,  [246.94, 293.66, 392.00, 440.00], [493.88, 587.33, 783.99, 880.00]),   # G6
]
n = int(dur * SR)
dry = [0.0] * n
step = beat / 2                          # eighth notes for the arpeggio
pattern = [0, 1, 2, 3, 2, 1, 0, 2]
for i in range(n):
    t = i / SR
    ci = int(t / bar) % len(chords)
    x = t % bar
    bass, pad, arp = chords[ci]
    # pad: slow swell in and out of each chord so changes never click
    env = min(1.0, x / 1.2) * min(1.0, (bar - x) / 0.6)
    s = 0.0
    for f in pad:
        s += math.sin(2 * math.pi * f * t) + 0.6 * math.sin(2 * math.pi * f * 1.003 * t)
    s = s * 0.045 * env
    s += 0.10 * env * math.sin(2 * math.pi * bass * t)
    # arpeggio: soft plucks, quiet
    k = int(t / step)
    y = t - k * step
    f = arp[pattern[k % len(pattern)]]
    pl = min(1.0, y / 0.004) * math.exp(-9 * y)
    s += 0.055 * pl * (math.sin(2 * math.pi * f * t) + 0.25 * math.sin(4 * math.pi * f * t))
    dry[i] = s

# simple room: a few feedback comb filters, mixed in low
wet = [0.0] * n
for delay, fb in ((0.0297, 0.72), (0.0371, 0.70), (0.0411, 0.68), (0.0437, 0.66)):
    d = int(delay * SR); buf = [0.0] * n
    for i in range(n):
        buf[i] = dry[i] + (fb * buf[i - d] if i >= d else 0.0)
        wet[i] += buf[i] * 0.12
# master: fade in/out, soft clip
fade_in, fade_out = 1.0 * SR, 2.0 * SR
frames = bytearray()
for i in range(n):
    v = dry[i] * 0.8 + wet[i]
    v *= min(1.0, i / fade_in) * min(1.0, (n - i) / fade_out)
    v = math.tanh(v * 1.4) * 0.6
    frames += struct.pack('<h', int(v * 32767))
with wave.open(out, 'wb') as w:
    w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(bytes(frames))
