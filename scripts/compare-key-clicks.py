#!/usr/bin/env python3
"""Compare Marble with the downstrokes in an external mono, 48 kHz float WAV of VrHaB3f4ywE.

Optional offline analysis only. Requires NumPy, SciPy and Matplotlib. Writes
aggregate plots only. The synthesizer does not import this file or its input.
"""

import argparse
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
from scipy import ndimage, signal
from scipy.cluster.vq import kmeans2
from scipy.io import wavfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/key-clicks"
PLOTS = ROOT / "docs/images/key-sounds/reference"
RATE = 48000
MS = RATE // 1000
FREQ = np.fft.rfftfreq(8192, 1 / RATE)
THIRDS = [355, 447, 562, 708, 891, 1122, 1413, 1778, 2239, 2818, 3548, 4467, 5623, 7079, 8913, 11220, 14125]


def db(power):
    return 10 * np.log10(np.maximum(power, 1e-14))


def normalized(power):
    return power / power.sum(axis=-1, keepdims=True)


def spectrum(shots):
    return abs(np.fft.rfft(shots, 8192)) ** 2


def bands(power, edges):
    return np.stack([power[..., (FREQ >= lo) & (FREQ < hi)].sum(axis=-1)
                     for lo, hi in zip(edges, edges[1:])], axis=-1)


def high_pass(x, cutoff):
    return signal.sosfiltfilt(signal.butter(5, cutoff, "highpass", fs=RATE, output="sos"), x)


def onsets(x, threshold):
    # Find local 1 ms peaks, then backtrack to the first 0.25 ms window
    # within 22 dB of the local maximum. Ignore faint finger contacts.
    power = high_pass(x, 400) ** 2
    peaks = signal.find_peaks(db(ndimage.uniform_filter1d(power, MS)[::12]),
                              height=threshold, distance=28 * 4, prominence=12)[0]
    fine = ndimage.uniform_filter1d(power, 12)
    starts = []
    for peak in peaks * 12:
        start = max(0, peak - 7 * MS)
        local = fine[start:peak + MS]
        starts.append(start + np.argmax(local > local.max() * 10 ** -2.2))
    return np.array(starts)


def contacts(x, starts):
    return np.stack([x[i:i + 60 * MS] for i in starts.flat]).reshape(*starts.shape, 60 * MS)


def reference(path):
    rate, x = wavfile.read(path)
    if rate != RATE or x.ndim != 1 or x.dtype.kind != "f":
        raise ValueError("Expected a 48 kHz mono floating-point WAV")
    x = x.astype(float)
    hits = onsets(x, -34)
    # A final loud contact at 8.07 s has no equally clear partner.
    if len(hits) != 31:
        raise ValueError(f"Expected 31 strong contacts in this recording, found {len(hits)}")
    starts = hits[:-1].reshape(-1, 2)
    gaps = np.diff(starts).ravel() / MS
    shots = contacts(high_pass(x, 300), starts)
    edges = [0, 450, 550, 700, 900, 1200, 1500, 1900, 2200, 2500, 3200, 4000, 6000, 8000, 18000]
    profiles = bands(normalized(spectrum(shots)), edges).mean(axis=1)
    features = np.column_stack((np.sqrt(profiles), .3 * gaps / 100))
    body = profiles[:, :4].sum(axis=1)
    _, labels = kmeans2(features, features[[body.argmin(), body.argmax()]], minit="matrix")
    print("Down-to-down intervals (ms)", np.round(np.diff(starts[:, 0]) / MS, 1))
    for i, name in enumerate(("standard", "space")):
        match = labels == i
        print(name, "onsets (ms)", np.round(starts[match, 0] / MS, 1))
        yield name, shots[match], gaps[match]


def synthetic(name):
    shots = []
    for file in sorted((ASSETS / "marble").glob(f"{name}-*.wav")):
        rate, x = wavfile.read(file)
        assert rate == RATE
        shots.append(np.pad(x.astype(float) / 32768, (0, 60 * MS - len(x))))
    return np.stack(shots)


def pair_stats(label, shots, gaps):
    power = (shots ** 2).sum(axis=2)
    levels = db(power.sum(axis=1) / (40 * MS))
    up = db(power[:, 1] / power[:, 0])
    t95 = gaps + (np.cumsum(shots[:, 1] ** 2, axis=1) + power[:, :1] >
                  .95 * power.sum(axis=1, keepdims=True)).argmax(axis=1) / MS
    p = normalized(spectrum(shots).sum(axis=1))
    print(f"{label}   gap {gaps.mean():.2f} ± {gaps.std():.2f} ms, release {up.mean():+.2f} ± {up.std():.2f} dB,"
          f" level {levels.mean():.2f} ± {levels.std():.2f} dBFS, T95 {t95.mean():.2f} ms,"
          f" centroid {(p @ FREQ).mean():.0f} ± {(p @ FREQ).std():.0f} Hz, >2k {100*p[:, FREQ >= 2000].sum(1).mean():.1f}%")


def speaker_check(theme):
    speaker = signal.butter(4, 400, "highpass", fs=RATE, output="sos")
    losses, peaks, letters = [], [], []
    for file in (ASSETS / theme).glob("*.wav"):
        rate, x = wavfile.read(file)
        assert rate == RATE
        x = x.astype(float) / 32768
        filtered = signal.sosfilt(speaker, np.pad(x, (0, 30 * MS)))
        losses.append(db(np.dot(x, x) / np.dot(filtered, filtered)))
        peaks.append(db(np.max(x * x)))
        if file.stem.startswith("standard-"):
            letters.append(normalized(abs(np.fft.rfft(x, 32768)) ** 2))
    f = np.fft.rfftfreq(32768, 1 / RATE)
    power = np.mean(letters, axis=0)
    print(f"{theme}   worst 400 Hz speaker loss {max(losses):.2f} dB, peak {max(peaks):.2f} dBFS,"
          f" letter centroid {power @ f:.0f} Hz, >2k {100 * power[f >= 2000].sum():.2f}%")


def profile(shots):
    power = normalized(shots ** 2)
    t95 = (np.cumsum(power, axis=1) > .95).argmax(axis=1).mean() / MS
    attack = ndimage.uniform_filter1d(power, MS, axis=1, mode="constant").argmax(axis=1).mean() / MS
    rms = np.sqrt(power.reshape(len(power), -1, MS).sum(axis=2).mean(axis=0))
    p = normalized(spectrum(shots)).mean(axis=0)
    print(f"  attack {attack:.2f} ms, T95 {t95:.2f} ms, centroid {p @ FREQ:.0f} Hz")
    return p, rms


def plot(groups):
    ink, grey = "#13293d", "#4b6379"
    curves, axes = plt.subplots(2, len(groups), figsize=(11, 6), sharey="row")
    heat, panels = plt.subplots(2, len(groups), figsize=(11, 6), sharey=True)
    for fig, title, sub in (
        (curves, "Marble and the Hi75 press", "Mean power per contact   /   35 Hz smoothing for display   /   1 ms RMS"),
        (heat, "Marble and the Hi75 press", "Mean power per contact   /   4 ms Hann window   /   Each panel relative to its peak"),
    ):
        fig.subplots_adjust(left=.078, right=.978, top=.78, bottom=.14, hspace=.31, wspace=.13)
        fig.text(.078, .91, title, size=21, color=ink, weight="bold")
        fig.text(.078, .855, sub, size=11, color=grey)
    for col, (label, ref, synth) in enumerate(groups):
        spec, env = axes[:, col]
        for ax in (spec, panels[0, col]):
            ax.set_title(label, size=12, color=ink, weight="bold", loc="left", pad=10)
        for row, (samples, color, name) in enumerate(((ref, "#b34128", "Hi75"), (synth, "#087c7a", "Marble"))):
            p, rms = profile(samples)
            smoothed = ndimage.gaussian_filter1d(p, 6)
            spec.semilogx(FREQ, db(smoothed / smoothed.max()), color=color, label=name)
            env.plot(np.arange(len(rms)) + .5, db(rms ** 2), color=color)
            unit = samples / np.linalg.norm(samples, axis=1, keepdims=True)
            f, t, z = signal.stft(unit, RATE, nperseg=192, noverlap=180, nfft=1024)
            mean = (abs(z) ** 2).mean(0)
            panel = panels[row, col]
            mesh = panel.pcolormesh(t * 1000, f, db(mean / mean.max()), shading="auto", cmap="magma", vmin=-50, vmax=0)
            panel.set_yscale("log")
            panel.set_yticks([500, 1000, 2000, 4000, 8000], ["500", "1k", "2k", "4k", "8k"])
            panel.set_ylim(300, 12500)
            if col == 0:
                panel.set_ylabel(f"{name} (Hz)", color=ink)
            if row == 0:
                reference_bands, reference_rms = db(bands(p, THIRDS)), rms
        distance = np.sqrt(np.mean((reference_bands - db(bands(p, THIRDS))) ** 2))
        corr = np.corrcoef(reference_rms, rms)[0, 1]
        print(f"{label}   spectral distance {distance:.2f} dB, envelope r = {corr:.3f}")
        spec.set_xticks([400, 1000, 2000, 4000, 10000], ["400", "1k", "2k", "4k", "10k"])
        spec.set(xlim=(300, 14000), ylim=(-43, 2))
        env.set_ylim(-50, 0)
        for ax in (spec, env):
            ax.grid(axis="y", lw=.6, color="#d6e1e6")
            ax.set_facecolor("#f2f6f8")
        for ax in (env, *panels[:, col]):
            ax.set_xlim(0, 48)
            ax.set_xticks([0, 10, 20, 30, 40])
        for ax in (spec, env, *panels[:, col]):
            ax.tick_params(which="both", length=0, colors=grey, pad=5)
            for spine in ax.spines.values():
                spine.set_visible(False)
    axes[0, 0].set_ylabel("Relative power (dB)", color=ink)
    axes[1, 0].set_ylabel("RMS (dB re unit energy)", color=ink)
    axes[0, 0].legend(loc="lower left", frameon=False, fontsize=9)
    curves.text(.078, .035, "Top row   /   Frequency (Hz)                  Bottom row   /   Time from onset (ms)", color=grey)
    heat.text(.078, .035, "Time from onset (ms)", color=grey)
    heat.text(.53, .035, "Relative power (dB)", color=grey)
    bar = heat.colorbar(mesh, cax=heat.add_axes([.705, .044, .265, .018]), orientation="horizontal")
    bar.outline.set_visible(False)
    bar.ax.tick_params(length=0, colors=grey, labelsize=9)
    PLOTS.mkdir(parents=True, exist_ok=True)
    curves.savefig(PLOTS / "profiles.png", dpi=120)
    heat.savefig(PLOTS / "spectrograms.png", dpi=120)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=Path)
    groups = []
    for name, ref, gaps in reference(parser.parse_args().reference):
        pair_stats("Reference", ref, gaps)
        groups.append((name.capitalize(), ref[:, 0], synthetic(name)))
    for theme in ("marble", "creamy"):
        speaker_check(theme)
    plot(groups)
