# Whisper on the GPU and the NPU

**26 December update.** The timings below predate [two phone resets](power.md). For the private worker, lower power profile, safety gates and current per-model results, see [NPU worker validation](npu-validation.md).

Measured on 25 December 2026 on one phone: a Galaxy S24 Ultra (SM-S928B, Snapdragon 8 Gen 3, Adreno 750, Hexagon v75, 11 GB, Android 17). Hex runs the winner: **Whisper's encoder on the NPU, its decoder on the CPU**, with the model files it already downloads.

The phone was its owner's, in use and on battery, with its skin at 37–45 °C. The CPU's clock limit moved between about 1.7 and 3.4 GHz during the runs. Read CPU differences under a third as noise; the NPU's times barely moved.

## Results

`ess1k4`, 10.0 s of Spanish, four CPU threads unless said, ms. **Wall** is a fresh decoding state plus the decode with the model loaded, as a dictation pays it. **Load** is once per model load. Peak memory is the process's plus, after the +, what it shares with the NPU or GPU, in MiB.

| Model, where | Load | Encode | Decode | Wall | Peak memory |
|---|---:|---:|---:|---:|---:|
| small Q5_1, CPU as Hex builds it (`armv8-a`) | 150–570 | 4,365 | 374 | **4,828** | 346 |
| small Q5_1, CPU `armv8.2-a+dotprod+i8mm` | | | | 3,768–4,780 | 346 |
| small Q5_1, NPU + CPU | 333 | 166 | 702 | **958** | 213 + 149 |
| turbo Q5_0, CPU as Hex builds it | 310–717 | 43,637 | 653 | **44,384** | 722 |
| turbo Q5_0, CPU `armv8.2`, 4 / 6 threads | | | | 29,028 / 20,666 | 722 |
| turbo Q8_0, CPU `armv8.2`, 6 threads | 1,283 | 6,666 | 217 | 6,949 | 1,008 |
| turbo Q5_0, NPU + CPU | 317–937 | 582 | 234 | **880–940** | 190 + 550 |
| turbo Q5_0, all on the NPU | | | 1,116–1,135 | 1,751–2,223 | 95 + 843 |
| turbo Q8_0, Adreno through OpenCL + CPU | 31,500 | 4,414 | | 4,847 | 393 + 845 |
| turbo Q8_0, Adreno through Vulkan | 801 | 40,461 | 4,499 | 46,202, **garbage** | 1,002 + 1,178 |
| large-v3 Q5_0, CPU `armv8.2`, 6 threads | 1,277 | 29,750 | 2,156 | 32,147 | 1,487 |
| large-v3 Q5_0, NPU + CPU | 829–2,719 | 621–686 | 1,381–1,555 | **2,170–2,423** | 897 + 610 |
| large-v3 Q5_0, all on the NPU | | | 2,500 | 3,253–4,337 | 95 + 1,782 |

large-v3 on the CPU as Hex builds it wasn't run; from turbo's ratio it would take over a minute.

Word errors on the [40 clips](corpus.tsv) (285 words), one pass each:

| Model, where | es (37) | en (186) | de (33) | no (29) | All | Median wall |
|---|---:|---:|---:|---:|---:|---:|
| small, NPU, Hex's short window | 1 (2.7%) | 0 | 3 | 13 | 17 | 169 ms |
| small, CPU (Mac) | 1 (2.7%) | 0 | | | 14 | |
| turbo, NPU | 0 | 0 | 0 | 5 | 5 | 751 ms |
| turbo, CPU (Mac) | 0 | 0 | | | 6 | |
| large-v3, NPU | 0 | 0 | 1 | 3 | 4 | 1,746 ms |
| large-v3, CPU (Mac) | 0 | 0 | | | 4 | |

The full set wasn't run on the phone's CPU, which got too hot: the CPU rows are from the [Mac comparison](whisper-models.md). Two clips of 35 and 30 s, turbo on the NPU: 0 errors in 177 words, 2.7 and 3.0 s.

**In the app** (debug build, the keyboard's own loading, language choice and decoding, a WAV in place of the microphone):

| Clip | small | turbo | large-v3 |
|---|---:|---:|---:|
| 5.3 s Spanish | 326 | 932 | 2,282 |
| 5.3 s English | | 941 | 1,989 |
| 10.0 s Spanish | 620–638 | 1,153–1,157 | 3,628–3,785 |
| 11.1 s English | 505 | 966 | 2,712 |
| 28.2 s Spanish | 1,244 | 1,972 | 8,827 |
| 35.0 s Spanish, two windows | 3,836 | 2,951 | 11,894 |
| Load with the self-check, first in the process | 1,331 | 2,809 | 4,833 |

small on the CPU in the same app took 2,341–2,927 ms for the 5.3 s clip. The large-v3 runs were partly without pinned threads: the app was in the background and allowed only four cores. A dictation is made with the keyboard in front.

## What was chosen, and why

- **ggml-hexagon** (MIT), the NPU backend in ggml. It needs none of Qualcomm's SDK on the phone and reads Q5_0, Q5_1 and Q8_0 weights, so no download changes. It runs in an ordinary app through the public `libcdsprpc.so`.
- **The decoder stays on the CPU.** One token at a time, it took 27 ms a token on the NPU and 10 on the CPU for turbo; 60 against 34 for large-v3. More or fewer than four threads made large-v3 erratic (2.0–10.2 s).
- **`low_balanced` power mode**, the lowest profile measured: clocks between NOM and NOM+, where `high_performance` holds TURBO and above and burst pins the top. Encoding turbo took 582 ms with burst, 626 with `high_performance`, 635 sustained, 672 balanced and 752 with this; the runs in this file used `high_performance`. Every profile in this revision of ggml keeps the DSP awake, with HVX and HMX powered, for as long as the session is open, and on Hexagon v75 only the end of the process withdraws that ([llama.cpp #35320](https://github.com/ggml-org/llama.cpp/issues/35320), open). So a session lives and ends with its own process ([session.h](../app/src/main/cpp/npu/session.h)). Idle DSP battery drain wasn't measured.
- **whisper.cpp `c331e9c` with its own ggml and llama.cpp `b12974`'s DSP library**, whose hexagon sources are the same, file for file. A pair built from the newer llama.cpp `b13718` was no faster. Mixing the two fails every encode with `INVAL-PARAMS`, so they must be bumped together.

`whisper-encoder-device.patch` splits the model and makes three copies 2D, as ggml-hexagon converts F32 to F16 only between equal shapes; without it the first decode aborts. `ggml-hexagon-without-sdk.patch` builds the phone's side from Qualcomm's published FastRPC headers (BSD-3-Clause), with `npu/htp_iface.c` in place of the SDK's generated calls. The import check needed no exception.

## When the NPU fails

Each load encodes a made-up sound and compares 128 samples of the result with a CPU's ([self-check.h](../app/src/main/cpp/npu/self-check.h)). The likeness was 0.998 for small, 0.930 for turbo and 0.983 for large-v3; another model's output gave −0.08 to 0.16. Under 0.8 the model isn't used there. The encode also sets the graph up, which would cost the first dictation 0.4–1.8 s.

Acted out in the app: a failed load, a failed decode, a wrong self-check, ✕ and a native crash. The first three were written by the CPU from the same audio (2.9–3.0 s for 5.3 s of speech with small, once 18.8 s with the phone busy). ✕ took 0.9–1.1 s, as an encode under way finishes first. The crash was counted. In the harness, a DSP that stopped answering after 1, 3 or 40 replies ended the decode and freed the model without ending the process.

**If the NPU fails with turbo or large-v3 selected, that dictation runs on the CPU and takes as long as it did before: about 45 s for turbo.**

## What didn't work

- **Vulkan**, whisper.cpp at Hex's pin: crashes (SIGSEGV) in the first encode. At `c331e9c`: 46 s and "BAR BAR Wrong BAR…".
- **OpenCL** (ggml's Adreno kernels, `b13718`): right text, but five times the NPU's time, and 31.5 s to compile its kernels at the first start. It keeps them in a cache; a later start wasn’t timed.
- **Q8_0 with i8mm on the CPU**: turbo in 6.9 s, the best without the NPU, for a 52% larger download. Not used; it would help phones without v75.

## Not measured

**Qualcomm's own runtime (QNN)**, directly or under ONNX Runtime, LiteRT, ExecuTorch or WhisperKit. Qualcomm publishes about 187 ms for turbo's encoder and 4.4 ms a token for its decoder on this chip, which would be about a third of the time here. Its libraries come under a licence that binds on download and that Qualcomm can revoke, so nothing was downloaded. It would also need Hex's own decoding loop, language choice, prompts and timestamps, and an 84 MB runtime.

Also not measured: a real dictation through the microphone, battery use, and any other phone.

## Run it again

[accel.cpp](accel.cpp) is the harness. Build whisper.cpp for arm64 with the patches in `app/src/main/cpp`, then link it with `-DHEX_DECCPU`, `npu/driver.cpp`, `npu/htp_iface.c` and a stub made from `npu/libcdsprpc.c` (soname `libcdsprpc.so`). `-DHEX_NPU_FAULTS` on both adds `HEX_NPU_FAIL_AFTER` (a DSP that is gone) and `HEX_NPU_SILENT_AFTER` (one that never answers again): the run must print `kept`, as nothing shared with the DSP may be unmapped or freed after either. Neither has been run on a phone since the one-session rules were written. [npu-session-test.cpp](npu-session-test.cpp) runs those rules on the host.

```sh
export GGML_HEXAGON_LIBHTP_DIR=$PWD GGML_HEXAGON_POWER_MODE=high_performance   # the folder with libggml-htp-v75.so
./accel turbo-q5_0.bin 4 all.list gpu=1 deccpu=1 mask=fc                        # small adds window=app
```

[npu-reference.cpp](npu-reference.cpp) prints the self-check's rows on a CPU. In a debug build, [DictationFixture](../app/src/debug/java/com/hex/droid/DictationFixture.kt) dictates a WAV through the app:

```sh
adb shell "run-as com.hex.droid sh -c 'cat > cache/clip.wav'" < clip.wav
adb shell am broadcast --receiver-foreground -n com.hex.droid/com.hex.droid.DictationFixture --es wav clip.wav
adb logcat -s HexFixture
```
