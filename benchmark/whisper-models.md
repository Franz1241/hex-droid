# Whisper downloads on a Mac CPU

**For accuracy first, try Maximum on a phone with enough memory.** Both larger models got all 37 Spanish words and all 186 English words right here. That leaves too little evidence to choose between them in those languages. Large v3 made two fewer errors in Norwegian and has a small advantage on all four of the owner's languages in [Handy's broader FLEURS results](../docs/handy.md#which-q5-file) at Q8_0. Turbo cuts the file and working memory substantially. It still has 32 encoder layers, just like Large v3. Its decoder has four layers against 32, so expect more of a speed advantage when generating many tokens. Standard remains the faster default.

## Files actually measured

All three are from [ggerganov/whisper.cpp at 5359861](https://huggingface.co/ggerganov/whisper.cpp/tree/5359861c739e955e79d9a303bcbc70fb988958b1). Downloaded to temporary storage and checked locally with `wc -c` and `shasum -a 256` against the repository's LFS metadata. For each file a host HTTPS range request for the last 4,096 bytes followed the redirect to an allowed CDN, returned 206 with the expected Content-Range and matched the local bytes. The [catalogue in Hex](../app/src/main/java/com/hex/droid/speech/WhisperModel.kt) pins the same revision, sizes and digests. Handy's newer GGUF Q5_K_M file uses a different container and quantizer. Large v3 Q5_0 matches the legacy Handy GGML download byte for byte.

| Setting | GGML file | Bytes | SHA-256 |
|---|---|---:|---|
| Standard | [ggml-small-q5_1.bin](https://huggingface.co/ggerganov/whisper.cpp/blob/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-small-q5_1.bin) | 190,085,487 | `ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb` |
| High accuracy | [ggml-large-v3-turbo-q5_0.bin](https://huggingface.co/ggerganov/whisper.cpp/blob/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-large-v3-turbo-q5_0.bin) | 574,041,195 | `394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2` |
| Maximum accuracy | [ggml-large-v3-q5_0.bin](https://huggingface.co/ggerganov/whisper.cpp/blob/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-large-v3-q5_0.bin) | 1,081,140,203 | `d75795ecff3f83b5faa89d1900604ad8c780abd5739fae406de19f23ecd98ad1` |

## Host results

Apple M5 Pro, 24 GiB, CPU only. [Per-clip results](whisper-models.tsv) include the input digest, reference word count, edit counts, elapsed and process CPU milliseconds, and process high-water RSS in MiB. The first 40 rows use the [short corpus](corpus.tsv). The last is a separate 10.009 s Spanish test. Words and edit distance use [score.py](score.py), including case folding and accent retention. The language was supplied for each clip, with no hints, translation or text cleanup. No microphone, VAD or Android UI was involved. These are synthetic voices, 24 clean clips and 16 with a synthetic music bed. The existing generated WAVs matched [audio.tsv](audio.tsv) for 34/40 clips. IDs 05, 14, 15, 16, 33 and 35 differed. Each model heard exactly the same bytes here.

| Model | ES / 37 | EN / 186 | DE / 33 | NO / 29 | All / 285 | Median 1 thread | Median 4 threads | Peak RSS |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Small | 2.70% | 0% | 6.06% | 37.93% | 4.91% (14) | 2.81 s | 0.64 s | 402 MiB |
| Turbo | 0% | 0% | 3.03% | 17.24% | 2.11% (6) | 84.87 s | 21.96 s | 780 MiB |
| Large v3 | 0% | 0% | 3.03% | 10.34% | 1.40% (4) | 98.02 s | 24.80 s | 1,509 MiB |

Both thread counts gave the same word errors. Single passes were split into batches, some running at the same time on a busy Mac. Treat elapsed times as observations under that load. Weights were loaded once per process, outside the timer. Each decode created a fresh state. The 40-clip runs also allocated whisper.cpp's unused default state. The final app and the separate checks below omit it for both large models, saving a reservation of roughly 544 MB on Large v3. Peak RSS is the highest `getrusage(RUSAGE_SELF).ru_maxrss` through the short clips for either thread count, in bytes on macOS divided by 1,048,576. It includes the native process and is sensitive to compression and paging. Android needs additional room for the keyboard, Java heap, other apps and system services.

## What changed the decision

- **Encoder size.** Repeating the same 40 clips at four threads with small's window formula gave Turbo **329 edits** (275 EN, 18 ES, 14 DE, 22 NO). It repeated whole sentences. Large v3 had five edits, including an extra German error on 32. Both fail the existing no-clip-worse check, so both keep 1,500 frames even on short speech. Small keeps its measured margins unchanged.
- **Decoding.** On 02, 13, 26, 29, 37 and 39 (41 words), greedy, beam 5 and a separate test with segment timestamps plus a 0 through 1 temperature ladder in steps of 0.2 each had one error on Norwegian clip 37 and none on the other five clips for each model. Beam 5 raised the observed Large v3 peak to 1,983 MiB. The ladder borrows two Handy settings while retaining whisper.cpp's retry tests and Hex's limits. Neither experiment justified a change. Keep greedy, best-of one, one retry at 0.2, no prior transcript context, non-speech token suppression and timestamps only past 30 s. The per-window token cap is the smaller of 220 and 16 plus 15 per second rounded up.
- **Long recordings.** Using the final load path at four threads, [ess1k4 and es30l0m0m0](long.tsv) had 25 and 85 words respectively. Small made one error on each. Both larger models scored zero on both, including the 34.98 s clip spanning two windows. Together with 01, these checks peaked at 500, 721 and 1,486 MiB respectively.
- **Languages.** The model headers report 51,865 tokens and 99 languages for small, 51,866 and 100 for both v3 files. The added Cantonese token occupies 50358, moving translate/transcribe from 50358/50359 to 50359/50360. English, Spanish, Portuguese and French stayed at 50259, 50262, 50267 and 50265. [JNI](../app/src/main/cpp/hexspeech.cpp) and the [patch](../app/src/main/cpp/whisper-language-choice.patch) use language IDs and the model's token accessors. The 24-slot array bounds simultaneous candidates. The [rule](../app/src/main/java/com/hex/droid/speech/LanguagesISpeak.kt) works unchanged. With the other language last used, both large models chose English on 02 and Spanish on 26. Wrong-language probability peaked at 0.0008. A second pass with English, Spanish, Portuguese and French as candidates and the incorrect language first and last used returned zero word errors on those two clips for all three models. These checks do not establish real-world code-switching quality. [OpenAI documents Turbo's translation limitation](https://github.com/openai/whisper#command-line-usage), so a possible translation skips Turbo.

## Phone budgets

**No new phone or emulator measurements.** With the other benchmark jobs finished, a separate four-thread run decoded the same 10.009 s Spanish clip once per model, in sequence, with the final load policy. These timings exclude model load, hashing, microphone trim and editor insertion.

| 10 s speech | Mac elapsed | Mac process CPU | Mac peak RSS | Snapdragon 8-class estimate | Galaxy A23-class estimate |
|---|---:|---:|---:|---:|---:|
| Small | 2.12 s | 8.32 s | 419 MiB | 5–8 s | 10–21 s |
| Turbo | 14.66 s | 54.59 s | 726 MiB | 35–55 s | 70–145 s |
| Large v3 | 17.70 s | 68.73 s | 1,490 MiB | 42–67 s | 85–175 s if eligible |

The [OnePlus 12 report](README.md#on-real-phones) measured 7.919 s for small at 1,280 frames on a Snapdragon 8 Gen 3. Its encoder took 91% of that. Scaling to 1,152 frames for this clip suggests about 7.2 s, with 5–8 s as a rough planning range across flagships. For a [Snapdragon 695-class Galaxy A](README.md#estimate-for-a-mid-range-phone), take the two-thread guest full-window small median of 5.42 s, scale by 1,152/1,500 and divide by the guide's assumed 20–40% relative per-core throughput. Then multiply both small budgets by the Mac elapsed ratios (6.92× Turbo and 8.36× Large v3) and round.

These are low-confidence planning estimates from a single clip. Memory bandwidth, optimized instructions, thread scheduling, temperature and load can move a device well outside them. For comparison, [KittenML's different Q4_K runtime](https://github.com/KittenML/multimodal.cpp/blob/6e12c2580b4a18c641db632c51bb7675a615718c/docs/hardware/android.md) reports Turbo at 12.4 s on a Galaxy S25 and 37.9 s on an A36 for 11 s of English. Those numbers use a different engine, quantization and hardware. Many Galaxy A devices will never offer Maximum.

High requires 3 GiB and Maximum 6 GiB of Android-reported total RAM. That is roughly four times their observed greedy resident sizes, leaving space for the rest of the phone. Reported RAM can be lower than the advertised capacity. The second gate checks immediately before use, including warm decodes. Above Android's low-memory threshold, allow 1,280 MiB for High or 2,304 MiB for Maximum, crediting the file size if those weights are already loaded. This leaves hundreds of MiB over the native peaks for transient allocations and variation. A low-memory signal skips both. No gate can guarantee survival if the OS kills the process. A recoverable model error retries the same RAM recording on smaller installed models down to tiny. Only one model stays loaded. A switch, trim request or two minutes idle frees it.

## Reproducing the runs

Use [generate.py](generate.py) as described in the [benchmark guide](README.md) or reuse the same WAVs. Extract [whisper.cpp d1be6fd](https://github.com/ggml-org/whisper.cpp/tree/d1be6fde11ac6e0407606b4e42fe72d34add8037) and check the archive hash and apply all four patches in [CMake order](../app/src/main/cpp/CMakeLists.txt). Build static Release with armv8-a kernels, GGML_NATIVE, OpenMP, llamafile, Metal, Accelerate and BLAS off. Link [native.cpp](native.cpp) against those whisper and ggml libraries with Apple clang, C++17 and `-O2`. The harness recreates the decode options without the Android scheduling pool. In a work directory containing the binary `native`, the three files and `wavs/`, use the repository path in `HEX`.

```sh
awk 'NR>1 {print $1,$2}' "$HEX/benchmark/corpus.tsv" > short.list
printf 'ess1k4 es\n' >> short.list
for t in 1 4; do
  HEX_APP=1 ./native ggml-small-q5_1.bin "$t" short.list > "small-$t.tsv"
  HEX_APP=large ./native ggml-large-v3-turbo-q5_0.bin "$t" short.list > "turbo-$t.tsv"
  HEX_APP=large ./native ggml-large-v3-q5_0.bin "$t" short.list > "large-$t.tsv"
done
```

`HEX_APP=large` now uses the weights-only load. Use `HEX_APP=1` on a large model to test the shortened windows. For the six-clip checks pass `HEX_BEAM_5=1` or `HEX_SEGMENTS_LADDER=1` separately with `HEX_APP=large`. Use `HEX_LANGS=en,es` for the pair guard. For the four-language check use `HEX_CANDIDATES=en,es,pt,fr` with list entries `02 es` and `26 en` to put the wrong language first. No audio playback or network inference is needed.
