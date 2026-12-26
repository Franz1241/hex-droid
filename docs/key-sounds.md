# Keypress sounds

**Marble** is the default, a single tap with a short resonant decay. Saved values `marble` and `marble-short` still select it, as does an unknown value. **Marble (dry)** keeps the previous 12 ms tap byte-for-byte. **Marble (ring)** gives the same five partials more time to fade. **System** asks Android for the device’s own key effects. The seven bundled themes contain 112 original [synthesised WAVs](../scripts/build-key-clicks.py), all 48 kHz mono 16-bit PCM. No recordings or sound packs are inputs to the generator.

Nobody auditioned this revision. These are digital measurements. No app was installed or launched on the phone, and no sound or haptic was triggered for this analysis.

## What the Galaxy plays

On this Galaxy S24 Ultra (SM-S928B, Android 17), the framework’s default audio asset map assigns all four public `FX_KEYPRESS_*` effects to `TW_SIP`. `dumpsys audio` confirmed that Android loaded it. General touch feedback uses `TW_Touch`. The four files named `KeypressStandard`, `KeypressDelete`, `KeypressSpacebar` and `KeypressReturn` are present but unmapped here. Their durations are 101, 169, 279 and 364 ms. The two additional SIP files below illustrate Samsung’s per-key voicing. Whether Samsung Keyboard itself requests private effects is unverified.

| Sound | File ms | Attack ms | T95 ms | T99 ms | Energy after 8 ms | After 20 ms | Centroid Hz | Level dBFS |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Galaxy keyboard · TW_SIP | 85 | 4.46 | 5.35 | 5.69 | 0.17% | — | 1,960 | −23.53 |
| Old Marble · press and release, letters | 149.5 | 0.80¹ | 108.06 | 122.16 | 52.42% | — | 1,855 | −22.75 |
| Old Marble (short) · letters | 48 | 0.80 | 11.41 | 31.56 | 8.22% | — | 1,903 | −22.75 |
| Marble (dry) · previous letters | 11.97 | 4.49 | 5.32 | 5.70 | 0.17% | 0% | 1,889 | −23.53 |
| **Marble · letters** | **39.97** | **4.49** | **5.44** | **10.64** | **2.77%** | **0.05%** | **1,888** | **−23.53** |
| Marble (ring) · letters | 65.97 | 4.49 | 8.76 | 18.18 | 6.95% | 0.75% | 1,885 | −23.53 |
| Marble · Delete | 40 | 2.52 | 5.03 | 12.30 | 2.64% | 0.23% | 2,199 | −23.53 |
| Marble · Space | 40 | 4.44 | 5.71 | 12.04 | 3.30% | 0.14% | 1,342 | −23.53 |
| Marble · Return | 39.98 | 4.31 | 5.34 | 11.49 | 2.92% | 0.09% | 1,616 | −23.53 |
| Marble (dry) · Delete | 12 | 2.52 | 3.16 | 3.52 | <0.01% | 0% | 2,201 | −23.53 |
| Marble (dry) · Space | 12 | 4.44 | 5.51 | 6.30 | 0.20% | 0% | 1,342 | −23.53 |
| Marble (dry) · Return | 11.98 | 4.31 | 5.23 | 5.76 | 0.16% | 0% | 1,614 | −23.53 |
| Marble (ring) · Delete | 66 | 2.52 | 9.65 | 21.09 | 6.92% | 1.23% | 2,196 | −23.53 |
| Marble (ring) · Space | 66 | 4.44 | 9.70 | 21.16 | 7.12% | 1.18% | 1,335 | −23.53 |
| Marble (ring) · Return | 65.98 | 4.31 | 9.68 | 20.18 | 7.19% | 1.00% | 1,610 | −23.53 |
| Galaxy touch · TW_Touch | 15 | 1.58 | 4.33 | 7.27 | 0.72% | 0% | 2,346 | −29.52 |
| Galaxy · S_SIP_Backspace | 85 | 2.33 | 3.06 | 4.21 | 0.14% | — | 2,376 | −24.33 |
| Galaxy · SIP_Modifier | 85 | 5.33 | 6.42 | 6.79 | 0.29% | — | 1,607 | −23.70 |

Attack is the centre of the loudest 1 ms RMS window from file start. ¹For the old pair, attack describes the first impact only. T95 and T99 mark cumulative energy. Level is 10 log₁₀ of total squared amplitude divided by the number of samples in 40 ms, before the slider. This makes different amounts of padding comparable. For stereo, average the channel powers. Centroid weights frequencies by whole-file FFT power. Marble rows average the four takes. Dashes indicate unavailable measurements.

The Galaxy files were decoded at their native rates outside the repository. Only measurements and the aggregate plot are retained here. TW_SIP has less than 1% of its energy left at 6 ms and 0.17% at 8 ms. That bounds the energy after 20 ms at 0.17%. No per-band decay or exact 20 ms value was recorded. In the historical plot below, the 12 ms Marble trace is now called Marble (dry).

![The 12 ms dry press tracks the Galaxy keyboard envelope and keeps more body around 760 Hz. The old short press has two late peaks.](images/key-sounds/galaxy.png)

## How the three taps differ

The old short press modelled a microphone recording with reflections around 9 and 11.5 ms and a diffuse tail through 48 ms. It also synthesised filtered noise. The 4–12 kHz band accounted for 1.12% of a letter, close to Samsung’s 0.85%, but 7.64% of Space. The dry revision removed the room, noise and separate release. The owner found the attack closer to the phone but the ending too muted.

All three versions use five modes at 760, 1,680, 1,980, 2,240 and 2,820 Hz. They meet at the crest of a raised cosine. Space keeps a low resonance near 690 Hz, Delete peaks earlier and Return has more weight below 1 kHz than a letter. The four takes vary pitch by at most 1.1%, rise by 2% and decay by 3%. The 4–12 kHz band stays below 0.01% for all 48 files. The new default puts 96.0% of a letter’s energy in 1–3 kHz, compared with 95.9% for dry, 78.3% for the old short press and 98.2% for TW_SIP.

After 5 ms, Marble and Marble (ring) blend the dry envelope into five exponential decays over 0.55–1.10 ms. The phases run continuously, with no delayed copy, noise, room response or second contact. The low mode’s amplitude time constant is 2.5 times the highest mode’s. A raised cosine fades the last 6 ms to zero. A tapered correction over 5–15 ms makes the quantised samples sum to exactly zero without changing either end.

For default letters, Space and Return, the new tail uses the energy of the old decay. The first 240 samples match dry exactly. Dry Delete spends over 99% of its energy by 5 ms, so its longer tail needs a 0.20–0.21 dB trim across the whole tap. Ring takes need 0.13–0.49 dB of trim. These trims preserve the attack shape and keep every file at −23.53 dBFS. Across all voices, Marble has 2.17–3.96% left at 8 ms and at most 0.25% at 20 ms. Ring has 6.56–7.44% and at most 1.32%, respectively.

A fourth-order 400 Hz Butterworth high pass cost at most 0.04 dB on the dry revision and 4.32 dB on Creamy. That was a rough bass-loss check. The Galaxy speaker and chassis response remain unmeasured.

## Playback and timing

- **Level and placement.** The Galaxy’s framework specifies −6 dB for default system effects. On that basis the keyboard effect would measure −29.53 dBFS and the general touch effect −35.52 dBFS before device volume. Old short letters at 70% averaged −31.75 dBFS before random gain, with a 1.76 dB standard deviation across takes. They were quieter than the keyboard reference and louder than general touch. The new default is 80% (−6 dB, about 0.501 linear), matching the keyboard. Saved percentages and the old volume lab’s 50% fallback survive. Left and right were already equal. The Galaxy keyboard file’s channels correlate at 1.00.
- **System.** [AudioManager’s explicit-volume overload](https://developer.android.com/reference/android/media/AudioManager#playSoundEffect(int,%20float)) accepts a raw scalar. [AudioService](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/audio/AudioService.java) truncates it to thousandths and [SoundEffectsHelper](https://github.com/aosp-mirror/platform_frameworks_base/blob/master/services/core/java/com/android/server/audio/SoundEffectsHelper.java) divides by 1,000 before playback. Both players use the same logarithmic slider. A negative value would request the system default and bypass that curve. Hex checks its switch and normal ringer mode before both live taps and previews. Android still controls routing, system volume and interruptions. System has no packaged sounds or app-owned pool.
- **Mixer.** The Galaxy fast speaker output reported 48 kHz, 192 frames (4 ms) and 8.83 ms measured warm-up in one idle mixer snapshot. This is neither an app latency measurement nor evidence of a continuously warm output. [SoundPool requests low latency internally](https://github.com/aosp-mirror/platform_frameworks_base/blob/master/media/jni/soundpool/StreamManager.cpp). Its [static track rate](https://github.com/aosp-mirror/platform_frameworks_base/blob/master/media/jni/soundpool/Stream.cpp) includes playback speed. Previous 0.97–1.03× jitter asked for 46,560–49,440 Hz. The [fast mixer](https://source.android.com/docs/core/audio/latency/design) does no per-track resampling. The new player uses 1×, four streams instead of eight and equal channel gains. It reads `PROPERTY_OUTPUT_SAMPLE_RATE` when loading. For a different reported rate in 32–96 kHz it interpolates once into an in-memory WAV, falling back to the original asset if needed. Android decides actual fast-track admission.
- **Overlapping taps.** Even Ring ends 34 ms before the next tap at ten keys per second. For tighter clusters, an unscaled dry Delete peaks at 0.7015, so two coincident attacks could clip. In the three Marble banks the player limits only the incoming gain, keeping up to four simultaneous gains within 1.4 while attacks overlap. The measured worst-case bound is 0.983 of full scale. After 12 ms every sample is below 0.065, so a tail needs only 0.1 of the gain budget. The player treats each tap as an attack for 16 ms to allow one extra 4 ms mixer block. It never delays playback. At gaps of 16 ms or more, every tap gets the full slider setting. This is a host-side bound on the requested mix. Actual device scheduling remains untested.
- **First tap.** The IME starts loading the selected bank at creation. When keys appear, a single zero-gain play primes the next ordinary take without consuming it. Hiding the keyboard cancels pending warm-up. There is no keep-alive loop. Key presses during loading are dropped to avoid a late echo. Every bundled WAV starts on a nonzero sample. The old one or two zero samples cost at most 0.042 ms.
- **Touch-down.** `KeyCap.dispatchTouchEvent` already called sound and then `Tap.Press` consecutively on the UI thread before key handling. The loader now prepares shuffled take order and modifier mapping, and configuration caches volumes. No randomisation, preference read or delayed callback precedes the sound request in the player. There is no added haptic offset. Physical alignment and first-tap latency still need a phone test. Picker taps are 105 ms apart.

## Mechanical pitch reference

The reference is [Creamy keyboard asmr](https://youtube.com/shorts/VrHaB3f4ywE) by **creamysoundsasmr**. The owner identified the physical keyboard as a **LEOBOG Hi75**. The description repeats the title and gives no switch or keycap specifications. We analysed the 9.87 s Opus track outside the repository. Only measurements and aggregate plots are retained here.

### What the recording shows

The spectrogram showed low background rumble and occasional handling sounds, with no clear music or speech. A zero-phase 300 Hz high pass reduced the rumble, including some real low-frequency movement from Space. For onset detection a separate 400 Hz high pass preceded 1 ms RMS peaks above −34 dBFS, at least 28 ms apart. We backtracked up to 7 ms to a 0.25 ms window within 22 dB of the local peak. Of 31 strong impacts, 30 formed clear pairs. The last at 8.07 s had an ambiguous partner and was excluded. Down-to-down intervals ranged from 303 to 1,016 ms with a median of 451 ms.

Two-cluster k-means used the square roots of 14 band energy fractions averaged across each pair, plus the gap between impacts. Video frames confirmed the separation with high confidence. Twelve presses were on ordinary keys and three thumb presses on Space started at 2.629, 4.957 and 6.326 s. The small Space group limits estimates of its variability. Neither Delete nor Return was identifiable.

| Measured contact | Main peaks in Hz (dB below strongest) | Main peak width | Early amplitude decay | Above 2 kHz |
|---|---|---:|---:|---:|
| Letter down | 785 (−4.5), 1,751 (−0.8), 1,980 (0), 2,185 (−2.9), 3,076 (−9.4) | 604 Hz | 2.0 ms | 38.9% |
| Letter up | 662 (−3.1), 1,652 (−2.5), 1,974 (0), 2,625 (−8.9) | 500 Hz | 2.7 ms | 34.2% |
| Space down | 656 (0), 1,646 (−9.9), 1,898 (−10.9), 4,201 (−14.4), 5,683 (−16.6) | 313 Hz | 1.5 ms | 16.0% |
| Space up | 656 (0), 1,910 (−15.5), 4,605 (−17.4), 5,724 (−17.9) | 266 Hz | 1.5 ms | 11.8% |

Widths are approximate half-prominence widths in the mean power spectrum after Gaussian smoothing (35 Hz standard deviation). Early decay is an exponential fit from peak to 6 ms in the dominant band, 1.2–2.45 kHz for letters and 0.4–1.15 kHz for Space. Roughly 86–89% of each contact's energy arrives in 4 ms. Weaker reflections around 9 and 11.5 ms precede a diffuse tail. A broad 4–12 kHz burst peaks within the first millisecond and falls with an estimated 2–2.5 ms amplitude time constant. Space has a pronounced 4–6 kHz rattle. The spectrum alone cannot uniquely separate noise from overlapping resonances.

**Why Creamy missed the target.** The reference letter pair has a 1,884 Hz power centroid and 37.1% of its energy above 2 kHz, compared with 564 Hz and 0.69% for Creamy. The Hi75 release follows 101 ms later at just 0.37 dB below the press on average, while Creamy folds a faint rebound into the first 16–20 ms. Even the deeper Space resonates near 656 Hz in the clip, more than twice Creamy's nominal 292 Hz.

The default press keeps the Hi75 letter and Space power centroids close to the recording (1,902 → 1,888 Hz and 1,352 → 1,342 Hz). Its shorter decay and lower treble contribution are deliberate. The original downstroke envelopes reached 95% energy at 11.33 and 12.81 ms respectively.

Historical comparison with the 12 ms dry press · [Averaged downstroke spectra and envelopes](images/key-sounds/reference/profiles.png) · [Averaged spectrograms](images/key-sounds/reference/spectrograms.png)

## Original clicks

Classic take zero preserves every sample after the original initial zero frame. The table describes the originals before trimming and playback gain. T90 is the time by which 90% of the energy has played.

| Original | Length | Peak time | T90 | RMS | Strongest frequency | 250–900 Hz | Above 2 kHz | DC (% full scale) |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Ordinary | 23.7 ms | 0.54 ms | 3.67 ms | −19.7 dBFS | 1,383 Hz | 1.0% | 26.9% | 0.052% |
| Delete | 29.8 ms | 0.40 ms | 5.08 ms | −20.1 dBFS | 1,799 Hz | 0.4% | 26.1% | 0.033% |
| Space | 37.1 ms | 0.96 ms | 4.17 ms | −18.8 dBFS | 759 Hz | 72.2% | 10.0% | 0.334% |
| Return | 39.5 ms | 0.85 ms | 9.56 ms | −16.9 dBFS | 981 Hz | 17.3% | 18.4% | 0.231% |

Every original peaked at −0.92 dBFS without clipping. DC was small. Letters and Delete packed most of the strike into a few milliseconds, with exposed high resonances and a burst of unfiltered noise. That combination can sound thin and sharp. Return carried about 5 dB more energy per strike than a letter. Reusing the same waveform every time made those differences conspicuous.

## Seven bundled designs

The plots show take zero on common level scales. The time axes span 12 ms for dry, 40 ms for Marble and 70 ms for the others. Percentages below cover **all four takes of every key**, from the squared magnitude of a whole-file FFT. The 400–900 Hz band is a check for useful body if a small speaker loses the bass.

| Theme and plots | Length | Dominant peaks | 250–900 Hz | 400–900 Hz | Above 2 kHz |
|---|---:|---:|---:|---:|---:|
| [Marble](images/key-sounds/marble.png) | 40 ms | 683–2,238 Hz | 0.9–36% | 0.9–36% | 6.4–78% |
| [Marble (ring)](images/key-sounds/marble-ring.png) | 66 ms | 683–2,238 Hz | 1.0–36% | 1.0–36% | 6.4–78% |
| [Marble (dry)](images/key-sounds/marble-dry.png) | 12 ms | 686–2,247 Hz | 0.8–36% | 0.8–36% | 5.5–79% |
| [Creamy](images/key-sounds/creamy.png) | 43–69 ms | 287–437 Hz | 81–95% | 31–81% | 0.3–2.3% |
| [Soft tap](images/key-sounds/soft.png) | 22–32 ms | 507–656 Hz | 50–83% | 49–82% | 0.6–2.9% |
| [Clicky](images/key-sounds/clicky.png) | 37–55 ms | 451–817 Hz | 29–66% | 29–64% | 18–36% |
| [Classic](images/key-sounds/classic.png) | 24–40 ms | 753–1,802 Hz | 0.4–75% | 0.3–73% | 10–28% |

**Creamy** models a lubricated linear switch with a thick cap and damped mount. [Gateron](https://www.gateron.com/blog/detail/mechanical-keyboard-switch) describes lubrication and friction, [Wooting](https://wooting.io/ja/post/how-to-silence-and-sound-dampen-your-mechanical-keyboard) covers PBT, mounting and foam, and [Keyslam’s measurements](https://keyslam.com/keyboard-sound-test/) show how little treble some deep boards produce. We moved the weight up from the deepest bass for phones. Five inharmonic modes, filtered contact noise and a faint tick rise over 1.9 ms. Higher modes fade faster. A soft rebound is baked in at 16–20 ms. Space adds two quiet stabiliser contacts, Delete damps faster and Return sustains more body.

**Soft tap** takes its shorter, flatter Delete and lower modifier pitch from [descriptions of the iOS keyboard](https://www.idownloadblog.com/2016/09/13/100-best-new-ios-10-features/). Shift and layout keys share Space. **Clicky** separates a bright [switch click](https://www.rtings.com/keyboard-switch/reviews/best/clicky) from bottom-out by 8–10 ms. **Classic** keeps the original two resonances and rebound.

Each voice cycles through four shuffled takes without repeating across cycles. Marble targets −23.53 dBFS per 40 ms for all four voices. Creamy, Soft tap, Clicky and Classic target −22, −24, −23 and about −23 dBFS respectively. Classic uses per-key playback trims.

## Tuning

Edit `MARBLE` and `MARBLE_MODES` in [build-key-clicks.py](../scripts/build-key-clicks.py). To deepen the tap, raise the first weight or lower `pitch`. To soften it, reduce the upper weights. Adjust `attack_ms` to move the crest and `decay_ms` to change the initial decay. Tune `tail_ms` and `ring_ms` to control sustain. Check `blend_ms` for the transition and `ring_gain` for the longer alternative. Recheck energy after 8 and 20 ms and the mixer peak bounds after tuning. The earlier designs use `THEMES` with key tuples in (Hz, decay ms, file ms) order.

Run `python3 scripts/build-key-clicks.py` to regenerate and add `--check` to compare SHA-256 hashes without writing. Both use Python 3.9+ and the standard library. [plot-key-clicks.py](../scripts/plot-key-clicks.py) needs NumPy and Matplotlib. Run it to print measurements for all 112 WAVs and refresh the theme plots. After an intentional change, update the affected bank hash in `KeyClickTest` using the concatenated WAVs in standard, Delete, Space, Return order, takes 0–3 for each.

To reproduce the Hi75 comparison, run `python3 scripts/compare-key-clicks.py /path/outside/repo/clip.wav` with NumPy, SciPy and Matplotlib. The [analysis script](../scripts/compare-key-clicks.py) expects the specified Short decoded to mono 48 kHz floating-point PCM. Only the analysis step needs that external file.
