#!/usr/bin/env python3
"""Makes Zenith's own sounds (alerts, beeps, buttons) into sounds/tones and sounds/ui.

    python3 scripts/sounds.py

One family, "Cabine", chosen by ear by the author: the soft electric notes of a modern car, a little
wide, in a small dark room. Never saturated, never shrill, always with a soft attack: an alert warns,
it does not make one jump. Drawn by formula, no sample of anyone. Needs numpy.
"""
import wave
from pathlib import Path

import numpy as np

OUT = Path(__file__).resolve().parent.parent / "sounds"
R = 48_000
TAU = 2 * np.pi
A4, D5, E5, FS5, A5, D6 = 440, 587.3, 659.3, 740, 880, 1174.7

# How loud each sound is heard, in dB (A-weighted, loudest 50 ms), and never a peak above PEAK.
PEAK = 0.96
ALERTS = dict(approach=-8.8, danger=-5.7, danger_near=-6.0, danger_far=-6.4, overspeed=-8.1, brake=-5.6, chime=-10.1, passed=-8.4)
BUTTONS = dict(tap=-16.7, on=-14.7, off=-17.3, open=-14.7, close=-16.1, success=-15.1, like=-12.2, unlike=-15.3, play=-14.6,
               pause=-15.8, tick=-26.4, swipe=-15.6, recenter=-18.8)


def times(seconds):
    return np.arange(int(seconds * R)) / R


def low_pass(x, hz):
    n = 2 ** int(np.ceil(np.log2(len(x) + 4_800)))
    return np.fft.irfft(np.fft.rfft(x, n) / (1 + (np.fft.rfftfreq(n, 1 / R) / hz) ** 2), n)[:len(x)]


def room(x, wet, seconds=0.45, decay=0.11, hz=3_800):
    """A small dark room: what makes it feel "in the cabin"."""
    noise, t, out = np.random.default_rng(3), times(seconds), []
    for channel in x:
        ir = low_pass(noise.standard_normal(len(t)) * np.exp(-t / decay) * (1 - np.exp(-t / 0.006)), hz)
        ir /= np.sqrt((ir**2).sum())
        echo = np.fft.irfft(np.fft.rfft(channel, 2**17) * np.fft.rfft(ir, 2**17))[:len(channel)]
        out.append(channel + wet * echo)
    return np.array(out)


def tone(hz, length, decay, attack, fm=0.0, sub=0.0, h2=0.22, h3=0.05, glide=0.0, hold=0.055):
    """A clean electric note: rounded attack, a sparkle that dies at once, detuned left and right."""
    t = times(length)
    rise = np.where(t < attack, 0.5 - 0.5 * np.cos(np.pi * np.minimum(t / attack, 1)), 1)
    out = []
    for side in (-1, 1):
        phase = TAU * hz * (1 + side * 0.0009) * (t - glide * 0.03 * (1 - np.exp(-t / 0.03)))
        x = np.sin(phase + fm * np.exp(-t / 0.035) * np.sin(2 * phase)) + h2 * np.exp(-t / (decay * 0.6)) * np.sin(2 * phase)
        x += h3 * np.exp(-t / (decay * 0.35)) * np.sin(3 * phase) + sub * np.sin(phase / 2)
        out.append(x * np.exp(-np.maximum(t - hold, 0) / decay) * rise)
    return np.array(out)


def air(start, end, seconds, level):
    """Air moving, its colour gliding from [start] to [end] Hz."""
    t = times(seconds)
    k = t / seconds
    hz = start + (end - start) * k * k * (3 - 2 * k)
    noise = np.random.default_rng(7).random(len(t)) * 2 - 1
    low = band = 0.0
    x = np.zeros(len(t))
    for i in range(len(t)):
        low += (noise[i] - low) * min(1, TAU * hz[i] * 2.2 / R)
        band += (low - band) * (TAU * hz[i] * 0.35 / R)
        x[i] = low - band
    x *= 2.6 * level * np.sin(np.pi * k) ** 2
    return np.array([x, np.roll(x, 37)])


def mix(length, notes):
    out = np.zeros((2, int(length * R)))
    for start, gain, x in notes:
        i = int(start * R)
        n = min(x.shape[1], out.shape[1] - i)
        out[:, i:i + n] += gain * x[:, :n]
    return out


def note(hz, decay=0.17, attack=0.010, fm=0.55, **more):
    return tone(hz, 0.9, decay, attack, fm, **more)


def blip(hz, decay=0.03, attack=0.004, fm=0.25, **more):
    return tone(hz, 0.5, decay, attack, fm, h2=0.12, h3=0, hold=0.0, **more)


def alerts():
    made = dict(
        approach=mix(0.95, [(0, 0.8, note(D5, 0.2, 0.014, sub=0.15)), (0.13, 1, note(A5, 0.26, 0.012))]),
        danger=mix(0.34, [(0, 1, note(A5, 0.075, 0.011, 0.35, sub=0.22, h2=0.3))]),
        overspeed=mix(0.62, [(0, 0.9, note(FS5, 0.07, 0.010, 0.4, sub=0.2)), (0.17, 1, note(FS5, 0.11, 0.010, 0.4, sub=0.2))]),
        brake=mix(0.72, [(0, 0.85, note(A5, 0.06, 0.007, 0.9)), (0.115, 0.92, note(A5, 0.06, 0.007, 0.9)),
                         (0.23, 1, note(D6, 0.13, 0.007, 0.9))]),
        chime=mix(0.95, [(0, 0.9, note(A4, 0.26, 0.016, 0.3, h2=0.4)), (0.02, 0.55, note(E5, 0.24, 0.018, 0.3))]),
        passed=mix(0.95, [(0, 0.8, note(A5, 0.14, 0.012, 0.3)), (0.13, 1, note(D5, 0.26, 0.014, 0.3, sub=0.2))]),
    )
    made = {name: room(x, 0.17) for name, x in made.items()}
    # The same beep heard from farther away: rounder, duller.
    made["danger_far"] = np.array([low_pass(c, 900) for c in made["danger"]])
    made["danger_near"] = np.array([low_pass(c, 2_200) for c in made["danger"]])
    return made


def buttons():
    made = dict(
        tap=mix(0.12, [(0, 1, blip(D5, 0.018, 0.003, glide=-0.12))]),
        on=mix(0.26, [(0, 0.7, blip(D5, 0.022)), (0.06, 1, blip(A5, 0.045))]),
        off=mix(0.26, [(0, 0.8, blip(A5, 0.022)), (0.06, 1, blip(D5, 0.045))]),
        open=mix(0.44, [(0, 1, air(260, 900, 0.36, 0.5)), (0.07, 0.28, blip(A5, 0.09, 0.03, 0.1))]),
        close=mix(0.4, [(0, 1, air(850, 240, 0.32, 0.5)), (0.05, 0.28, blip(D5, 0.09, 0.03, 0.1))]),
        success=mix(1.0, [(0, 0.7, note(D5, 0.16, 0.010, 0.3)), (0.09, 0.8, note(FS5, 0.18, 0.010, 0.3)), (0.18, 1, note(D6, 0.32, 0.012, 0.3))]),
        like=mix(0.5, [(0, 0.7, blip(FS5, 0.04)), (0.07, 1, blip(D6, 0.10, 0.006, 0.4))]),
        unlike=mix(0.36, [(0, 0.8, blip(FS5, 0.04)), (0.07, 1, blip(A4, 0.06))]),
        play=mix(0.32, [(0, 0.6, blip(A4, 0.03)), (0.05, 1, blip(E5, 0.07))]),
        pause=mix(0.32, [(0, 0.8, blip(E5, 0.03)), (0.05, 1, blip(A4, 0.07))]),
        tick=mix(0.05, [(0, 1, blip(D6, 0.006, 0.0015))]),
        swipe=air(280, 760, 0.26, 0.6),
        recenter=mix(0.5, [(0, 0.7, blip(A5, 0.03)), (0.09, 1, blip(D6, 0.09, 0.006, 0.3))]),
    )
    return {name: room(x, 0.10, 0.3, 0.06) for name, x in made.items()}


def loudness(x):
    n = max(2**16, len(x))
    f = np.fft.rfftfreq(n, 1 / R) + 1e-9
    a = (12194**2 * f**4) / ((f**2 + 20.6**2) * np.sqrt((f**2 + 107.7**2) * (f**2 + 737.9**2)) * (f**2 + 12194**2)) * 1.259
    y = np.fft.irfft(np.fft.rfft(x, n) * a, n)
    w = int(0.05 * R)
    return 10 * np.log10(np.convolve(y**2, np.ones(w) / w, "same").max())


def save(folder, made, levels, fade_ms):
    (OUT / folder).mkdir(parents=True, exist_ok=True)
    for name, x in made.items():
        n = int(fade_ms * R / 1000)
        x = x.copy()
        x[:, -n:] *= np.linspace(1, 0, n) ** 2
        x *= min(10 ** ((levels[name] - loudness(x.mean(0))) / 20), PEAK / np.abs(x).max())
        # Nothing but air above 6 kHz: 24 kHz holds all of it, for half the weight.
        n = x.shape[1] // 2 * 2
        spectrum = np.fft.rfft(x[:, :n])
        x = np.fft.irfft(spectrum[:, :n // 4 + 1], n // 2) / 2
        with wave.open(str(OUT / folder / f"{name}.wav"), "wb") as w:
            w.setnchannels(2)
            w.setsampwidth(2)
            w.setframerate(R // 2)
            w.writeframes((np.clip(x, -1, 1).T * 32_767).astype("<i2").tobytes())
        print(f"{folder}/{name}: {x.shape[1] * 1000 // (R // 2)} ms, peak {np.abs(x).max():.2f}")


if __name__ == "__main__":
    save("tones", alerts(), ALERTS, 40)
    save("ui", buttons(), BUTTONS, 12)
