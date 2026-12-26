# Whisper NPU worker validation

26 December 2026. Samsung Galaxy S24 Ultra SM-S928B, Snapdragon 8 Gen 3, Hexagon v75, Android 17. The [two earlier resets](power.md) happened with the original in-process backend. No kernel trace established their cause. These tests exercise a private worker and a different power profile. Passing them cannot rule out a driver or firmware reset.

## How this works

The keyboard, Quick Settings, recognition requests and Diagnostics share one serialized model client. A private bound Android service hosts the entire accelerated Whisper context in `:npu`. Keeping the CPU decoder there avoids copying encoder output or sharing native pointers. [SharedMemory](https://developer.android.com/reference/android/os/SharedMemory) carries at most 60 s of 16 kHz mono PCM16, with the writer unmapped before read-only handoff. AIDL returns text, language selection and numeric timings. No audio, prompts or transcripts are logged. The recorder is never sent to the worker.

A process-wide state machine and an exclusive file lock guard one session. A second open never enters the driver. Losing the owner, unbinding, failure, the 75 s per-call watchdog, model switches, trims and idle expiry retire the process with SIGKILL. The native side never closes and reopens a session or releases buffers to a DSP that might still be working. The v75 power vote lasts for the process lifetime. The new profile is `low_balanced`. This lowers the clock floor, while sleep and accelerator power remain concerns. Allow 75 s after preparing for a recording and 15 s after decode. A worker death fails the current attempt and sends the same recording to the same model on CPU.

The client commits the model ID and boot count before work. A phone restart during work disables that model, including across app updates. The client checks for any unfinished call. Both processes check heat, battery and RAM before driver work. Thermal status must be below 2 and battery temperature at most 40 °C. Unknown readings or Android low memory block the NPU. Standard, High and Maximum reserve 512, 1280 and 2304 MiB respectively above Android’s low-memory threshold, crediting resident weights. The ordinary CPU model safety checks still apply.

## Method

* The debug APK included two synthetic WAVs as debug-only assets, 16 kHz mono PCM16. `npu-validation.wav` was the first 10 s of Spanish `ess1k4` (SHA-256 `f283b07e1f7d90a3e9b512e858a4d3670dd3c8cbdf6a5fa632c7b0b807d6f86c`). `npu-validation-long.wav` was the first 30 s of English `en30s3k12` (`617fc9ee0c1df7d38f312569c9b388577ddd30435300a5109a56eee7c9e81b44`). Use a debug asset overlay to reproduce. The fixture chooses Polished style and a fixed spoken language. No playback, text injection, cloud, system changes or saved model selection changes.
* Standard and Maximum were already installed in the new app. High was copied as a temporary file via debug `run-as`, SHA-256 checked on both ends and renamed in the app’s model store. The normal client verifies model files before loading. No catalogue, prompt or quantisation changes.
* Use [the host script](npu-validation.py) with `--serial SERIAL --model small --through mic --live-mic` only with consent to show the brief microphone test. The default stops after 10 s. High requires `--model large-v3-turbo --allow large-v3-turbo`. Maximum requires `--model large-v3 --allow large-v3-turbo --allow large-v3`. Each needs explicit authorization and a full pass for every smaller model on the same build and boot. Run one at a time. A drop or restart ends phone work without retry. Host logs are line-buffered in `/tmp/hex-npu-work`, named by the run timestamps below.
* Load only tests session open and allocation. The self-check maps weights, runs a synthetic encode and decodes one token. Separate fresh workers then decode 10 s and 30 s. Each of 20 new workers decodes 10 s, receives the same release request as an IME trim and must disappear before the next trial. This exercises rapid turnover. A separate Standard trial waited for actual idle expiry. Switching starts with Standard → bundled CPU Tiny → Standard, then High → Standard → High and finally Maximum → Standard → High → Maximum, so each larger model waits for the previous gate. The last test opens the real AudioRecord source in a visible debug activity and checks that Android has not silenced it. No microphone samples are read. Only the synthetic 10 s clip is decoded.
* The script waits for a hidden keyboard, idle microphone and cool phone, plus an awake, unlocked display for the final stage. Large models have extra battery headroom and longer gaps between cycles. It streams all logcat buffers, retaining fixture and driver events. It watches for driver faults, session count, power mode, self-check drift, slow encodes, worker PID reuse, post-decode shared bytes, native state, crash records and boot changes. The known vendor startup probes were present even on healthy Standard runs (file watchers, open_shell 0xd, method 3 0x80000414). These are distinct from HexNpu errors.

### Reproducing the fixture APK

Prepare the [synthetic long clips](README.md#long-clips-and-the-encoder-window) in `wavs/` first. Run this from the project root using the project JDK and Android SDK. The temporary directory keeps synthetic test data out of the shipped APK.

```sh
work=$(mktemp -d)
mkdir "$work/assets"
python3 - "$work/assets" <<'PY'
from pathlib import Path
import sys, wave
for src, name, seconds in [('ess1k4', 'npu-validation', 10), ('en30s3k12', 'npu-validation-long', 30)]:
    with wave.open(f'wavs/{src}.wav') as w:
        assert (w.getnchannels(), w.getsampwidth(), w.getframerate()) == (1, 2, 16000)
        frames = w.readframes(seconds * 16000)
    with wave.open(str(Path(sys.argv[1]) / (name + '.wav')), 'wb') as w:
        w.setparams((1, 2, 16000, 0, 'NONE', 'not compressed'))
        w.writeframes(frames.ljust(seconds * 32000, b'\0'))
PY
shasum -a 256 "$work"/assets/*.wav
cat >"$work/fixture.gradle" <<GRADLE
allprojects {
    afterEvaluate { project ->
        if (project.path == ':app') {
            project.android.sourceSets.getByName('debug').assets.srcDir(new File('$work/assets'))
        }
    }
}
GRADLE
./gradlew --console=plain -I "$work/fixture.gradle" :app:assembleDebug
```

Check the hashes, Gradle status, serial and phone conditions before an authorized debug install. Use a non-debuggable Droid build after testing.

## Results

Times sum preparation and decode from the fixture. Preparation includes process start, bind, loading and the mandatory self-check. Verification is cached after first use in the client. Normal dictation can overlap preparation with recording. Wall times exclude the host monitor, shell dispatch, idle interval and cooldown. These are synthetic trials in a background receiver, except the visible microphone stage. They verify the backend and nonempty output. They do not measure word errors or reproduce a real keyboard dictation.

| Model | 10 s preparation + decode = total (s) | 30 s preparation + decode = total (s) | Check / 1000 | After each check and decode (bytes) |
|---|---|---|---:|---:|
| Standard | 1.189 + 1.039 = **2.228** | 1.512 + 1.812 = **3.324** | 998 | 91,676,672 |
| High | 2.390 + 1.273 = **3.663** | 2.362 + 1.568 = **3.930** | 930 | 470,401,024 |
| Maximum | 3.638 + 4.100 = **7.738** | 3.628 + 5.824 = **9.452** | 983 | 533,622,784 |

The old Standard [in-process test](power.md) recorded 0.713 s to load and 0.487 s to decode the same 10 s sample. The new worker took 1.039 s for the first decode above. In an earlier smoke test it took 2.022 s warm, then 0.801 s after a fresh 0.936 s start. Scheduling, heat, power profile and foreground status can all vary. This was not a controlled measurement of IPC overhead.

The Standard smoke test let the real 15 s idle timeout expire. Worker DMA dropped from 149.64 MiB during decode to 90.10 MiB with only weights and queue, then the PID disappeared. The keyboard process survived with zero system DMA buffers. The smoke script stopped before dispatching another trim because the owner opened the keyboard. In a separate deliberate worker death just before native decode, the same client PID retried Standard on CPU (5.546 s including CPU reload, refusal Failed). No lost-DSP fault was injected on the phone.

Peak memory comes from smaps_rollup and unique system DMA-BUF inodes in the two processes’ fdinfo. PSS can share pages and the samples can miss peaks. The IME figures include the app UI, including the Tiny CPU switch during the Standard test. The worker figures exclude the smaller models used in switch tests. After teardown there was no worker PID and client DMA was zero. These are process observations, not a kernel trace of FastRPC retirement.

| 20 fresh 10 s runs | Median prepare / decode (s) | Median total (range, s) | Encoder range (ms) | Peak PSS client / worker (MiB) | Peak worker DMA (MiB) |
|---|---|---|---|---|---:|
| Standard | 1.285 / 1.081 | 2.328 (1.986–2.742) | 183–287 | 137 / 288 | 150 |
| High | 3.298 / 2.080 | 5.411 (3.134–6.277) | 748–852 | 85 / 254 | 550 |
| Maximum | 3.503 / 4.046 | 7.544 (6.832–9.096) | 820–866 | 79 / 958 | 611 |

The completed sequences used 27, 28 and 29 workers respectively, including the switch partners. All 84 opened exactly one session at `low_balanced`. Every observed successful call returned native state 1. Each model’s self-check and post-decode shared bytes were constant. The final live microphone trials took 1.799, 3.310 and 7.682 s respectively, including startup. Peak thermal status was 1, battery 39.6 °C, skin 41.4 °C and AP 52.3 °C. There were no HexNpu errors, subsystem restarts, new monitored crash entries, phone resets or ADB disconnects.

**Decision.** All three downloads passed on the same debug build and boot. Enable each under Automatic. Keep the per-model block and the thermal, battery, in-flight and memory safeguards. Repeated tests reduce uncertainty about rapid session turnover. The cause of the earlier resets is still unknown. The optimized daily build does not contain the test components or clips and was not used for the trials.

**Build verification.** JDK 21 Gradle tests passed (810, no failures, errors or skips). Both the [app host test](../app/src/test/cpp/npu-session-test.cpp) and [nine native session cases](npu-session-test.cpp) passed. All four Android JNI libraries in the Droid APK passed check-imports.cmake and the DSP asset matched its pinned SHA-256. The installed non-debuggable com.hex.droid 0.2.4 APK matched the local build (`7e82afe70cbfb0c48f242620eca384cd1ecdd873d33f7b09f7bbdb340fafa6d6`). Neither the synthetic clips nor the debug components shipped.

## Stage log

The exploratory smoke and fault checks predate the timestamped sequence. A run header gives the host log’s start time. START is written before dispatch. END is when the host saw the fixture result. The pauses before dispatch reflect test conditions, not model timings.

### 20261226-013204 · small · smoke

- stage=load model=small ok=true elapsedMs=1025 refusal=null
- Worker exited. No worker PID remains.
- stage=check model=small ok=true elapsedMs=1823 refusal=null
- Worker exited. No worker PID remains.
- stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1671 fresh=true decodeMs=1847 cpuMs=6299 encoderMs=183 refusal=null
- stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=3 fresh=false decodeMs=2022 cpuMs=6724 encoderMs=204 refusal=null
- Worker exited. No worker PID remains.
- stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=936 fresh=true decodeMs=801 cpuMs=2650 encoderMs=184 refusal=null
- Stopped at RuntimeError (debug build, hidden keyboard and idle microphone required)
- Peak thermal status 0, battery 37.5 °C, skin 38.1 °C, AP 43.4 °C.

### 20261226-013316 · small · fault

- stage=decode model=small backend=Processor ok=true audioMs=10000 loadMs=1009 fresh=true decodeMs=5546 cpuMs=21223 encoderMs=4542 refusal=Failed
- Worker exited. No worker PID remains.
- Passed requested stages.
- Peak thermal status 0, battery 37.5 °C, skin 38.1 °C, AP 42.1 °C.

### 20261226-013715 · small · mic

- 2026-12-26T01:37:16.159 Stopped at RuntimeError (driver or subsystem anomaly)
- 2026-12-26T01:37:16.161 No thermal samples were taken before this guard stopped the script.

The monitor matched its own ADB command echo before dispatch. No request was made. The filter now excludes adbd command echoes.

### 20261226-013727 · small · mic

- 2026-12-26T01:37:29.226 START small load
- 2026-12-26T01:37:30.564 END stage=load model=small ok=true elapsedMs=1031 refusal=null
- 2026-12-26T01:37:31.469 Worker exited. No worker PID remains.
- 2026-12-26T01:37:37.539 START small check
- 2026-12-26T01:37:39.443 END stage=check model=small ok=true elapsedMs=1497 refusal=null
- 2026-12-26T01:37:40.079 Worker exited. No worker PID remains.
- 2026-12-26T01:37:45.828 START small decode
- 2026-12-26T01:37:48.823 END stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1189 fresh=true decodeMs=1039 cpuMs=3228 encoderMs=190 refusal=null
- 2026-12-26T01:37:49.850 Worker exited. No worker PID remains.
- 2026-12-26T01:37:55.881 START small long
- 2026-12-26T01:37:59.569 END stage=long model=small backend=Npu ok=true audioMs=30000 loadMs=1512 fresh=true decodeMs=1812 cpuMs=5807 encoderMs=276 refusal=null
- 2026-12-26T01:38:00.204 Worker exited. No worker PID remains.
- 2026-12-26T01:38:05.856 START small decode life 1/20
- 2026-12-26T01:38:08.713 END life 1/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1313 fresh=true decodeMs=1137 cpuMs=3515 encoderMs=233 refusal=null
- 2026-12-26T01:38:09.686 Worker exited. No worker PID remains.
- 2026-12-26T01:38:14.479 START small decode life 2/20
- 2026-12-26T01:38:17.319 END life 2/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=945 fresh=true decodeMs=1306 cpuMs=3556 encoderMs=184 refusal=null
- 2026-12-26T01:38:17.831 Worker exited. No worker PID remains.
- 2026-12-26T01:38:22.484 START small decode life 3/20
- 2026-12-26T01:38:24.598 END life 3/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=850 fresh=true decodeMs=1151 cpuMs=3392 encoderMs=187 refusal=null
- 2026-12-26T01:38:25.091 Worker exited. No worker PID remains.
- 2026-12-26T01:38:29.956 START small decode life 4/20
- 2026-12-26T01:38:32.858 END life 4/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1382 fresh=true decodeMs=1193 cpuMs=3851 encoderMs=195 refusal=null
- 2026-12-26T01:38:33.599 Worker exited. No worker PID remains.
- 2026-12-26T01:38:38.474 START small decode life 5/20
- 2026-12-26T01:38:41.469 END life 5/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1284 fresh=true decodeMs=1109 cpuMs=3552 encoderMs=196 refusal=null
- 2026-12-26T01:38:42.219 Worker exited. No worker PID remains.
- 2026-12-26T01:38:47.035 START small decode life 6/20
- 2026-12-26T01:38:50.124 END life 6/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1280 fresh=true decodeMs=1032 cpuMs=3270 encoderMs=185 refusal=null
- 2026-12-26T01:38:50.887 Worker exited. No worker PID remains.
- 2026-12-26T01:38:55.672 START small decode life 7/20
- 2026-12-26T01:38:58.578 END life 7/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1251 fresh=true decodeMs=1049 cpuMs=3329 encoderMs=201 refusal=null
- 2026-12-26T01:38:59.231 Worker exited. No worker PID remains.
- 2026-12-26T01:39:03.984 START small decode life 8/20
- 2026-12-26T01:39:06.309 END life 8/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1021 fresh=true decodeMs=965 cpuMs=3022 encoderMs=186 refusal=null
- 2026-12-26T01:39:06.974 Worker exited. No worker PID remains.
- 2026-12-26T01:39:11.828 START small decode life 9/20
- 2026-12-26T01:39:14.758 END life 9/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1334 fresh=true decodeMs=1053 cpuMs=3349 encoderMs=201 refusal=null
- 2026-12-26T01:39:15.496 Worker exited. No worker PID remains.
- 2026-12-26T01:39:20.365 START small decode life 10/20
- 2026-12-26T01:39:23.163 END life 10/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1286 fresh=true decodeMs=1041 cpuMs=3309 encoderMs=198 refusal=null
- 2026-12-26T01:39:23.812 Worker exited. No worker PID remains.
- 2026-12-26T01:39:28.762 START small decode life 11/20
- 2026-12-26T01:39:31.730 END life 11/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1312 fresh=true decodeMs=1017 cpuMs=3252 encoderMs=183 refusal=null
- 2026-12-26T01:39:32.492 Worker exited. No worker PID remains.
- 2026-12-26T01:39:37.387 START small decode life 12/20
- 2026-12-26T01:39:40.303 END life 12/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1229 fresh=true decodeMs=977 cpuMs=3000 encoderMs=184 refusal=null
- 2026-12-26T01:39:41.029 Worker exited. No worker PID remains.
- 2026-12-26T01:39:45.882 START small decode life 13/20
- 2026-12-26T01:39:48.134 END life 13/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1023 fresh=true decodeMs=1036 cpuMs=3248 encoderMs=189 refusal=null
- 2026-12-26T01:39:48.937 Worker exited. No worker PID remains.
- 2026-12-26T01:39:53.838 START small decode life 14/20
- 2026-12-26T01:39:56.806 END life 14/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1282 fresh=true decodeMs=966 cpuMs=3024 encoderMs=191 refusal=null
- 2026-12-26T01:39:57.609 Worker exited. No worker PID remains.
- 2026-12-26T01:40:02.490 START small decode life 15/20
- 2026-12-26T01:40:05.447 END life 15/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1407 fresh=true decodeMs=1239 cpuMs=3677 encoderMs=287 refusal=null
- 2026-12-26T01:40:05.951 Worker exited. No worker PID remains.
- 2026-12-26T01:40:10.643 START small decode life 16/20
- 2026-12-26T01:40:13.338 END life 16/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1111 fresh=true decodeMs=921 cpuMs=2831 encoderMs=200 refusal=null
- 2026-12-26T01:40:14.033 Worker exited. No worker PID remains.
- 2026-12-26T01:40:18.817 START small decode life 17/20
- 2026-12-26T01:40:21.769 END life 17/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1295 fresh=true decodeMs=1117 cpuMs=3554 encoderMs=188 refusal=null
- 2026-12-26T01:40:22.758 Worker exited. No worker PID remains.
- 2026-12-26T01:40:27.803 START small decode life 18/20
- 2026-12-26T01:40:30.939 END life 18/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1433 fresh=true decodeMs=1129 cpuMs=3493 encoderMs=196 refusal=null
- 2026-12-26T01:40:32.016 Worker exited. No worker PID remains.
- 2026-12-26T01:40:37.088 START small decode life 19/20
- 2026-12-26T01:40:40.023 END life 19/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1442 fresh=true decodeMs=1189 cpuMs=3725 encoderMs=231 refusal=null
- 2026-12-26T01:40:41.063 Worker exited. No worker PID remains.
- 2026-12-26T01:40:46.124 START small decode life 20/20
- 2026-12-26T01:40:49.470 END life 20/20 stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1493 fresh=true decodeMs=1249 cpuMs=3871 encoderMs=258 refusal=null
- 2026-12-26T01:40:50.477 Worker exited. No worker PID remains.
- 2026-12-26T01:40:55.538 START small decode switch out
- 2026-12-26T01:40:58.654 END switch out stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1522 fresh=true decodeMs=1277 cpuMs=4107 encoderMs=232 refusal=null
- 2026-12-26T01:41:00.481 START small tiny switch
- 2026-12-26T01:41:00.914 END switch stage=tiny ok=true
- 2026-12-26T01:41:01.907 Worker exited. No worker PID remains.
- 2026-12-26T01:41:06.723 START small decode switch back
- 2026-12-26T01:41:09.519 END switch back stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1455 fresh=true decodeMs=1104 cpuMs=3450 encoderMs=212 refusal=null
- 2026-12-26T01:41:10.358 Worker exited. No worker PID remains.
- 2026-12-26T01:41:17.341 START small mic live microphone
- 2026-12-26T01:41:19.889 END live microphone stage=mic model=small backend=Npu ok=true audioMs=10000 loadMs=886 fresh=true decodeMs=913 cpuMs=2793 encoderMs=204 refusal=null
- 2026-12-26T01:41:20.694 Worker exited. No worker PID remains.
- 2026-12-26T01:41:20.965 Passed requested stages.
- 2026-12-26T01:41:20.967 Peak thermal status 1, battery 39.3 °C, skin 40.4 °C, AP 49.5 °C.

### 20261226-014141 · large-v3-turbo · mic

- 2026-12-26T01:41:43.308 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T01:44:03.758 Stopped at KeyboardInterrupt
- 2026-12-26T01:44:03.760 Peak thermal status 1, battery 39.3 °C, skin 40.1 °C, AP 46.5 °C.

No High request was sent. The host guard was matching historical AudioIn events from the earlier microphone test. Stopped the waiting script and narrowed the check to live wake locks and recording configurations.

### 20261226-014418 · large-v3-turbo · mic

- 2026-12-26T01:44:19.408 START large-v3-turbo load
- 2026-12-26T01:44:21.330 END stage=load model=large-v3-turbo ok=true elapsedMs=1398 refusal=null
- 2026-12-26T01:44:21.822 Worker exited. No worker PID remains.
- 2026-12-26T01:44:27.325 START large-v3-turbo check
- 2026-12-26T01:44:29.549 END stage=check model=large-v3-turbo ok=true elapsedMs=2056 refusal=null
- 2026-12-26T01:44:30.245 Worker exited. No worker PID remains.
- 2026-12-26T01:44:36.108 START large-v3-turbo decode
- 2026-12-26T01:44:40.584 END stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2390 fresh=true decodeMs=1273 cpuMs=2059 encoderMs=749 refusal=null
- 2026-12-26T01:44:41.363 Worker exited. No worker PID remains.
- 2026-12-26T01:44:47.307 START large-v3-turbo long
- 2026-12-26T01:44:51.585 END stage=long model=large-v3-turbo backend=Npu ok=true audioMs=30000 loadMs=2362 fresh=true decodeMs=1568 cpuMs=3196 encoderMs=753 refusal=null
- 2026-12-26T01:44:52.314 Worker exited. No worker PID remains.
- 2026-12-26T01:44:58.192 START large-v3-turbo decode life 1/20
- 2026-12-26T01:45:01.946 END life 1/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2095 fresh=true decodeMs=1280 cpuMs=2076 encoderMs=754 refusal=null
- 2026-12-26T01:45:02.609 Worker exited. No worker PID remains.
- 2026-12-26T01:45:11.673 START large-v3-turbo decode life 2/20
- 2026-12-26T01:45:16.074 END life 2/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2396 fresh=true decodeMs=1304 cpuMs=2163 encoderMs=762 refusal=null
- 2026-12-26T01:45:16.807 Worker exited. No worker PID remains.
- 2026-12-26T01:45:25.741 START large-v3-turbo decode life 3/20
- 2026-12-26T01:45:29.329 END life 3/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=1858 fresh=true decodeMs=1276 cpuMs=2055 encoderMs=755 refusal=null
- 2026-12-26T01:45:30.096 Worker exited. No worker PID remains.
- 2026-12-26T01:45:39.017 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T01:46:42.334 START large-v3-turbo decode life 4/20
- 2026-12-26T01:46:46.757 END life 4/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2365 fresh=true decodeMs=1276 cpuMs=2023 encoderMs=760 refusal=null
- 2026-12-26T01:46:47.485 Worker exited. No worker PID remains.
- 2026-12-26T01:46:56.393 START large-v3-turbo decode life 5/20
- 2026-12-26T01:47:00.824 END life 5/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2383 fresh=true decodeMs=1288 cpuMs=2066 encoderMs=750 refusal=null
- 2026-12-26T01:47:01.569 Worker exited. No worker PID remains.
- 2026-12-26T01:47:10.604 START large-v3-turbo decode life 6/20
- 2026-12-26T01:47:14.964 END life 6/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2413 fresh=true decodeMs=1288 cpuMs=2103 encoderMs=748 refusal=null
- 2026-12-26T01:47:15.727 Worker exited. No worker PID remains.
- 2026-12-26T01:47:24.651 START large-v3-turbo decode life 7/20
- 2026-12-26T01:47:29.176 END life 7/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2359 fresh=true decodeMs=1325 cpuMs=2189 encoderMs=762 refusal=null
- 2026-12-26T01:47:29.944 Worker exited. No worker PID remains.
- 2026-12-26T01:47:38.864 START large-v3-turbo decode life 8/20
- 2026-12-26T01:47:43.111 END life 8/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2401 fresh=true decodeMs=1295 cpuMs=2091 encoderMs=755 refusal=null
- 2026-12-26T01:47:43.761 Worker exited. No worker PID remains.
- 2026-12-26T01:47:52.737 START large-v3-turbo decode life 9/20
- 2026-12-26T01:47:57.127 END life 9/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2387 fresh=true decodeMs=1240 cpuMs=1945 encoderMs=771 refusal=null
- 2026-12-26T01:47:58.070 Worker exited. No worker PID remains.
- 2026-12-26T01:48:07.112 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T01:49:13.159 START large-v3-turbo decode life 10/20
- 2026-12-26T01:49:19.428 END life 10/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3334 fresh=true decodeMs=2175 cpuMs=5302 encoderMs=798 refusal=null
- 2026-12-26T01:49:20.317 Worker exited. No worker PID remains.
- 2026-12-26T01:49:29.375 START large-v3-turbo decode life 11/20
- 2026-12-26T01:49:35.640 END life 11/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3656 fresh=true decodeMs=2103 cpuMs=4940 encoderMs=833 refusal=null
- 2026-12-26T01:49:36.496 Worker exited. No worker PID remains.
- 2026-12-26T01:49:45.571 START large-v3-turbo decode life 12/20
- 2026-12-26T01:49:51.487 END life 12/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3498 fresh=true decodeMs=2085 cpuMs=5026 encoderMs=759 refusal=null
- 2026-12-26T01:49:52.360 Worker exited. No worker PID remains.
- 2026-12-26T01:50:01.433 START large-v3-turbo decode life 13/20
- 2026-12-26T01:50:08.218 END life 13/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3851 fresh=true decodeMs=2426 cpuMs=5974 encoderMs=852 refusal=null
- 2026-12-26T01:50:09.151 Worker exited. No worker PID remains.
- 2026-12-26T01:50:23.426 START large-v3-turbo decode life 14/20
- 2026-12-26T01:50:29.002 END life 14/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3261 fresh=true decodeMs=2074 cpuMs=4927 encoderMs=820 refusal=null
- 2026-12-26T01:50:29.944 Worker exited. No worker PID remains.
- 2026-12-26T01:50:44.105 START large-v3-turbo decode life 15/20
- 2026-12-26T01:50:50.251 END life 15/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3392 fresh=true decodeMs=2335 cpuMs=5832 encoderMs=823 refusal=null
- 2026-12-26T01:50:51.196 Worker exited. No worker PID remains.
- 2026-12-26T01:51:05.362 START large-v3-turbo decode life 16/20
- 2026-12-26T01:51:12.075 END life 16/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3588 fresh=true decodeMs=2523 cpuMs=5800 encoderMs=788 refusal=null
- 2026-12-26T01:51:13.010 Worker exited. No worker PID remains.
- 2026-12-26T01:51:27.269 START large-v3-turbo decode life 17/20
- 2026-12-26T01:51:33.412 END life 17/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3620 fresh=true decodeMs=2107 cpuMs=4900 encoderMs=815 refusal=null
- 2026-12-26T01:51:34.291 Worker exited. No worker PID remains.
- 2026-12-26T01:51:48.538 START large-v3-turbo decode life 18/20
- 2026-12-26T01:51:55.100 END life 18/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3627 fresh=true decodeMs=2261 cpuMs=5491 encoderMs=794 refusal=null
- 2026-12-26T01:51:56.025 Worker exited. No worker PID remains.
- 2026-12-26T01:52:10.133 START large-v3-turbo decode life 19/20
- 2026-12-26T01:52:16.562 END life 19/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3538 fresh=true decodeMs=2162 cpuMs=5224 encoderMs=773 refusal=null
- 2026-12-26T01:52:17.445 Worker exited. No worker PID remains.
- 2026-12-26T01:52:31.630 START large-v3-turbo decode life 20/20
- 2026-12-26T01:52:38.027 END life 20/20 stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3387 fresh=true decodeMs=2100 cpuMs=5041 encoderMs=785 refusal=null
- 2026-12-26T01:52:38.990 Worker exited. No worker PID remains.
- 2026-12-26T01:52:53.176 START large-v3-turbo decode switch out
- 2026-12-26T01:52:59.681 END switch out stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3377 fresh=true decodeMs=2202 cpuMs=5290 encoderMs=818 refusal=null
- 2026-12-26T01:53:10.584 START small decode switch
- 2026-12-26T01:53:15.110 END switch stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=2274 fresh=true decodeMs=1426 cpuMs=4877 encoderMs=190 refusal=null
- 2026-12-26T01:53:26.058 START large-v3-turbo decode switch back
- 2026-12-26T01:53:32.396 END switch back stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=3524 fresh=true decodeMs=2294 cpuMs=5739 encoderMs=817 refusal=null
- 2026-12-26T01:53:33.321 Worker exited. No worker PID remains.
- 2026-12-26T01:53:45.483 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T01:54:01.960 START large-v3-turbo mic live microphone
- 2026-12-26T01:54:06.096 END live microphone stage=mic model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=1969 fresh=true decodeMs=1341 cpuMs=2279 encoderMs=761 refusal=null
- 2026-12-26T01:54:06.688 Worker exited. No worker PID remains.
- 2026-12-26T01:54:06.940 Passed requested stages.
- 2026-12-26T01:54:06.945 Peak thermal status 1, battery 39.2 °C, skin 40.1 °C, AP 47.5 °C.

Host review found a Samsung vendor service (PID 1863, domain 0) logging rpcmem mfree at 01:53:57.970 while waiting for unlock. No Hex worker existed from 01:53:33 to 01:54:01. Hex ran on domain 3. No worker error, SSR or new crash record.

### 20261226-015433 · large-v3 · mic

- 2026-12-26T01:54:34.524 START large-v3 load
- 2026-12-26T01:54:37.246 END stage=load model=large-v3 ok=true elapsedMs=2497 refusal=null
- 2026-12-26T01:54:37.693 Worker exited. No worker PID remains.
- 2026-12-26T01:54:43.436 START large-v3 check
- 2026-12-26T01:54:47.079 END stage=check model=large-v3 ok=true elapsedMs=3059 refusal=null
- 2026-12-26T01:54:47.698 Worker exited. No worker PID remains.
- 2026-12-26T01:54:53.558 START large-v3 decode
- 2026-12-26T01:55:01.487 END stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3638 fresh=true decodeMs=4100 cpuMs=12756 encoderMs=840 refusal=null
- 2026-12-26T01:55:02.117 Worker exited. No worker PID remains.
- 2026-12-26T01:55:08.070 START large-v3 long
- 2026-12-26T01:55:17.912 END stage=long model=large-v3 backend=Npu ok=true audioMs=30000 loadMs=3628 fresh=true decodeMs=5824 cpuMs=19580 encoderMs=835 refusal=null
- 2026-12-26T01:55:18.644 Worker exited. No worker PID remains.
- 2026-12-26T01:55:24.596 START large-v3 decode life 1/20
- 2026-12-26T01:55:34.360 END life 1/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=4300 fresh=true decodeMs=4796 cpuMs=15440 encoderMs=864 refusal=null
- 2026-12-26T01:55:34.929 Worker exited. No worker PID remains.
- 2026-12-26T01:55:43.903 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T01:57:39.949 START large-v3 decode life 2/20
- 2026-12-26T01:57:47.000 END life 2/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3228 fresh=true decodeMs=3680 cpuMs=11210 encoderMs=837 refusal=null
- 2026-12-26T01:57:47.719 Worker exited. No worker PID remains.
- 2026-12-26T01:57:56.629 START large-v3 decode life 3/20
- 2026-12-26T01:58:03.665 END life 3/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3187 fresh=true decodeMs=3645 cpuMs=11051 encoderMs=836 refusal=null
- 2026-12-26T01:58:04.439 Worker exited. No worker PID remains.
- 2026-12-26T01:58:13.332 START large-v3 decode life 4/20
- 2026-12-26T01:58:20.714 END life 4/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3335 fresh=true decodeMs=3807 cpuMs=11670 encoderMs=820 refusal=null
- 2026-12-26T01:58:21.459 Worker exited. No worker PID remains.
- 2026-12-26T01:58:30.356 START large-v3 decode life 5/20
- 2026-12-26T01:58:38.360 END life 5/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3346 fresh=true decodeMs=3904 cpuMs=11962 encoderMs=847 refusal=null
- 2026-12-26T01:58:39.024 Worker exited. No worker PID remains.
- 2026-12-26T01:58:47.910 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T01:59:10.610 START large-v3 decode life 6/20
- 2026-12-26T01:59:18.248 END life 6/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3493 fresh=true decodeMs=4011 cpuMs=12462 encoderMs=849 refusal=null
- 2026-12-26T01:59:18.842 Worker exited. No worker PID remains.
- 2026-12-26T01:59:27.742 START large-v3 decode life 7/20
- 2026-12-26T01:59:36.524 END life 7/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3831 fresh=true decodeMs=4621 cpuMs=14714 encoderMs=854 refusal=null
- 2026-12-26T01:59:37.295 Worker exited. No worker PID remains.
- 2026-12-26T01:59:46.247 START large-v3 decode life 8/20
- 2026-12-26T01:59:55.061 END life 8/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3839 fresh=true decodeMs=4761 cpuMs=15168 encoderMs=852 refusal=null
- 2026-12-26T01:59:55.678 Worker exited. No worker PID remains.
- 2026-12-26T02:00:04.658 START large-v3 decode life 9/20
- 2026-12-26T02:00:14.136 END life 9/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=4103 fresh=true decodeMs=4860 cpuMs=15579 encoderMs=858 refusal=null
- 2026-12-26T02:00:14.897 Worker exited. No worker PID remains.
- 2026-12-26T02:00:23.762 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T02:01:10.108 START large-v3 decode life 10/20
- 2026-12-26T02:01:18.251 END life 10/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3512 fresh=true decodeMs=3768 cpuMs=11552 encoderMs=828 refusal=null
- 2026-12-26T02:01:19.035 Worker exited. No worker PID remains.
- 2026-12-26T02:01:27.977 START large-v3 decode life 11/20
- 2026-12-26T02:01:35.873 END life 11/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3575 fresh=true decodeMs=4009 cpuMs=12256 encoderMs=840 refusal=null
- 2026-12-26T02:01:36.570 Worker exited. No worker PID remains.
- 2026-12-26T02:01:45.585 START large-v3 decode life 12/20
- 2026-12-26T02:01:54.546 END life 12/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3825 fresh=true decodeMs=4710 cpuMs=15093 encoderMs=858 refusal=null
- 2026-12-26T02:01:55.314 Worker exited. No worker PID remains.
- 2026-12-26T02:02:04.267 START large-v3 decode life 13/20
- 2026-12-26T02:02:13.377 END life 13/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=4036 fresh=true decodeMs=4833 cpuMs=15522 encoderMs=854 refusal=null
- 2026-12-26T02:02:14.181 Worker exited. No worker PID remains.
- 2026-12-26T02:02:23.132 START large-v3 decode life 14/20
- 2026-12-26T02:02:32.512 END life 14/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3966 fresh=true decodeMs=4821 cpuMs=15541 encoderMs=854 refusal=null
- 2026-12-26T02:02:33.126 Worker exited. No worker PID remains.
- 2026-12-26T02:02:42.118 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T02:03:45.751 START large-v3 decode life 15/20
- 2026-12-26T02:03:53.024 END life 15/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=2852 fresh=true decodeMs=4081 cpuMs=12474 encoderMs=866 refusal=null
- 2026-12-26T02:03:53.769 Worker exited. No worker PID remains.
- 2026-12-26T02:04:02.373 START large-v3 decode life 16/20
- 2026-12-26T02:04:10.317 END life 16/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3457 fresh=true decodeMs=4181 cpuMs=13012 encoderMs=837 refusal=null
- 2026-12-26T02:04:11.039 Worker exited. No worker PID remains.
- 2026-12-26T02:04:19.898 START large-v3 decode life 17/20
- 2026-12-26T02:04:29.026 END life 17/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3933 fresh=true decodeMs=4841 cpuMs=15483 encoderMs=857 refusal=null
- 2026-12-26T02:04:29.650 Worker exited. No worker PID remains.
- 2026-12-26T02:04:38.462 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T02:06:11.751 START large-v3 decode life 18/20
- 2026-12-26T02:06:19.418 END life 18/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3313 fresh=true decodeMs=3664 cpuMs=11117 encoderMs=821 refusal=null
- 2026-12-26T02:06:20.192 Worker exited. No worker PID remains.
- 2026-12-26T02:06:29.154 START large-v3 decode life 19/20
- 2026-12-26T02:06:37.093 END life 19/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3404 fresh=true decodeMs=3696 cpuMs=11234 encoderMs=839 refusal=null
- 2026-12-26T02:06:37.861 Worker exited. No worker PID remains.
- 2026-12-26T02:06:46.870 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T02:07:45.098 START large-v3 decode life 20/20
- 2026-12-26T02:07:52.875 END life 20/20 stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3297 fresh=true decodeMs=3672 cpuMs=11148 encoderMs=831 refusal=null
- 2026-12-26T02:07:53.624 Worker exited. No worker PID remains.
- 2026-12-26T02:08:02.446 START large-v3 decode switch out
- 2026-12-26T02:08:10.105 END switch out stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3298 fresh=true decodeMs=3752 cpuMs=11445 encoderMs=831 refusal=null
- 2026-12-26T02:08:15.610 START small decode switch
- 2026-12-26T02:08:18.256 END switch stage=decode model=small backend=Npu ok=true audioMs=10000 loadMs=1183 fresh=true decodeMs=820 cpuMs=2474 encoderMs=185 refusal=null
- 2026-12-26T02:08:23.408 START large-v3-turbo decode switch
- 2026-12-26T02:08:27.407 END switch stage=decode model=large-v3-turbo backend=Npu ok=true audioMs=10000 loadMs=2536 fresh=true decodeMs=1317 cpuMs=2178 encoderMs=762 refusal=null
- 2026-12-26T02:08:32.764 START large-v3 decode switch back
- 2026-12-26T02:08:40.880 END switch back stage=decode model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3663 fresh=true decodeMs=3905 cpuMs=11999 encoderMs=845 refusal=null
- 2026-12-26T02:08:41.681 Worker exited. No worker PID remains.
- 2026-12-26T02:08:48.750 Paused before dispatch for cooldown, keyboard, microphone or lock screen.
- 2026-12-26T02:09:11.953 START large-v3 mic live microphone
- 2026-12-26T02:09:20.174 END live microphone stage=mic model=large-v3 backend=Npu ok=true audioMs=10000 loadMs=3565 fresh=true decodeMs=4117 cpuMs=12632 encoderMs=837 refusal=null
- 2026-12-26T02:09:20.786 Worker exited. No worker PID remains.
- 2026-12-26T02:09:21.030 Passed requested stages.
- 2026-12-26T02:09:21.034 Peak thermal status 1, battery 39.6 °C, skin 41.4 °C, AP 52.3 °C.
