#!/usr/bin/env python3
"""Synthesize the keypress themes, or compare them to the APK inputs (--check).

Python 3.9+ standard library only. No source recordings or external instruments.
"""

import argparse
from dataclasses import dataclass
import hashlib
import io
import math
from pathlib import Path
import random
import struct
from typing import Optional
import wave

OUTPUT = Path(__file__).resolve().parents[1] / "app/src/main/assets/key-clicks"
RATE = 48_000
TAKES = 4
KEYS = ("standard", "delete", "space", "return")
CLASSIC = ((1380, 3.1, 2.0, 0.15), (1750, 3.4, 6.0, 0.45),
           (750, 4.8, 3.5, 0.30), (960, 4.5, 8.0, 0.55))


@dataclass(frozen=True)
class Theme:
    attack_ms: float
    cutoff_hz: int
    contact: float
    tick: float
    level_db: float
    # Body frequency (Hz), amplitude decay constant (ms), total length (ms).
    keys: tuple


THEMES = {
    "creamy": Theme(1.9, 2900, 2.3, 0.12, -22.0,
                    ((365, 9.2, 55), (427, 6.9, 43), (292, 11.7, 69), (336, 10.5, 62))),
    "soft": Theme(1.35, 2450, 1.15, 0.05, -24.0,
                  ((645, 4.5, 27), (572, 3.5, 22), (510, 5.4, 32), (537, 5.0, 30))),
    "clicky": Theme(0.55, 6800, 1.5, 0.84, -23.0,
                    ((662, 5.2, 42), (789, 4.3, 37), (457, 7.3, 55), (552, 6.5, 51))),
}


@dataclass(frozen=True)
class MarbleKey:
    pitch: float
    attack_ms: float
    decay_ms: float
    # Amplitudes of the five inharmonic modes, low to high.
    weights: tuple
    blend_ms: float
    ring_gain: float
    tail_ms: float = 6.6
    ring_ms: float = 12.
    # Default to redistributing the energy in the dry decay. Only Delete
    # has too little left at 5 ms (<1%) and needs an explicit tail gain.
    tail_gain: Optional[float] = None


# Keep the rounded low mode and the cluster of upper modes from the
# mechanical press. The wider keys put more energy in the low mode.
MARBLE_MODES = (760, 1680, 1980, 2240, 2820)
MARBLE = {
    "standard": MarbleKey(1.00, 4.80, 1.17, (.31, .84, 1., .54, .19), .88, .25),
    "delete": MarbleKey(1.12, 2.65, 1.10, (.18, .72, 1., .68, .17), .55, .20,
                        tail_ms=12., ring_ms=17., tail_gain=.155),
    "space": MarbleKey(.91, 4.7, 1.25, (1.03, .88, .74, .40, .14), 1.1, .21),
    "return": MarbleKey(.95, 4.6, 1.23, (.65, 1., .85, .43, .12), .6, .23),
}


def marble(key, take, length):
    # Fixed variation in the files lets the player stay at native speed.
    pitch = key.pitch * (.994, 1.009, .989, 1.005)[take]
    attack = key.attack_ms * (1., .98, 1.02, .99)[take]
    tau = key.decay_ms * (.97, 1.01, .99, 1.03)[take]
    dry, modes = [], []
    for i in range(length * RATE // 1000):
        ms = (i + 1) * 1000 / RATE
        t = ms - attack
        partials = [weight * math.sin(math.tau * hz * pitch * t / 1000)
                    for hz, weight in zip(MARBLE_MODES, key.weights)]
        modes.append(partials)
        if ms <= 12:
            # In the dry press all five modes decay together.
            envelope = (.5 + .5 * math.cos(math.pi * t / attack) if t < 0
                        else math.exp(-t / tau))
            dry.append(sum(partials) * envelope * min(1., 12 - ms))
    return dry, modes, tau


def resonant(key, dry, modes, tau, first, ring):
    # Keep the same oscillators running. Crossfade only their envelopes after
    # 5 ms of *trimmed* audio. The lowest mode sustains 2.5x as long as the top.
    decay = key.ring_ms if ring else key.tail_ms
    times = [decay * tau / MARBLE["standard"].decay_ms * ratio for ratio in (1.25, 1., .85, .68, .5)]
    strike, tail = [], []
    for i, partials in enumerate(modes):
        ms = max(0., (i + 1 - first) * 1000 / RATE - 5)
        mix = .5 - .5 * math.cos(math.pi * min(1., ms / key.blend_ms))
        left = (len(modes) - 1 - i) * 1000 / RATE
        fade = .5 - .5 * math.cos(math.pi * min(1., left / 6))
        strike.append(dry[i] * (1 - mix) if i < len(dry) else 0.)
        tail.append(mix * fade * sum(x * math.exp(-ms / t) for x, t in zip(partials, times)))

    gain = key.ring_gain if ring else key.tail_gain
    if gain is None:
        # Spend just the energy removed from the dry decay. Solve
        # energy(strike + gain * tail) = energy(dry) so the attack is bit-identical.
        a = energy(tail)
        b = math.fsum(x * y for x, y in zip(strike, tail))
        gain = (math.sqrt(b * b + a * (energy(dry) - energy(strike))) - b) / a
    return [x + gain * y for x, y in zip(strike, tail)]


def marble_takes():
    target = RATE * .040 * 10 ** (-23.53 / 10)
    lengths = {"marble": 40, "marble-ring": 66}
    for name, key in MARBLE.items():
        for take in range(TAKES):
            dry, modes, tau = marble(key, take, max(lengths.values()))
            scale = math.sqrt(target / energy(dry))
            first = next(i for i, x in enumerate(dry) if round(x * scale * 32767))
            yield f"marble-dry/{name}-{take}.wav", wav(dry, scale)
            for theme, length in lengths.items():
                samples = resonant(key, dry, modes[:length * RATE // 1000], tau, first, theme == "marble-ring")
                yield f"{theme}/{name}-{take}.wav", wav(samples, math.sqrt(target / energy(samples)), zero_dc=True)


def classic(hz, decay_ms, rebound_ms, rebound_gain, rng, take):
    # The impact excites two short, inharmonic resonances. A second, softer
    # contact gives the larger keys a heavier bottom-out.
    # Take zero preserves the four original waveforms after trimming silence.
    noise = random.Random(42)
    overtone = 0.55
    if take:
        hz *= rng.uniform(0.984, 1.016)
        overtone *= rng.uniform(0.92, 1.08)
        rebound_gain *= rng.uniform(0.91, 1.09)
    samples = []
    for i in range(round((rebound_ms + 7 * decay_ms) * RATE / 1000)):
        sample = 0
        for delay, gain in ((0, 1), (rebound_ms, rebound_gain)):
            t = i / RATE - delay / 1000
            if t < 0:
                continue
            phase = math.tau * hz * t
            decay = math.exp(-1000 * t / decay_ms)
            body = math.sin(phase) + overtone * decay * math.sin(2.38 * phase)
            attack = noise.uniform(-1, 1) * math.exp(-1100 * t)
            sample += gain * (body * decay + attack) * (1 - math.exp(-8000 * t))
        samples.append(sample)
    return samples


def impact(samples, rng, start_ms, hz, decay_ms, attack_ms, contact, tick, gain=1.0):
    # Each collision excites the case, plate and cap. Higher modes die away first.
    modes = [(math.tau * hz * ratio * rng.uniform(.99, 1.01), weight * rng.uniform(.88, 1.12),
              decay_ms * damping, rng.uniform(-.8, .8))
             for ratio, weight, damping in ((1, 1, 1), (1.48, .88, .86), (2.13, .68, .64),
                                             (3.37, .46, .48), (4.61, .3, .35))]
    tick_hz = rng.uniform(3100, 3700)
    fast = slow = 0.
    start = round(start_ms * RATE / 1000)
    for i in range(start, len(samples)):
        ms = (i - start) * 1000 / RATE
        attack = .5 - .5 * math.cos(math.pi * min(1., ms / attack_ms))
        # A brief downward pitch sweep breaks up a stationary, bell-like pitch.
        t = (ms + .38 * (1 - math.exp(-ms / 2.2))) / 1000
        body = sum(a * math.sin(w * t + phase) * math.exp(-ms / tau)
                   for w, a, tau, phase in modes)
        # Difference of one-pole filters: a short band of friction at contact.
        white = rng.uniform(-1, 1)
        fast += .5 * (white - fast)
        slow += .09 * (white - slow)
        noise = contact * (fast - slow) * math.exp(-ms / 3.3)
        edge = tick * math.sin(math.tau * tick_hz * t) * math.exp(-ms / 1.8)
        samples[i] += gain * attack * (body + noise + edge)


def strike(theme, key, rng):
    shape = THEMES[theme]
    hz, decay, length = shape.keys[key]
    hz *= rng.uniform(.982, 1.018)
    decay *= rng.uniform(.96, 1.04)
    samples = [0.] * round(length * RATE / 1000)
    delay = 0
    if theme == "clicky":
        # The jacket snaps before the stem bottoms out.
        impact(samples, rng, 0, 1810, 2.3, .38, 2.2, 1.7, .78)
        delay = rng.uniform(8, 10)
    impact(samples, rng, delay, hz, decay, shape.attack_ms, shape.contact, shape.tick)
    if theme == "creamy":
        # A muted rebound folded into the stroke, independent of finger hold time.
        impact(samples, rng, rng.uniform(16, 20), hz * 1.23, 3.4, 1.35, .9, .09, .09)
        if KEYS[key] == "space":
            for ms in (4.3, 7.1):
                impact(samples, rng, ms, 1220, 1.7, .7, 1.4, .48, .13)

    # Two cascaded low passes, DC correction tapered to zero at both edges.
    alpha = 1 - math.exp(-math.tau * shape.cutoff_hz / RATE)
    first = second = 0.
    for i, value in enumerate(samples):
        first += alpha * (value - first)
        second += alpha * (first - second)
        samples[i] = second
    window = [min(1., i / 16, (len(samples) - 1 - i) / 192) for i in range(len(samples))]
    dc = math.fsum(s * w for s, w in zip(samples, window)) / math.fsum(window)
    return [(s - dc) * w for s, w in zip(samples, window)]


def wav(samples, scale, zero_dc=False):
    data = io.BytesIO()
    with wave.open(data, "wb") as out:
        out.setparams((1, 2, RATE, 0, "NONE", "NONE"))
        # Trim whole zero frames after quantisation, including sub-LSB attack samples.
        pcm = [round(s * scale * 32767) for s in samples]
        first = next(i for i, value in enumerate(pcm) if value)
        if zero_dc:
            # Distribute the exact PCM sum over 5–15 ms using the integral
            # of a Hann window. Leave both the attack and quiet fade alone.
            offset, previous = sum(pcm), 0
            count = RATE // 100
            for j in range(count):
                u = (j + 1) / count
                correction = round(offset * (u - math.sin(math.tau * u) / math.tau))
                pcm[first + RATE // 200 + j] -= correction - previous
                previous = correction
        out.writeframes(struct.pack(f"<{len(pcm) - first}h", *pcm[first:]))
    return data.getvalue()


def energy(samples):
    return math.fsum(s * s for s in samples)


def render():
    yield from marble_takes()
    for theme in (*THEMES, "classic"):
        for key, name in enumerate(KEYS):
            for take in range(TAKES):
                rng = random.Random(f"hex/{theme}/{name}/{take}")
                if theme == "classic":
                    samples = classic(*CLASSIC[key], rng, take)
                    if take == 0:
                        # Other takes follow the original's energy. KeySound trims each role at playback.
                        target = energy(samples) * (.9 / max(map(abs, samples))) ** 2
                else:
                    samples = strike(theme, key, rng)
                    # Match per-strike energy (40 ms reference RMS, independent of tail length).
                    db = THEMES[theme].level_db + (0., -.25, .55, .9)[key]
                    target = RATE * .040 * 10 ** (db / 10)
                gain = math.sqrt(target / energy(samples)) * rng.uniform(.967, 1.033)
                if theme == "classic" and take == 0:
                    gain = .9 / max(map(abs, samples))
                yield f"{theme}/{name}-{take}.wav", wav(samples, min(gain, .9 / max(map(abs, samples))))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify all WAV hashes without writing")
    args = parser.parse_args()
    files = dict(render())
    for path, data in files.items():
        dest = OUTPUT / path
        if args.check:
            if not dest.is_file() or hashlib.sha256(dest.read_bytes()).digest() != hashlib.sha256(data).digest():
                raise SystemExit(f"Missing or stale: {dest}")
        elif not dest.is_file() or dest.read_bytes() != data:
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(data)
    stale = {str(p.relative_to(OUTPUT)) for p in OUTPUT.rglob("*.wav")} - files.keys()
    if stale:
        raise SystemExit(f"Unexpected files: {sorted(stale)}")
    print(f"{len(files)} key sounds, {sum(map(len, files.values())):,} bytes")


if __name__ == "__main__":
    main()
