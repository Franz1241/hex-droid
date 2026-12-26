#!/usr/bin/env python3
"""Report every keypress WAV and plot the first takes. Optional NumPy and Matplotlib."""
from pathlib import Path
import wave

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/key-clicks"
PLOTS = ROOT / "docs/images/key-sounds"
THEMES = {"marble": "Marble", "marble-dry": "Marble (dry)", "marble-ring": "Marble (ring)", "creamy": "Creamy",
          "soft": "Soft tap", "clicky": "Clicky", "classic": "Classic"}
ROLES = ("standard", "delete", "space", "return")
RATE = 48000
INK, MUTED, TEAL = "#13293d", "#4b6379", "#087c7a"


def db(x):
    return 20 * np.log10(np.maximum(x, 1e-8))


def measure(path):
    with wave.open(str(path)) as wav:
        assert (wav.getnchannels(), wav.getsampwidth(), wav.getframerate()) == (1, 2, RATE)
        x = np.frombuffer(wav.readframes(wav.getnframes()), "<i2") / 32768.
    f = np.fft.rfftfreq(16384, 1 / RATE)
    power = abs(np.fft.rfft(x, 16384)) ** 2
    power[1:-1] *= 2
    power *= 100 / power.sum()
    body = power[(f >= 250) & (f < 900)].sum()
    mid = power[(f >= 400) & (f < 900)].sum()
    top = power[f >= 2000].sum()
    energy = np.dot(x, x)
    t90, t95 = np.searchsorted(np.cumsum(x*x), np.array([.9, .95]) * energy) / 48
    attack = np.convolve(x*x, np.ones(48), "same").argmax() / 48
    tail = 100 * np.dot(x[384:], x[384:]) / energy
    late = 100 * np.dot(x[960:], x[960:]) / energy
    peak = abs(x).argmax()
    clipped = np.count_nonzero(abs(x) >= 32767/32768)
    print(f"{path.parent.name:11} {path.stem:12} {len(x)/48:5.1f} {db(abs(x[peak])):5.1f} "
          f"{db(np.sqrt(np.mean(x*x))):5.1f} {peak/48:5.2f} {t90:5.2f} {f[power.argmax()]:5.0f} "
          f"{body:5.1f} {mid:5.1f} {top:5.1f} {100*x.mean():7.4f} {clipped} "
          f"{attack:5.2f} {t95:5.2f} {power @ f / 100:5.0f} {db(np.sqrt(energy / 1920)):6.2f} {tail:6.2f} {late:6.2f}")
    return x, body, t90


def plot(folder, title):
    limit = {"marble-dry": 12, "marble": 40}.get(folder, 70)
    fig, axes = plt.subplots(2, 4, figsize=(13, 6.2), height_ratios=(1, 1.65))
    fig.subplots_adjust(left=.07, right=.976, top=.744, bottom=.165, wspace=.10, hspace=.13)
    fig.text(.07, .907, title, size=23, color=INK, weight="bold")
    fig.text(.07, .855, "First takes   /   1 ms RMS envelope and 6 ms Hann spectrogram   /   "
             "Dashed line marks 90% of the strike’s energy", size=11, color=MUTED)
    for col, role in enumerate(ROLES):
        files = sorted((ASSETS / folder).glob(f"{role}-*.wav"))
        (x, body, t90), *_ = [measure(p) for p in files]
        env, spec = axes[:, col]
        env.set_title(f"{role.capitalize()}  ·  {len(x)/48:.3g} ms", color=INK, weight="bold", size=12,
                      loc="left", pad=23)
        env.text(0, 1.065, f"{body:.1f}% in 250–900 Hz", color=MUTED, size=10, transform=env.transAxes)
        rms = db(np.sqrt(np.convolve(x*x, np.ones(48)/48, "same")))
        t = np.arange(len(x)) / 48
        env.set_facecolor("#f2f6f8")
        env.set_ylim(-65, 0)
        env.set_yticks([-60, -40, -20, 0])
        env.grid(axis="y", color="#d6e1e6", lw=.7)
        env.fill_between(t, -65, rms, color="#a7d9d4", alpha=.8)
        env.plot(t, rms, color=TEAL, lw=1.5)
        env.axvline(t90, color="#b34128", lw=1, ls=(0, (3, 2)))
        env.text(.96, .8, f"{t90:.1f} ms", ha="right", color="#a0371c", size=10, transform=env.transAxes)
        env.tick_params(labelbottom=False)
        # Zero padding interpolates the display. The effective time resolution is the window length.
        window = np.hanning(288)
        padded = np.pad(x, (144, 144 + limit * 48 - len(x)))
        frames = np.lib.stride_tricks.sliding_window_view(padded, len(window))[::12]
        spectrum = db(abs(np.fft.rfft(frames * window, 2048)) * 2 / window.sum())
        freqs = np.fft.rfftfreq(2048, 1 / RATE)
        heat = spec.pcolormesh(np.arange(len(frames))/4, freqs, spectrum.T, shading="nearest",
                               cmap="magma", vmin=-75, vmax=-12)
        spec.set_yscale("log")
        spec.set_ylim(180, 12000)
        spec.set_yticks([250, 500, 1000, 2000, 4000, 8000], ["250", "500", "1k", "2k", "4k", "8k"])
        spec.set_xlabel("Time (ms)", color=MUTED, fontsize=10)
        for axis in (env, spec):
            axis.set_xlim(0, limit)
            axis.set_xticks(range(0, limit, {12: 3, 40: 10}.get(limit, 20)))
            axis.tick_params(which="both", length=0, labelsize=9, colors=MUTED, pad=5, labelleft=(col == 0))
            for spine in axis.spines.values():
                spine.set_visible(False)
    axes[0, 0].set_ylabel("Level (dBFS)", color=MUTED, size=10)
    axes[1, 0].set_ylabel("Frequency (Hz)", color=MUTED, size=10)
    fig.text(.07, .046, "Spectrum (dBFS)", color=MUTED, size=10)
    bar = fig.colorbar(heat, cax=fig.add_axes([.185, .047, .35, .017]), orientation="horizontal",
                       ticks=[-75, -60, -45, -30, -12])
    bar.outline.set_visible(False)
    bar.ax.tick_params(colors=MUTED, labelsize=8, length=0)
    fig.text(.976, .046, "48 kHz   /   16-bit mono   /   Original WAV levels", ha="right", size=10, color=MUTED)
    fig.savefig(PLOTS / (folder + ".png"), dpi=125)
    plt.close(fig)


if __name__ == "__main__":
    PLOTS.mkdir(parents=True, exist_ok=True)
    print("theme       key             ms  peak   RMS  peakT   T90   Hz   body  mid  >2k   DC(%) clip "
          "attack T95 centroid E40dB >8ms% >20ms%")
    for folder, title in THEMES.items():
        plot(folder, title)
