# Dictation on the S24 Ultra

**The phone restarted twice when the owner started large-v3 dictation using the original in-process NPU backend.** The second happened with no other Hex inference in progress and left an unfinished NPU marker. The immediate mitigation routed Maximum to CPU before opening the DSP. See [NPU worker validation](npu-validation.md) for the subsequent process and power changes and model-by-model results. [Both resets and the boot records](#second-reset-and-read-only-follow-up) · [Upstream incident report draft](#upstream-incident-report-draft) · [Changes and limits](#containment-and-verification)

Standard’s short Spanish sample took 0.49 s after confirmation and 1.40 CPU seconds. Its shared buffers fell from 150 MiB while decoding to 90 MiB afterward, then zero 120 s later. The live Maximum model used up to 1045 MiB process PSS and 611 MiB of DSP-associated buffers. The screen-on phone warmed even with the keyboard idle. No direct DSP power or utilization meter was available. [Measurements](#guarded-standard-measurements) · [Battery projections](#projections-for-the-owners-pattern)

## What was running before the first reset

26 December 2026. SM-S928B, Android 17, Snapdragon 8 Gen 3. Reconstructed from the host timestamps in `/tmp/hex-power-work/`, including `thermal.jsonl`, `passive.log`, `small.log`, `small2.log`, `s10cold.before`, `s10cold-before.mem` and the Perfetto client logs. Times on the phone and host agreed to the nearest second.

**I issued one NPU-enabled request before the disconnect.** It was a 10 s synthetic Spanish clip with **small** through the debug app's receiver. I ran no standalone inference binary, no CPU comparison and no synthetic large-v3 or Turbo requests in this interval. The last sampled app state before that request was idle with no model DMA buffers. The owner reported a large-v3 dictation around the reset. The records do not establish simultaneous execution or identify the faulting driver.

| Local time | What I did or observed |
|---|---|
| 00:05–00:07 | Queried the installed optimized app, power, memory and thermal services. Generated WAVs on the Mac with `python3 benchmark/generate.py`. Ran a 3.5 s Perfetto probe with frequency, scheduling, thermal and Android power sources. No inference started by me. |
| 00:06:48.65 | Began 1 Hz battery and process-stat sampling, with HAL temperatures, screen, IME state and frequency caps every 5 s. The phone had been charging and was now unplugged. |
| 00:07:29 | Installed `com.hex.droid` debug in place after a successful build. The scratch Gradle overlay put the synthetic WAVs in APK assets, read them there instead of writing app cache files, and replaced fixture text logging with timing data. The normal model and NPU code was unchanged. The saved model was large-v3, NPU automatic, small and large-v3 downloaded. |
| 00:08:44–00:09:29 | Observed a live microphone session and a large-v3-sized load, decode and release in Hex PID 18421. Sampled memory, threads, power and battery counters. No broadcast. |
| 00:09:55.91 | The first script stopped at its UI check, with the keyboard shown and Hex busy. It did not send a broadcast. |
| 00:09:55–00:10:37 | Observed two more microphone sessions, decode bursts and releases. Started a 48 s Perfetto recording at about 00:10:06. No audio was requested from the microphone by the measurement scripts. |
| 00:10:57.92 and 00:11:03.27 | Two checks showed PID 18421 at 0.0% CPU with the keyboard closed. At 00:11:03.41, 124.1 MiB PSS, 226.9 MiB RSS, zero DMA-BUF bytes in the app's descriptors, one remaining FastRPC device descriptor and no extra model workers. Started a 7 s Perfetto trace. |
| 00:11:04.49 | No AudioIn wake lock attributed to Hex in the last sample. Sent the single broadcast below. The broadcast returned to the host, but work runs asynchronously. The NPU was enabled. No completion line survived to confirm that the DSP executed the request. |
| 00:11:04.66–00:13 | Last 1 Hz sample, PID 18421, 41 threads, 214 MiB RSS. Last HAL skin 39.9 °C, AP 45.0 °C, battery 39.2 °C, status 1. The in-flight memory, top and fixture-log reads lost ADB. Both long trace files were empty. Connectivity checks and attempts to reconnect the old address failed. No further workload was submitted. |

Besides the commands below, I queried `dumpsys package`, `input_method`, `activity`, `window`, `power`, `battery`, `batterystats`, `thermalservice`, `cpuinfo`, `meminfo`, `dmabuf`, `powerstats`, `ps`, `top`, CPU policies, the app's selected model and NPU record, and process stats and DMA descriptors. No reset of battery history, owner setting change, model download, phone-side scratch file or other app install.

```sh
./gradlew -I /tmp/hex-power-work/power.gradle --console=plain :app:assembleDebug
adb install -r /tmp/hex-power-work/debug.apk
adb shell -T perfetto --txt -c - -o - < /tmp/hex-power-work/trace.pbtxt > /tmp/hex-power-work/run.pftrace
adb shell am broadcast --receiver-foreground -n com.hex.droid/com.hex.droid.DictationFixture --es wav power10.wav --es model small
adb shell 'logcat -d -t 6 --pid=18421 -v epoch HexFixture:D "*:S"'
```

The subsequent boot was reported with Samsung's `SYSTEM_LAST_KMSG_1_20261226_001312_KP`, HARD_RESET, reset reason 0x1C and battery 38 °C. That is consistent with a kernel panic. The entry time is later than the last host sample. Neither this tag nor the timing alone establishes an NPU fault. The panic stack was unavailable.

## What the owner was running

The saved download was **Maximum accuracy (large-v3)** with **Use the phone’s NPU** on Automatic. Standard (small) was also downloaded. High accuracy (large-v3-turbo) was absent. The model choices in the fixture below are per-request overrides. I left the settings alone. A large-v3-sized DSP allocation appeared during all three observed bursts of real dictation. I did not read the owner’s words.

The stored NPU record had worked=true, running=false, failures=0 and crashes=0. It counts **consecutive** failures, clears them after a successful NPU decode and starts over on an Android or app update. A pending run counts as a crash only when Android reports an app crash on reopening. It cannot give a lifetime count of CPU fallbacks or rule one out during the owner’s long session. There was no direct evidence of a long CPU fallback during the three bursts. The brief load, populated DSP buffers and short decodes all suggest NPU use.

### Live observations before the restart

MiB throughout. PSS apportions shared pages, RSS counts all resident mappings, native is the native heap’s PSS and alloc is the allocator’s reported live bytes. Graphics includes memory Android adds to process accounting. The DMA column sums unique open `system` DMA-BUF inodes in Hex via debug `run-as`, excluding the phone’s separate graphics exporter. These buffers are correlated with the DSP session. Files, mappings and Android’s memory categories can overlap, so adding every column would double count.

| Clock | Event | PSS | RSS | Native | Alloc | Graphics | Other dev | smaps PSS | DMA |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 00:04:08 | Optimized build, idle | 84.1 | 190.1 | 35.3 | — | 8.4 | — | — | — |
| 00:08:53 | Large-v3, recording | 709.7 | 822.5 | 588.6 | 565.6 | 27.4 | 0.1 | 650.0 | 511.6 |
| 00:10:06 | Entering decode | 947.1 | 1049.8 | 819.8 | 1152.8 | 27.0 | 0.1 | 1001.5 | 610.6 |
| 00:10:08 | Decoding | 1038.3 | 1141.0 | 921.2 | 1417.2 | 27.0 | 0.1 | 1003.3 | 610.6 |
| 00:10:11 | After decode | 715.6 | 818.2 | 598.5 | 561.5 | 27.0 | 0.1 | 644.9 | 511.6 |
| 00:10:32 | Next decode | 1045.0 | 1147.4 | 925.5 | 1419.7 | 27.0 | 0.1 | 1002.4 | 610.6 |
| 00:11:03 | Closed, unloaded | 124.1 | 226.9 | 26.4 | 18.6 | 8.3 | 0.1 | 103.4 | 0 |

The largest single large-v3 buffer was 525,275,136 B (500.94 MiB). Total system DMA-BUF was 915,368 KiB at 00:08:53, 910,760 KiB after the second decode and 310,772 KiB after release. This global counter also changes with display and other apps. Idle heap pools may cache memory. Android reported very little under Other dev. The additional daemon footprints were small, around 1.14 MiB for cdsprpcd and 0.95 MiB for adsprpcd. The shell had no usable dmabuf service or privileged dump. Process memory and fdinfo are sequential snapshots, so fast transitions can differ even within one row.

At 00:10:08 four busy threads were on CPUs 7, 3, 2 and 5, using 90%, 87.5%, 87.5% and 85% of a core. The three decode windows used roughly 10.92, 7.95 and 4.35 process CPU seconds in 6, 5 and 4 wall seconds respectively. Those broad intervals include other keyboard work. The seven additional transcription threads and their coordinator were asleep with unchanged CPU ticks from 00:09:12.49 to 00:09:26.03.

### Listening and screen use

A live 16 s interval after loading used 1.51 CPU s (9.4% of one core). Another 7 s used 0.63 CPU s (9.0%). From 00:09:59.28 through 00:10:03.82 none of the eight transcription threads advanced and the recorder used 8 ticks (80 ms). The initial load and self-check are a distinct burst. MicCapture blocks in AudioRecord, checks levels in roughly 40 ms blocks and refreshes the meter about every 80 ms. KeepAwake requests FLAG_KEEP_SCREEN_ON during opening, listening and transcription. Android showed AudioIn partial and WindowManager screen-bright locks attributed to Hex during real recording.

| Time, local | Screen / activity | Skin °C | AP °C | Battery °C | Thermal status |
|---|---|---:|---:|---:|---:|
| 00:04:08 | AC power, 4133 mV, reported +3791 mA | 39.8 | 46.0 | 38.4 | 1 |
| 00:06:48 | Awake, power disconnected | 38.1 | 40.3 | 38.0 | 1 |
| 00:07:33 | Debug install and UI | 40.3 | 52.7 | 38.1 | 1 |
| 00:08:03 | Awake, before the observed speech | 41.0 | 49.9 | 39.0 | — |
| 00:08:44 → 00:09:13 | First speech and decode | 40.1 → 40.3 | 44.9 → 47.0 | 39.5 → 39.3 | — |
| 00:09:55 → 00:10:13 | Second | 39.8 → 40.3 | — | 39.1 | — |
| 00:10:27 → 00:10:33 | Third | 40.1 → 40.3 | — | 39.2 | — |
| 00:11:04 | Last before disconnect | 39.9 | 45.0 | 39.2 | 1 |

HAL battery and battery-service temperature differed by a few tenths of a degree. The charging sample was 38.6 °C in the battery service. All AC, USB and wireless flags were false by 00:06:21. AP is a thermal HAL sensor. It responds more quickly than the skin and battery. Neither the warm start nor the extra installation work was controlled. The phone warmed substantially during screen and system activity alone.

## How the DSP session ends

* `SpeechModel.prepare`, `decode`, Diagnostics measurements, and release already share the same JVM monitor. Selection checks for a usable warm handle first, then unloads any other context before loading. A generation counter prevents an expired timer queued behind a decode from freeing the new model. Explicit memory trims enqueue a release on that same monitor. I found no normal Kotlin path that opened two models simultaneously. A second job can queue while a first one is listening.
* The driver probe from Diagnostics now uses the same monitor. A separate process-wide mutex and one owning context in `libhexnpu.so` protect native load, self-check, worker-pool changes, decode and free. An attempt to open a second live context returns a load failure. An invalid handle cannot enter the protected work. Aborting still sets the atomic cancellation flag without waiting for the decode. The fixture override is thread-local and removed in a finally block. This covers Hex’s process. It cannot serialize another app, a separate binary or the kernel driver.
* The file initialization exception path could bypass `hex_ggml_hexagon_close()`. It now uses the normal failed-load cleanup. No evidence proves that an exception occurred on the rebooting device. On normal free, the pool and Whisper context go first, then the patched ggml backend drops the device session reference. Buffer teardown uses HTP unmap, FastRPC unmap and the shared rpcmem free path. User-space unmap attempts and disappearing app descriptors cannot prove that every driver mapping was reclaimed.
* In the pinned ggml Hexagon source the default virtual memory budget is 3,355,443,200 B (3200 MiB, less queue overhead). The largest observed set of DMA buffers, about 611 MiB, is about 19% of that software budget. It says nothing about actual available IOVA ranges, fragmentation, driver quotas or other DSP clients. No readable hardware limit or panic stack established exhaustion.
* The library requests `high_performance`, which allows clock changes but still asks the DSP to stay awake while the context is open. The ggml pool is explicitly paused at the end of decoding and waits on a condition variable. The encoder self-check validates a newly loaded context and prepares it for the first decode. Caching that result across loads would miss a newly corrupted context. Warm reuse avoids the check.
* Diagnostics now summarizes the actual Whisper model and backend, process CPU seconds during decoding and whether the model was already present at key-down. It shows this only when the timing facts are complete. It stores no speech or transcript for this readout.

## Repeating the observations

Use a device reserved for the run. On this phone I used wireless ADB, a debug build signed with the existing key, and three local 16 kHz mono PCM fixtures from `benchmark/generate.py`. The 10 s Spanish file was the first 10 s of ess1k4, the 30 s English file used en30s3k12, and the 60 s file joined es30l0m0m0 and en30s3k12. Speech content, language and token count change the decode cost. These samples do not isolate duration alone.

The temporary debug-only overlay read the WAVs from assets, forced local Whisper for the benchmark, omitted transcript logging and recorded load, waiting and decode process CPU time. In paced runs, a loop stepped through 640 samples every 40 ms from key-down, running the RMS, edge and silence logic and posting meter values about every 80 ms. Preparation used time within that interval. It did not open a microphone, draw the listening UI, play a sound, write a transcript, insert text, or hold the screen on. The stock debug receiver instead takes a WAV filename in app cache and decodes immediately. The timing extensions and embedded audio are outside the repository and absent from the daily APK.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=$HOME/Library/Android/sdk
export ANDROID_SERIAL=PHONE_SERIAL
work=/tmp/hex-power-work
./gradlew -I "$work/power.gradle" -I "$work/native.gradle" --console=plain :app:assembleDebug
# Install only on exit 0. The second init script gives CMake its own staging directory.
adb install -r "$work/post/debug.apk"
pkg=com.hex.droid
adb shell dumpsys package "$pkg" | grep -E 'lastUpdateTime|flags='
pid=$(adb shell pidof "$pkg")
adb shell top -b -n 1 -p "$pid"
adb shell dumpsys npu | sed -n '/Requests:/,/^$/p'
adb shell dumpsys input_method | grep mInputShown
adb shell ps -A -o PID,COMM | grep -Ei 'hexbench|ggml|whisper|hexagon|hex.droid'
adb shell run-as "$pkg" grep running shared_prefs/npu.xml
adb shell dumpsys power | grep -E 'Wake Locks:|AudioIn|com.hex.droid|10499'
adb shell dumpsys thermalservice | grep -E 'Thermal Status:|Temperature\{mValue='
adb shell dumpsys battery
# Single test. The optional paced loop needs the measurement overlay.
adb shell am broadcast --receiver-foreground -n "$pkg"/com.hex.droid.DictationFixture \
  --es wav power30.wav --es model small --ez pace true
# For a deliberate CPU control, add --es npu ProcessorOnly. This leaves the preference intact.
adb shell logcat -d -v epoch --pid="$pid" HexFixture:D '*:S'
adb shell logcat -b all -d -v epoch | grep -Ei 'fastrpc|cdsp|adsprpc|subsys.restart|\bSSR\b|lmkd.*kill|lowmemorykiller.*kill'
adb shell cat /proc/"$pid"/stat /proc/2763/stat /proc/2766/stat
adb shell top -b -H -n 3 -d 0.4 -p "$pid" -o TID,PSR,%CPU,S,TIME+,CMDLINE
adb shell dumpsys cpuinfo | grep -Ei 'com.hex.droid|adsprpcd|cdsprpcd'
adb shell dumpsys meminfo "$pkg"
adb shell dumpsys meminfo | grep -E 'DMA-BUF|ION:'
adb shell grep MemAvailable /proc/meminfo
adb shell run-as "$pkg" cat /proc/"$pid"/smaps_rollup
adb shell "run-as $pkg sh -c 'grep -h -E \"^(ino|size|exp_name):\" /proc/$pid/fdinfo/* 2>/dev/null'" |
  awk '/^ino:/{i=$2} /^size:/{s=$2} /^exp_name:/ && !seen[i]++ {print i,s,$2}'
adb shell dumpsys batterystats --charged "$pkg" | grep -A4 'UID u0a499:'
adb shell dumpsys batterystats --checkin "$pkg" | grep -E '^9,10499,.*,(pwi|ctf|cpu|aud|wl|wua),'
adb shell dumpsys batterystats --power-profile
```

PIDs and UIDs above are device- and boot-specific. Recheck them before sampling. The post-reset host used an exclusive lock and required the expected build stamp, a quiet top sample, closed keyboard, no foreground Hex screen, no active Hex NPU record or microphone lock, no separate benchmark and sufficient available memory before dispatch. A warm handle in the same process was reused. The Android NPU service exposes a request budget and priorities. Its request list cannot enumerate every direct FastRPC client. ADB loss or boot ID change ended testing. The sensor monitor checked status and HAL skin every 5 s, with a hard stop at status 3 or 43 °C and additional margin before starting new jobs. It read battery service and process counters once a second. Android event logs were checked between jobs. No attempt was made to access kernel debug data.

## Reference for models that were unavailable or unsafe to repeat

Earlier standalone results on this S24 Ultra, **not** whole-keyboard PSS and not a repeat after the reset. Peak process plus separately reported shared buffers in MiB from [the acceleration study](acceleration.md). Process CPU seconds from the corresponding `ess1k4` rows of `w-times-small`, `w-times`, `w-large`, `cpu-small-v8-4`, `cpu-turbo-v8-t4` and `cpu-large-v82-t6` in the original local benchmark results. The rows give one decode of 10 s Spanish with weights loaded. Wall includes the temporary state and preprocessing. The published peak may come from a longer clip.

| Model | NPU+CPU peak | CPU-only peak | NPU+CPU wall / CPU s | CPU-only wall / CPU s |
|---|---:|---:|---:|---:|
| Standard | 213 + 149 | 346 | 0.958 / 2.799 | 4.828 / 19.068 |
| High | 190 + 550 | 722 | 0.943 / 1.227 | 44.384 / 166.904 |
| Maximum | 897 + 610 | 1487 | 2.423 / 6.844 | 32.147 / 158.330¹ |

¹ Six threads and a different armv8.2 CPU build, not a prediction of the shipped four-thread Maximum fallback. Even a short High or Maximum CPU decode can use orders of magnitude more CPU time than a second of listening. For English en29 and Spanish es28 (about 29 and 28 s), the historical NPU+CPU process seconds were respectively 3.276 and 5.717 for Standard, 2.109 and 2.985 for High, and 8.867 and 18.015 for Maximum. Standard on CPU used 26.908 and 28.658 CPU seconds. The phone had no Turbo download for app testing.

## Energy accounting

The UID has no separately attributed DSP rail. There are three distinct estimates.

1. Android’s on-battery CPU estimate uses differences between `batterystats` snapshots for UID 10499. For extra precision, multiply the 116 actual UID time-at-frequency buckets in the first half of the checkin `ctf,A` record (milliseconds) by the corresponding `cpu.core_power.cluster0…3` profile currents (mA) and divide by 3,600,000. The second half is screen-off detail, not another 116 buckets to add. The model describes CPU cores. It does not meter the NPU, DRAM, display, radios or total dissipation. Batched accounting, rounding and clock speed make single short requests particularly uncertain. No reset of the owner’s history was needed while unplugged.
2. During live dictation, 00:08:57.92–00:10:58.84, the UID’s on-battery CPU estimate rose 1.67 → 3.22 mAh over 33.615 CPU seconds, about 0.046 mAh per CPU second for that mix of frequencies. Its audio estimate rose 0.0894 → 0.226 mAh for 31.035 s, matching the profile’s 15.8 mA. For a listening estimate use 0.09 CPU s per second of speech at that observed rate, plus 15.8 mA audio. That adds about 0.085, 0.256, 0.512 and 5.12 mAh for 10, 30, 60 and 600 s, with no screen or DSP. The profile’s screen-on 54.9 mA plus up to 217 mA brightness would add approximately 9.15–45.32 mAh over 10 minutes if the display would otherwise have been off. This is only a profile illustration, sensitive to brightness and content. On the 5000 mAh nominal battery, divide mAh by 50 for percentage points.
3. Whole-phone estimates use differences in charge counter (µAh divided by 1000) and mean reported discharge current times elapsed hours. The phone denied direct battery current sysfs reads. The battery service’s current sometimes stayed unchanged for tens of seconds. The charge counter moved in roughly 4907 µAh steps. The Perfetto battery current field reported values on the mA scale under a µA name. The initial probe’s 307–2217 counts at 4.139 V yielded an implausible 1–9 mW in its derived track. Raw counts are useful only as a whole-phone proxy. A charging current measures net flow, not app demand.

Perfetto ran on-device with output streamed to the host. `android.power` requested charge, current and voltage every 250 ms plus power rails and energy estimation breakdown. Short traces also requested `linux.process_stats`, `sched/sched_switch`, CPU frequency and limits and thermal temperature and cooling updates. The check for CPU residency is a span join of scheduled thread slices with per-core frequency intervals, then a sum of seconds times profile mA divided by 3600. This distinguishes CPU execution from wall time spent waiting for the DSP. There is no defensible NPU utilization percentage from these observations.

## Guarded Standard measurements

A single in-app 10 s Spanish request at 00:30:09 loaded in 713 ms (744 ms CPU, self-check 998/1000), then took 487 ms after ✓, including 139 ms encoder and 305 ms decoder, 1395 ms of process CPU. The full request took 2.18 CPU s by /proc. adsprpcd and cdsprpcd advanced 0 and 0.01 s. The UID interval included 2.696 CPU s, 0.365 mAh by the frequency profile and 0.34 mAh by the rounded Android estimate. With the real listening allowance that corresponds to roughly 0.43–0.45 mAh (0.009%) before display and DSP. At +57.32 s Android sent a UI-hidden trim (20). At +57.40 s the driver logged that the domain was closed and Hex logged the free. At +60 s the model’s DMA allocation was zero. The keyboard checks afterward changed the UI heap, so the following table uses a separate run for the timer.

The optimized app was idle during 00:39:30–00:44:29. Screen on and IME hidden throughout, unplugged, status 2, skin 40.9 → 41.2 °C with a 42.8 °C peak, AP up to 53.0 °C and battery 40.0–41.0 °C. The whole phone reported a mean 1059 mA discharge and the counter fell 83.4 mAh, while the Hex process used 0.45 CPU s over 300 s (0.15% of one core). Eleven thread and lock samples over the final portion showed no attributed wake lock and zero CPU ticks for the clipboard, screenshot and speech timer threads. Most of the small process increments coincided with memory inspection. Optimized PSS ranged from about 52 to 83 MiB in those snapshots. Other phone activity can dominate even when Hex is quiet.

After the next install, Hex had no PID. One request for a deliberately absent fixture asset brought up the debug process without loading speech or opening a screen. The 60 s test below started in Android’s **background** CPU group before the IME service bound. A sample of cgroup.events even showed frozen=1 during the paced interval. The app moved to the top-app group before decoding. This is a poor estimate of preparation or microphone CPU for a foreground keyboard. It is useful for the footprint and timer. Subsequent run checks reject a frozen or background process.

| Standard, 60 s mixed clip | PSS | RSS | Native | Alloc | Graphics / Other dev | smaps PSS | DSP-associated DMA |
|---|---:|---:|---:|---:|---:|---:|---:|
| Idle before | 29.3 | 125.7 | 14.7 | 6.8 | 0 / 0 | 29.0 | 0 |
| Beginning load | 45.8 | 144.9 | 14.9 | 6.9 | 0 / 0 | 40.7 | 0 |
| Self-check, 5.2 s after dispatch | 236.3 | 335.5 | 209.2 | 724.9 | 0 / 0 | 236.5 | 149.6 |
| Decoding | 263.9 | 378.5 | 230.8 | 725.2 | 0 / 0 | 263.6 | 149.6 |
| Just after | 204.8 | 319.5 | 172.1 | 120.1 | 0 / 0 | 202.9 | 90.1 |
| +60 s | 203.0 | 317.7 | 172.0 | 120.1 | 0 / 0 | 202.6 | 90.1 |
| +119 s | 202.6 | 317.3 | 172.0 | 120.1 | 0 / 0 | 202.6 | 90.1 |
| +121 s | 49.1 | 163.8 | 18.6 | 7.9 | 0 / 0 | 42.2 | 0 |
| +130 s | 42.2 | 157.0 | 11.8 | 7.9 | 0 / 0 | 42.2 | 0 |
| +300 s | — | — | — | — | — | — | — |

At +120.054 s (00:49:14.362), FastRPC logged closure of device 118 on domain 3, then Hex logged the free. The app’s seven extra pool-named threads disappeared (34 → 27 total threads). All seven had unchanged CPU ticks between +10 and +119 s. Four had zero ticks and the three ggml decoder workers had 315, 312 and 315 ticks. System DMA-BUF fell 338,208 → 245,952 KiB between +60 and +130 s, almost exactly the 90.1 MiB released. The heap pool increased 96,428 → 158,732 KiB. One idle /dev/adsprpc-smd descriptor (117) stayed open, with no corresponding system DMA-BUF and no session workers. This is evidence of the session closing, not a claim that every driver resource vanished.

Between +130 and +220 s, 0.03 CPU s elapsed over 90 s in the thread snapshots. The fixture, timer, clipboard and screenshot threads were sleeping with flat CPU time and no attributed wake lock. After the keyboard reopened, the +250 and +280 s reads still showed no extra model threads. The +300 s read coincided with the second disconnect and failed. I could not establish five uninterrupted minutes of post-release quiet, or zero wakeups. The separate five-minute optimized interval above is the control. The UI-hidden trim observed on the first Standard run passes the IME’s RUNNING_LOW threshold. I did not force system memory pressure.

### CPU and temperature on the 60 s run

* The background load took 5592 ms and 13.896 CPU s, including a self-check that scored 998. The interval after preparation lasted 54.408 s and used 0.654 CPU s, including a freeze and recovery. It is not a microphone benchmark. After ✓ the wall time was 3909 ms (628 encoder, 3137 decoder), process CPU 13.083 s. /proc for the whole request showed 27.88 CPU s, and neither DSP daemon accrued a tick. Peak sampled process RSS reached 420.6 MiB between memory dumps.
* The 11 s Perfetto trace around ✓ contained 13.1695 scheduled app CPU seconds, 13.119 s on fixture/pool threads. Cores 2, 3, 4, 5, 6 and 7 received 2.793, 2.941, 2.810, 0.671, 0.474 and 3.479 s respectively. Mean scheduling frequencies on those cores were 3.114, 3.128, 3.127, 2.955, 2.957 and 3.156 GHz. All scheduled time had matching frequency and power profile rows. Top caught four workers at 100%, 100%, 100% and 97.5% on 3, 7, 2 and 4. CPU processing ran in bursts, with the encoder on the NPU. Perfetto exposed one CPU temperature series and no NPU/rail counter. Android’s NPU request list was empty even with an active FastRPC context.
* Over the full battery snapshot interval Android attributed 28.796 CPU seconds and approximately 3.11 mAh of CPU power. The 28.976 time-at-frequency seconds gave 2.810 mAh. The much tighter trace around decoding gave **1.753 mAh CPU** (0.133 mAh per CPU s), about **2.26 mAh or 0.045%** including projected live listening, before the display and NPU. The expensive cold load is excluded here. It was unusually slow in the background group.
* From 00:46:10 to 00:47:19, awake and unplugged, skin went 41.2 → 43.0 °C (+1.8), AP 47.6 → 56.4 (+8.8), HAL battery 40.1 → 40.2 (+0.1), status 2 throughout. The whole-phone readings averaged 671 mA with a 19.63 mAh counter drop. The short trace showed 863–3302 current counts, mean 1938. Neither aligns closely enough with a single job to isolate its actual drain. At 00:47:17 the monitor hit the 43 °C limit and stopped the next request. Two minutes later, skin was 40.3, AP 45.1 and battery 39.3 °C. No inference ran during this cooldown.
* As an uncontrolled three-minute reference, 00:39:30–00:42:29 screen on and keyboard closed, mean current was 1261 mA, skin 40.9 → 42.1 (peak 42.8), AP peak 53.0, battery 40.7 → 40.7 and status 2. Hex used 0.20 CPU s. Other activity was substantial. Subtracting this value from a later, lower current would falsely credit dictation with saving power. Charging can add heat, and warming occurred unplugged too. The live microphone, lit screen, CPU decoder and possibly the DSP all add load. A long CPU fallback could add much more, but none was identified here.

### Projections for the owner’s pattern

There was no completed 30 s phone series. The table is a **sensitivity calculation**, not measured battery consumption. It uses the historical on-device en29 and es28 process times above, or twice those for 60 s, plus the listening allowance. The first number uses the lower CPU time and the earlier 0.046 mAh/CPU s. The second uses the higher CPU time and 0.133 mAh/CPU s seen on fast cores in the trace. For 10 s, only the single historical ess1k4 time is available for each model. Clock differences matter more than the last decimal. These are warm CPU and listening estimates and exclude the NPU, display, reloads, network and system activity. The high end is not an upper bound. Maximum on the NPU is historical only and has been disabled.

| NPU encoder + CPU decoder | 10 s mAh (%) | ~30 s mAh (%) | ~60 s mAh (%) | 20 × ~30 s mAh (%) |
|---|---:|---:|---:|---:|
| Standard | 0.21–0.46 (0.004–0.009%) | 0.41–1.02 (0.008–0.020%) | 0.81–2.03 (0.016–0.041%) | 8.13–20.32 (0.163–0.406%) |
| High | 0.14–0.25 (0.003–0.005%) | 0.35–0.65 (0.007–0.013%) | 0.71–1.31 (0.014–0.026%) | 7.06–13.06 (0.141–0.261%) |
| Maximum (historical) | 0.40–1.00 (0.008–0.020%) | 0.66–2.65 (0.013–0.053%) | 1.33–5.30 (0.027–0.106%) | 13.27–53.04 (0.265–1.061%) |

For Standard the 20-clip calculation represents 65.5–114.3 historical CPU seconds plus about 54 s of listening/UI CPU. A separate display allowance would bring the CPU, listening and screen profile sum to roughly 17–66 mAh (0.35–1.31%). Twenty half-minute recordings already occupy ten minutes before pauses and transcription. With five-second gaps about 17 fit. No 10-minute series or matched CPU heat run was completed. The single 60 s clip hit the skin limit and keyboard use resumed during cooldown. The second reset ended the experiment. Skin never met the under-38 °C CPU start condition for the guarded runs. There is no controlled NPU-versus-CPU temperature delta or repeated-clip throttling result. The trace shows the worker clocks during one decode, not a sustained speed guarantee.

For scale only, applying the same two profile rates to the earlier CPU-only 10 s clip plus listening gives Standard 0.96–2.62 mAh (0.019–0.052%), High 7.76–22.28 mAh (0.155–0.446%), and the experimental six-thread Maximum build 7.37–21.14 mAh (0.147–0.423%). These omit display time during a potentially very long decode. There is no supported whole-phone or daily-build CPU energy estimate for Maximum. The original 44.4 s High CPU result is a compelling reason to watch the backend in Diagnostics. It does not establish that a fallback happened in the owner’s session. Both completed synthetic requests used the NPU, zero observed CPU fallbacks out of two.

## Second reset and read-only follow-up

The owner confirmed a second black screen and restart immediately after accidentally pressing dictation with Maximum and NPU enabled. The app was the **debug** APK installed at 00:45:16. It contained the one-context guard and exception cleanup but still allowed Maximum on the NPU. No standalone inference program ran. No synthetic large-v3 test was launched at either reset. No model testing resumed after this one.

| Local time | Evidence |
|---|---|
| 00:47:14.308 | Standard 60 s fixture finished on the NPU. Its completion record said running=false. No subsequent test clip was sent. |
| 00:47:17 | Stopped at skin 43 °C. Sampling continued during cooldown. |
| 00:49:14.362 | Device 118 closed on domain 3. Hex freed the model. The +121 and +130 s snapshots showed zero remaining system DMA buffers. |
| 00:51:22 | Keyboard visible again. The +250 and +280 s samples showed the fixture thread still at 680 ticks and no pool or FastRPC session workers from the completed decode. |
| 00:52:10–11 | PID 21690, keyboard visible. Process CPU ticks 3234 → 3326, threads 40 → 47, RSS 221,708 → 223,216 KiB. Last HAL skin 41.1 °C, AP 48.7, battery 39.9, status 1. Battery service 40.1 °C, unplugged, 48%. These last readings include a HAL sample up to 5 s old. |
| 00:52:12 | Sensor read timed out. The passive +300 s memory read failed too. This was 298 s after my last test ended and 178 s after the session closed. All host activity stopped. The queued heat series never started. |
| 00:52:34 approximately | Next boot inferred from the new uptime. At 00:53:28 Samsung recorded SYSTEM_BOOT and SYSTEM_LAST_KMSG_2_20261226_005328_KP. |
| 00:55:10–29 | Read-only follow-up with the new serial, after permission. Android had been up for 156 s. Skin HAL 42.9 °C, status 3, AP 49.2, battery 40.4, unplugged, 47%. This is post-boot heat. Last app install still 00:45:16. No app launch. |
| 00:55:29 | The on-disk NPU record for that same app build had **running=true**, worked=true, supported=true, failures=0, crashes=0, wrong empty. The saved model was **large-v3**. No contemporaneous app crash appeared in the latest Android exit records. |

Hex commits that marker before a native load/self-check and before a native decode. The marker is normally cleared at the end of either operation. Combined with a confirmed new button press, no old handle and little time for speech before the reset, an interrupted **load or first encoder check** is much more likely than a post-✓ decoder failure. The marker cannot identify which native instruction ran. The earlier zero counters described the state after a completed run. The post-boot pending marker is separate from a counted app crash.

Read-only queries after the owner reported the phone back were limited to restart evidence and the relevant package, thermal and battery records. No untrusted app was started and no private user content is in this report.

```sh
serial=PHONE_SERIAL
adb -s "$serial" shell 'date; cat /proc/uptime; getprop ro.boot.bootreason; getprop sys.boot.reason; getprop persist.sys.boot.reason.history'
adb -s "$serial" shell dumpsys dropbox | grep -E 'SYSTEM_LAST_KMSG|SYSTEM_BOOT'
adb -s "$serial" shell dumpsys dropbox --print SYSTEM_LAST_KMSG_2_20261226_005328_KP
adb -s "$serial" shell dumpsys activity exit-info com.hex.droid
adb -s "$serial" shell 'run-as com.hex.droid grep -E "name=.(running|worked|failures|crashes|supported|wrong)" shared_prefs/npu.xml'
adb -s "$serial" shell 'run-as com.hex.droid grep whisperModel shared_prefs/speech.xml'
adb -s "$serial" shell dumpsys batterystats --charged com.hex.droid
adb -s "$serial" shell dumpsys thermalservice
adb -s "$serial" shell dumpsys battery
```

### What both boot records mean

Both Samsung Dropbox entries end in KP, consistent with a kernel-panic classification. Both surviving texts are bootloader output. Each has XBL reset reason and ABL BootReason 0x1C, HARD_RESET=1, KPDPWR=0, SMPL=0 and a separate BLDP reboot_reason 0x4. The first text came from the saved /tmp/hex-last-kmsg.txt and the second from the read-only Dropbox query above. The initial bootloader battery readings were 38.0 °C and 39.7 °C. Neither contains a kernel call stack, a named subsystem failure, an undervoltage report, or an explicit watchdog bite. The charger watchdog configuration line during boot is not a record of a previous watchdog firing. Both boots were classified simply as `reboot` by Android.

[AOSP’s boot-reason documentation](https://source.android.com/docs/core/architecture/bootloader/boot-reason) treats that value as a catchall and distinguishes explicit watchdog and kernel panic reasons. [Qualcomm’s older PON device-tree bindings in the Android kernel tree](https://android.googlesource.com/kernel/msm/%2B/refs/heads/android-msm-sunfish-4.14-android12/Documentation/devicetree/bindings/input/qpnp-power-on.txt) describe separate hard-reset controls and PMIC watchdog and undervoltage handling. They are not a decoder for this Samsung bootloader. I found no authoritative Samsung or Qualcomm mapping of **0x1C** for SM-S928B. A hard reset can follow a kernel fault, a watchdog or a power-controller event. These fields alone cannot distinguish them. The last sampled temperatures and statuses do not indicate a thermal shutdown. They do not rule out a fast transient or an unobserved hotspot.

## Upstream incident report draft

**Title — Samsung SM-S928B hard resets around Whisper large-v3 Q5_0 Hexagon startup with the microphone opening**

**Environment.** Galaxy S24 Ultra SM-S928B, Snapdragon 8 Gen 3, Hexagon v75, Android 17. Hex Droid 0.2.4 build 7 debug, arm64-v8a, NDK 27.2.12479018. [Whisper.cpp c331e9ca30b539cb5104150cabd654b6d6cd011c](https://github.com/ggml-org/whisper.cpp/tree/c331e9ca30b539cb5104150cabd654b6d6cd011c), ggml Hexagon backend, [llama.cpp b12974](https://github.com/ggml-org/llama.cpp/releases/tag/b12974) libggml-htp-v75.so, [FastRPC headers cee3789f0dad7238908acf3c6fded7d17a71ba6a](https://github.com/qualcomm/fastrpc/tree/cee3789f0dad7238908acf3c6fded7d17a71ba6a), vendor libcdsprpc.so. Hex patches split Whisper’s encoder to HTP and decoder to CPU, reuse a CPU pool, translate the HTP IDL calls and explicitly release the registry-held session. Model ggml-large-v3-q5_0.bin, 1,081,140,203 bytes. Standard was the other installed model. Automatic NPU enabled.

**Sequence observed, no further reproduction requested.** The owner had changed from Standard to Maximum, then dictated multiple paragraphs. Earlier file tests had succeeded (10 s Spanish, 3628–3785 ms after ✓, cold load plus check 4833 ms). Several live sessions also succeeded before the first reset. At about 00:11 local on 26 December the owner reported starting another Maximum dictation. A single Standard fixture request was sent near that event and lost communication before any completion log. No second process was running inference. On a subsequent guarded build, a Standard fixture completed, the NPU session closed at +120 s, and the system buffers were gone. Almost three minutes after closure, at approximately 00:52:12, the owner inadvertently tapped dictation with Maximum and Automatic still selected. The screen went black again. There was no in-flight fixture then. Both restarts were hard resets, with the matching KP boot records above. The second left a committed, unfinished app NPU marker. Neither surviving boot record includes a kernel stack. The test phone must not be used to reproduce this incident.

**Expected.** The encoder loads and checks its result, or the app gets an error it can handle. An unprivileged dictation should never reset the device. **Observed.** Two full-device resets associated with Maximum startup. No app exception, signed-PD rejection, DSP subsystem-restart trace, specific faulting FastRPC call, or failing allocation was recovered for either event.

**What differs between the working fixture and the keyboard**

| Factor | Evidence and interpretation |
|---|---|
| Recorder and routing | The debug fixture reads PCM and calls LocalSpeech.prepare then decode on its serial worker. The keyboard, Home, Quick Settings, speech request and recognition service go through MicCapture → ChosenSpeech → LocalSpeech for local Whisper. On key-down, one executor prepares the model while another creates VOICE_RECOGNITION AudioRecord, requests focus, checks for BLE/SCO headsets and optionally sets communication and preferred devices. Audio start and model loading can overlap. The fixture does none of that. The live audio path is a plausible timing or resource difference. There is no evidence Bluetooth was active or that recording created a second cDSP inference session. |
| Second session, idle timer and model changes | Hex already had one synchronized SpeechModel. An explicit change queues a release. Loading a different model frees the previous handle first. A generation check invalidates older idle deadlines. The first asynchronous request leaves some timing uncertainty, but a second Hex context is unnecessary to explain the second reset. That build had a JNI mutex, and the previous context had closed 178 s earlier. No large-v3 teardown leak was demonstrated. Per-run DMA fell from 610.6 to 511.6 MiB and then zero before the first reset. Driver-internal mappings are invisible. |
| Faster English model | Whisper loading frees Parakeet first. Opening Parakeet unloads Whisper. The ordinary path cannot keep both contexts live. No observation pointed to Parakeet in the failed starts. |
| Scheduling | The fixture’s executor and MicCapture’s transcription executor are ordinary Java workers, with different names and Android foreground restrictions. The observed keyboard process could run on fast cores, while the cold fixture encountered a background cpuset and a freeze. Affinity is applied to CPU decoder workers. No special higher load priority was found in the microphone code. This can change timing without identifying the fault. |
| Reads and DMA | Both paths open the same verified local file with the no-state loader. Whisper reads tensor bytes into host-backed storage or via a temporary buffer and ggml_backend_tensor_set. ggml allocates rpcmem blocks, obtains descriptors and maps them into the DSP domain with fastrpc_mmap. It does not map a contiguous 1 GB model file into the DSP. The largest observed block was about 501 MiB. Total process and system memory varied, but there is no confirmed LMK, IOVA exhaustion, growth across repeated releases, or tested hardware limit. A large mapping or self-check is a plausible sensitive stage. |
| Session identity | The pinned backend defaults to one HTP0 physical device, virtual index zero, requests DSPRPC_CONTROL_UNSIGNED_MODULE and uses an unsigned cDSP protection domain. Both routes use the same shim, device and policy. No evidence points to a change between signed and unsigned domains. |
| Power votes | In ggml-hexagon/htp/main.c, high_performance enables DCVS, requests bus and core TURBO through TURBO_PLUS, HMX TUR_L2 and sleep_disable=true. Burst disables DCVS and requests MAX corners. Both runs used high_performance. The request may keep the HTP awake while a model is retained. Actual residency and power rails were unavailable. No measured voltage transient, watchdog, brownout or DSP thermal fault ties those votes to a reboot. |
| Debug versus daily APK | Both affected installs were debuggable, as were previous successful fixture tests. Both routes share the native split library. R8 and resource shrinking in the daily build change Java packaging. There is no evidence that R8 caused either incident, and no basis to consider an optimized build safe without the exclusion. |

The guarded Standard runs also logged open_shell access and optional file-watcher errors, followed by a successful open and a method-3 error 0x80000414 on the dspqueue skeleton handle. Both checks scored 998 and both decoded successfully. During teardown the FastRPC notification worker logged 0xc on exit and the domain closed. These are observations from successful calls. They cannot identify the event at the lost end of either failed session. No visible cDSP restart or LMKD kill was correlated with the completed runs.

**Assessment.** The evidence strongly implicates **starting large-v3 on this Hexagon path** as a trigger. The exact driver, hardware or firmware failure is unresolved. A previous session, parallel benchmark, recording route or overheating alone has not been established as necessary. A kernel trace, a Qualcomm ramdump or an OEM decoding of the reset fields would be needed to assign a lower-level cause. This draft was not submitted.

## Containment and verification

This section records the immediate response to the second reset. [Private worker validation](npu-validation.md) supersedes the model restrictions and session tests below.

* Maximum is ineligible for NPU before driver preparation. The shared loader rejects that pairing again before file access and handle reuse. This applies to stored Automatic preferences, every dictation surface, speed diagnostics and fixtures. The same Maximum file uses the CPU subject to the existing RAM and smaller-model fallback rules. No user setting was changed. The localized model row, NPU setting and Diagnostics say why. The four-thread shipping CPU time was not measured. The faster six-thread comparison still needed 32.1 s for 10 s of speech.
* The single-context and failed-load cleanup changes are described above. Explicit release requests are coalesced and consumed before a new model is used, so a delayed trim cannot discard a replacement model. A failed HTP handle close or outstanding ggml rpcmem reservation prevents a new native session. The NPU memory check reserves 512 MiB for Standard and 1280 MiB for High above Android’s threshold on cold start, with credit only for the same warm weights. The existing 2304 MiB Maximum CPU rule remains. The 512 MiB guard includes margin over the observed Standard footprint. An independent **768 MiB aggregate cap** on actual rounded ggml rpcmem blocks includes the command queue and leaves headroom above High’s measured 550 MiB. This application guard is not a claimed hardware limit. Each block reserves its size before allocation and mapping. Allocation failure releases the reservation. The cap does not measure firmware or driver allocations outside ggml.
* **Standard** is reasonable to leave enabled. The lower shared footprint, successful checks and releases are encouraging. The first failed connection also coincided with a Standard dispatch, so these data cannot certify safety. **Turbo** remains eligible, but its safety is uncertain. [OpenAI’s model card](https://huggingface.co/openai/whisper-large-v3-turbo) describes the main reduction as a 32-to-4 decoder-layer change. The large encoder is precisely what runs on the NPU. Prior Turbo tests worked with 550 MiB shared, about 90% of the Maximum shared footprint, despite much lower CPU-side RAM. If a large encoder mapping or check is the trigger, Turbo may share the risk. If total RAM or a full decoder is decisive, the risks could differ. Turbo was absent here. I would favor Standard for daily use and would not call Turbo proven safe.
* The thermal stop, resumed keyboard use and second reset prevented the remaining synthetic runs. No new large-v3 NPU trial, CPU run, full heat session, forced trim, live 60 s microphone benchmark or five-minute post-release read was attempted afterward. I did not install the final APK or launch the app after the second reset. The owner’s last confirmed installation was the 00:45:16 debug build **without the Maximum exclusion**. It should not be used for Maximum NPU dictation. The lead engineer is handling the install. There were no files to remove from phone scratch storage.

Local verification used JDK 21. The full JVM suite passed (789 tests, zero failures, errors or skips), including stored model/backend order, memory thresholds, debug override isolation and Diagnostics. The host C++ test exercised exact and excessive reservations, cleanup on exceptions, ownership and failed closure. The optimized APK built successfully including the native import checks. The final exclusion, RAM limits and localized presentation were verified locally only.

```sh
./gradlew --console=plain :app:testDebugUnitTest
c++ -std=c++17 -Wall -Wextra -Werror -pthread app/src/test/cpp/npu-session-test.cpp -o "$work/post/session-test"
"$work/post/session-test"
./gradlew -I "$work/native.gradle" --console=plain :app:assembleDroid
```
