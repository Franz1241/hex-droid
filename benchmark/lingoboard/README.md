# Lingoboard as a candidate ranker: feasibility

**Recommendation (2026-12-25):**

- **No-go** for the fix on space, and no-go as a replacement for Hex's typing stack. On the same noisy taps, English + Español (`enes`) with Lingoboard choosing among its readings goes from 4.94% to 4.63% word errors in English; Spanish (7.95% to 7.86%) and spliced sentences (5.76% to 5.73%) don't change measurably. Alone, Lingoboard makes about twice as many errors or more, and leaves Spanish accents off.
- **Conditional go** for ranking the suggestion strip, as a Lab that is off by default. The right word is among three suggestions more often: before typing it, 19.5% to 24.6% (English) and 18.2% to 21.0% (Spanish); after one letter, 45.8% to 52.6% and 43.3% to 48.8%.
- **Conditions:** measure it on a real mid-range phone first (nothing here ran on one), and settle the training data's licences before distributing it.

Conversion works. The network runs on the ggml that Hex already links, matches PyTorch, adds a 1.17 MB library that passes the native import check, and needs a 28.2 MB model file.

## 1. What it is

A **left-to-right language model for short texts**, not a corrector: it takes token ids and returns a score for every next token. It never sees taps or keys and never outputs a corrected string. Candidates come from a separate word list and search, which upstream wrote in Swift and has not published.

| | |
|---|---|
| Network | LLaMA-style decoder: 26,485,248 parameters, 8 layers, 8 heads, width 512, SwiGLU 1,344, RMSNorm, rotary positions, tied embeddings, no biases |
| Input | `input_ids` int32 `[batch, time]`, at most 32 tokens, `<bos>` + text with no leading space |
| Output | logits `[batch, time, 3072]` |
| Tokenizer | byte-level BPE, 3,072 tokens, 2,805 merges. A word is 1 token about half the time and 3 or fewer in 90–99% |
| Languages | English, Spanish, French, Portuguese, Italian, Roman Urdu, Hinglish, Arabizi. Language tags exist in the vocabulary but the training config has `lang_tags: false`, and using them makes text less likely |
| Upstream's call | 12 candidates × 32 tokens, no cache, for each scoring |

**Word list** (`lingoboard_vocab.lbtrie`, 5.71 MB): 107,949 words in a trie over UTF-8 bytes. Each word has a frequency score, a byte saying which languages have it, and a byte saying in which it is *protected* from correction. It holds no taps or key neighbours. [`lingo_text.py`](lingo_text.py) documents the format, which was worked out from the file. 95.8% of the English held-out words and 91.5% of the Spanish ones are in it; Hex's bilingual model has 206,723 words.

**Protected words are why accents don't come back.** Of the 1,944 accented Spanish words whose plain spelling is also listed, 1,746 have that plain spelling protected: "tambien", "manana", "despues", "ano" stay as typed.

**Variants.** `pal6` is 6-bit palettized weights and `int8` is per-channel INT8, both Core ML with float16 activations. The published "19.45 MB", "25.52 MB" and "5.44 MB" are MiB: 20.40, 26.76 and 5.71 MB.

**Published claims, not reproduced:** 4.80 / 4.99 ms p50/p99 (`pal6`) and 4.28 / 5.54 ms (`int8`) in Swift on an Apple M4, for the 12 × 32 call; the compute unit isn't stated. 56.2% / 57.1% of synthetic typos corrected in English / Spanish while changing 0.30% / 0.40% of clean words. Core ML INT8 parity (cosine 0.99998) was reproduced here.

### Sources and licences

- Weights: [carneasado/lingoboard-26m](https://huggingface.co/carneasado/lingoboard-26m), pinned at `f5c09450d3ac7cea9cf0723a1c74b0d05ed8ba67`, created 2026-12-24. Every file matches upstream's `SHA256SUMS.txt` except `README.md`, edited later. The checkpoint holds tensors only and loads with `weights_only=True` (upstream's sample passes `False`; don't).
- Code: <https://github.com/Archdiner/lingoboard> **returns 404** (private, renamed or never published). No fork, mirror or archived copy was found, and the four other GitHub repositories of that name are unrelated. The network here was rebuilt from the tensor names and the Core ML graph.
- The [announcement](https://x.com/carne_asado/status/2136125000214102374) could not be read: X refuses automated requests.
- Licence: the model card's front matter says `license: mit`, and its "Licensing & Attribution" section says: *"Model code, training scripts, and Lingoboard weights are released under the **MIT License** for free, open-source use."* There is **no licence file or copyright line** to reproduce.
- Training data, same section: *"Training data mixes permissive corpora (MIT, Apache-2.0, CC0, CC-BY) with research/non-commercial Arabizi dialect corpora (CC BY-NC / unspecified) documented in `docs/DATA_ATTRIBUTION.md` in the main GitHub repository. Review upstream corpus licenses before commercial redistribution."* That document is in the missing repository, so **the corpora can't be checked**, nor the CC-BY attribution given.

## 2. Conversion and runtime

[`export_onnx.py`](export_onnx.py) writes one opset 18 graph with dynamic batch, time and past. The text before the word runs once and its key/value cache is reused for every candidate, instead of upstream's 384 positions a call.

### Parity with PyTorch

322 prompts from [`sentences.tsv`](sentences.tsv) (100 English, 100 Spanish, 122 mixed, written for this), 3,583 positions, through the cache:

| Build | File | max / mean abs logit diff | top-1 same | same top-3 set | mean KL, nats |
|---|---:|---:|---:|---:|---:|
| ONNX fp32 | 106.73 MB | 0.0000 / 0.0000 | 99.97% (ties) | 100% | 0 |
| ONNX fp32, fp16 weights | 53.77 MB | 0.0055 / 0.0005 | 99.97% | 99.92% | 0 |
| **ONNX dynamic INT8** | 27.45 MB | 0.5101 / 0.0439 | 97.38% | 91.57% | 0.0010 |
| ONNX 8-bit blocks | 30.33 MB | 0.2603 / 0.0288 | 97.80% | 95.26% | 0.0005 |
| ONNX 4-bit blocks | 17.88 MB | 2.0172 / 0.1358 | 92.05% | 79.24% | 0.0100 |
| **ggml q8_0** | 28.17 MB | 0.2211 / 0.0198 | 98.72% | 87.52% | 0.0002 |
| ggml q5_0 | 18.24 MB | 1.0168 / 0.0898 | 95.06% | 85.65% | 0.0040 |
| ggml q4_0 | 14.93 MB | 1.9718 / 0.1784 | 90.65% | 63.89% | 0.0159 |
| Upstream Core ML int8 | 26.76 MB | 0.2340 / 0.0197 | 98.44% | 86.16% | 0.0003 |
| Upstream Core ML pal6 | 20.40 MB | 0.5689 / 0.0546 | 97.01% | 80.04% | 0.0016 |

Static INT8 was not tried: dynamic INT8 already tracks the model, and fixed activation ranges usually do worse on transformers.

### Which runtime

Prebuilt arm64 libraries, run through the app's [`check-imports.cmake`](../../app/src/main/cpp/check-imports.cmake) with NDK 27.2:

| Runtime | arm64 `.so` | gzipped | Import check |
|---|---:|---:|---|
| ONNX Runtime 1.32.0 AAR | 36.31 + 0.12 MB | 13.75 MB | **Fails**: imports `prctl`, `dlopen`; 7 and 44 exports that aren't JNI |
| LiteRT 2.5.0 AAR | 6.18 MB | 2.62 MB | **Fails**: imports `prctl`, `dlopen`; 680 other exports |
| ExecuTorch 1.7.0 AAR | 9.71 MB | 3.56 MB | **Fails**: imports `prctl`. Exports are clean |
| **ggml, as the app builds it** | **1.17 MB** | **0.48 MB** | **Passes** |

**Use ggml.** [`ggml/`](ggml) is a working version on the app's pinned whisper.cpp source, with its patch and flags. Linked into `libhexspeech.so`, which already contains ggml, it should add less than the 1.17 MB it takes alone (not measured).

If ONNX Runtime were wanted anyway:

- **Build it from source**, as a static minimal build behind Hex's own JNI. Leaving out NNAPI removes three of its `dlopen` calls; `core/platform/posix/env.cc` has another in every build, which needs a patch like the one ggml has. A search of the core, MLAS and NNAPI sources found no call to `prctl`, so it probably comes from a dependency. This was not built. `required_operators.config` and the ORT-format model (28.63 MB) are ready for it.
- **Exempting the library** from the check would weaken what the check promises about a keyboard's process. Not recommended.
- NNAPI (deprecated since Android 15) and XNNPACK were not tested. Plain CPU is the simplest target for a graph this small with changing shapes.

LiteRT and ExecuTorch exports were not attempted once both failed the check and ggml passed it.

### Latency

One thread on an Apple M5 Pro, median ms. ONNX Runtime has KleidiAI off, because Apple's SME would flatter it.

| Step | ORT INT8 | ggml q8_0, `armv8-a` (app's flags) | ggml q8_0, dotprod | ggml q8_0, dotprod, 2 threads |
|---|---:|---:|---:|---:|
| Context of 8 tokens | 1.69 | 5.74 | 4.13 | 2.40 |
| Context of 24 tokens | 4.26 | 17.05 | 12.36 | 6.71 |
| 8 candidates × 2 tokens | 3.77 | 12.95 | 9.90 | 5.51 |
| 12 candidates × 4 tokens | 9.14 | 36.77 | 27.50 | 14.80 |
| 20 completions × 3 tokens | 11.87 | 46.79 | 35.48 | 18.89 |
| Upstream's 12 × 32, no cache | 62.45 | – | – | – |
| Session load | 36 | 5 | 5 | 3 |
| Peak memory | +161 MB | 40 MB (whole process) | 40 MB | 40 MB |

The ONNX Runtime peak includes loading the ONNX file and the 12 × 32 case; an ORT-format file would need less.

**Android estimates, not measurements.** They scale the dotprod column by clock and vector width: about 3.5–4.5× slower on a Galaxy A55-class Cortex-A78, 1.5–2.2× on a current flagship.

| ggml q8_0, dotprod | Mid-range, 1 / 2 threads | Flagship, 1 / 2 threads |
|---|---:|---:|
| 8 candidates × 2 tokens | 35–45 / 19–25 ms | 15–22 / 8–12 ms |
| 20 completions × 3 tokens | 124–160 / 66–85 ms | 53–78 / 28–42 ms |

Three things could break them: a background thread put on the small cores, which are several times slower; heat; and memory bandwidth. A load from cold storage reads 28 MB. None of this fits the main thread's budget (25 ms per key at p95) on a mid-range phone, so it has to run beside it.

## 3. Quality

[`evaluate.py`](evaluate.py) gives three systems the same taps, search and margins:

- **hex**: the bilingual n-gram model with its language lean, ported to Python ([`hex_decoder.py`](hex_decoder.py)) from the Kotlin as it stood on 2026-12-25. `enes.hextm` is byte-identical to the app's of that day (`dab4f46e…aac3`).
- **rescored**: hex decides *whether* to change a word; Lingoboard (weight 0.7) and the n-gram choose *which* reading goes in.
- **alone**: Lingoboard's own word list and network with its protected words. Upstream's thresholds are unpublished, so this is a reconstruction, not their app.

**How far to trust the baseline.** The port leaves out `likelierKey`, `ContextWords` and word joins, so it does a little worse than the app: 4.94 / 7.95 / 5.76% against the gate's 4.14 / 7.43 / 5.13%. Gains over the port may shrink over the app. Constants were chosen on half of `sentences.tsv`; the tables use the held-out sets and the other half.

### Word errors on noisy taps

| Set | Words | As hit | hex | rescored | alone | rescored − hex, errors (95%) |
|---|---:|---:|---:|---:|---:|---:|
| English | 13,870 | 33.81% | 4.94% | **4.63%** | 9.96% | −61 to −25 |
| Spanish | 13,301 | 40.17% | 7.95% | 7.86% | 20.16% | −39 to +15 |
| Spliced English/Spanish | 17,875 | 34.86% | 5.76% | 5.73% | 15.22% | −30 to +22 |
| Chat, English | 1,944 | 30.25% | 3.91% | 3.70% | 5.86% | −8 to −1 |
| Chat, Spanish | 1,728 | 36.17% | 6.19% | 5.61% | 14.81% | −20 to −2 |
| Chat, mixed | 2,334 | 31.41% | 7.07% | 6.43% | 11.01% | −26 to −5 |

The chat rows are only 50, 50 and 61 sentences, each typed with six noise seeds. Letting `alone` correct protected words helps it (English 6.53%, Spanish 16.06%, spliced 11.92%), still well behind. Letting Lingoboard also decide whether to change a word helps English and hurts Spanish: at full weight, Spanish goes from 6.21% to 9.08% of single words wrong.

### Languages and accents

- **Into the other language.** Out of 13,870 noisy English words, 54 came out Spanish with hex, 48 rescored and 113 alone. Out of 13,301 Spanish ones, 49, 52 and 168 came out English. In spliced text, Spanish turned English 61 times with hex and **75 rescored**.
- **Correct text typed exactly:** hex and rescored change the same words, 0.11% in English and 0.16% in Spanish; alone 0.30% and 0.28%. "the" never became "té" in the probes.
- **Accents left out by the typist** (all of them, ambiguous included): hex restores 66.3%, rescored 66.0%, alone **0.2%**.
- **Its accent sense is uneven.** It strongly prefers "tengo un año", "nos vemos mañana", "mi mamá está", "yo también". It prefers the wrong "creo que si" and "no se como", so the ambiguous cases, where context would help most, don't improve. It also undoes right ones in mixed text ("cuídate" to "cuidate", "llegó" to "llego").
- **Chat shorthand:** "xq no vienes" becomes "x no vienes" in hex and "q no vienes" rescored. Only alone keeps it.

### Suggestions

The intended word among three, with correct text before it, 300 held-out sentences per language and the chat test half. The n-gram offers its 12 likeliest words, Lingoboard adds its own likely words that are in Hex's lexicon, up to 20 in all, and both costs count equally:

| Set | Next word | After 1 letter | After 2 | After 3 |
|---|---:|---:|---:|---:|
| English | 19.5 → **24.6%** | 45.8 → **52.6%** | 60.1 → **66.0%** | 77.3 → 80.2% |
| Spanish | 18.2 → **21.0%** | 43.3 → **48.8%** | 49.0 → **55.2%** | 63.4 → 68.1% |
| Spliced | 15.9 → 18.2% | 38.8 → 41.4% | 47.9 → 51.4% | 68.0 → 69.1% |
| Chat, English | 18.6 → 29.2% | 46.9 → 59.6% | 66.1 → 79.7% | 87.3 → 95.6% |
| Chat, Spanish | 20.6 → 26.1% | 46.6 → 53.7% | 52.0 → 64.5% | 71.3 → 80.8% |
| Chat, mixed | 17.4 → 25.0% | 45.7 → 53.0% | 62.7 → 70.3% | 74.1 → 80.1% |

Every weight from 0.3 to 1 beats the n-gram on nearly every row, so this doesn't hang on the constant. The chat gains are larger, but those sentences were written for this test and are few.

## 4. Integration design

Nothing under `app/` was changed.

**Where it attaches.** A `CandidateRanker` interface, absent by default:

- `TypingWord.predictions`: rank the next words after a space. The first consumer.
- `TypingWord.strip`: rank `completionsAfter` and `completions` before they fill the pool. Ask the model for 12 instead of 2 or 3.
- `SpatialDecoder.decide`: leave it alone. If the English gain is wanted later, reorder `readings` after the margin test passes, never in `languageCost`, and only for text leaning English.
- `SwipeDecoder`: its readings could be ranked the same way when the finger lifts. Not evaluated.

Candidates always come from Hex's lexicon, so `NeverSuggest`, capitals, spellings and personal words keep working, and Lingoboard can't introduce a word of its own.

**Threads and timing.**

1. After a space, one worker thread runs the text before the cursor and keeps its cache.
2. After a letter, the n-gram strip shows at once, as now. The worker ranks the candidates for that exact text.
3. The result is used by the strip that already comes after `CHIP_PAUSE_MS` (100 ms). If it isn't ready, the n-gram's order stays. A late result is dropped when the text, token or cursor changed, so words don't jump under a finger.
4. Only the newest request waits; older ones are discarded.
5. `finish` runs on the main thread and **never waits**: it reads a finished result for the same text and token, or uses the n-gram.

Give the worker display priority and two threads, and build ggml's CPU code with dotprod chosen at run time. The app's `armv8-a` flags cost about 30%, and minSdk 31 doesn't guarantee dotprod.

**Memory.** Load on the first word field with the Lab on. Drop it in `HexKeyboard.onTrimMemory`, beside `SpeechModel.releaseSoon()`, and after the keyboard has been hidden for a while. Map the file rather than reading it: the reference copies it.

**Fields that bypass it.** Everything where `FieldTyping.words` is false (passwords, email), `exact` fields (URLs), `keyEvents` (`TYPE_NULL`), stand-in layouts, and languages other than `en`, `es` and `enes`. Fields that ask for no suggestions keep today's n-gram strip. Incognito fields may use it, since it learns nothing, but the cache must be cleared when the field closes and text must never be logged.

**Kotlin port.** `lingo_text.py`'s tokenizer is about 90 lines and matches Hugging Face's on 48,000 strings, a third of them random Unicode. The model goes through JNI. **Don't ship the trie**: Hex's word model covers more and has the accents, which saves 5.7 MB.

**Delivery.** Download on demand with a third `ModelStore` (name, size, SHA-256, pinned URL, Wi-Fi first); 28.2 MB doesn't compress away in the APK. The converted file needs a host, since upstream has only PyTorch and Core ML. `tokenizer_mobile.json` (97 KB) can ship as an asset, pinned as `verifyTypingModels` does. If the model were bundled instead, add `gguf` to `noCompress` and to that task's list.

**Steps**, each useful alone:

1. **Measure on phones.** Run `ggml/` on a Galaxy A5x and a flagship: speed after five minutes, memory. Stop if 12 completions take more than about 80 ms at p95 on the A5x. Build only.
2. **Settle licensing.** Ask the author for the repository, a licence file and `DATA_ATTRIBUTION.md`. Stop for Play distribution without them.
3. JNI bridge: about 200 lines of C++, 60 of Kotlin.
4. Tokenizer and its test against recorded vectors: 150 lines and a fixture.
5. `CandidateRanker`, worker, cache, cancelling: 250 lines, with a fake for JVM tests.
6. Hooks in `predictions` and `strip`; `TypingLatencyTest` with a slow fake ranker, to prove keys never wait: 150 lines.
7. `ModelStore` entry, Lab switch, strings, credits: 150 lines.
8. Replay of strip hits in `benchmark/typing`, through the real Kotlin, before turning it on for anyone: 150 lines.

**Main risks:** the training-data licences; an unproven day-old model whose source is missing; mid-range speed and battery; about 40 MB more memory in a keyboard's process; and a baseline that is still improving.

## Reproduce

Python 3.12 with torch 2.16.0, onnx 1.24.0, onnxruntime 1.32.0, onnxscript 0.7.2, numpy 2.5.5, gguf 0.19.0 and, for `--coreml` on a Mac, coremltools 9.0. Keep `$WORK` outside the repo; no model file belongs in it.

```sh
D=benchmark/lingoboard
python $D/download.py $WORK/hf --coreml
python $D/export_onnx.py $WORK/hf $WORK/out
python $D/export_gguf.py $WORK/hf $WORK/out
python benchmark/lingoboard/build-bilingual-model.py --out $WORK/enes     # $WORK/enes must exist

# ggml: whisper.cpp d1be6fde11ac6e0407606b4e42fe72d34add8037 in $WORK/whisper, with app/src/main/cpp/ggml-no-debugger.patch
cmake -S $D/ggml -B $WORK/mac -DWHISPER=$WORK/whisper -DCMAKE_BUILD_TYPE=Release -DARM_ARCH=armv8.2-a+dotprod
cmake --build $WORK/mac --target lingo
cmake -S $D/ggml -B $WORK/android -DWHISPER=$WORK/whisper -DCMAKE_BUILD_TYPE=Release -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake     # fails if the import check does
cmake --build $WORK/android --target lingo

python $D/parity.py $WORK/hf $WORK/out --coreml --ggml $WORK/mac/lingo
python $D/latency.py $WORK/out
$WORK/mac/lingo $WORK/out/lingoboard-q8_0.gguf 1 bench
python $D/evaluate.py $WORK/out $WORK/enes tune
python $D/evaluate.py $WORK/out $WORK/enes noisy --limit 2000         # add --unprotected for that variant
python $D/evaluate.py $WORK/out $WORK/enes sweep --limit 1000
python $D/evaluate.py $WORK/out $WORK/enes clean --limit 2000
python $D/evaluate.py $WORK/out $WORK/enes strip --limit 300
python $D/evaluate.py $WORK/out $WORK/enes probes
```

SHA-256 of the files an Android build would use:

| File | SHA-256 |
|---|---|
| `lingoboard-q8_0.gguf` | `25231cb4aeeaa9adf70723eceb9db0cb5001decf153b81e0c93f4aad06c71eb6` |
| `lingoboard-int8.onnx` | `ad6ea060ad69462dfead27d8c64e98b7a2b9404ec6d5a068c088927c2455a651` |
| `lingoboard-fp32.onnx` | `f03041fde88c827b8a2e179f3ae948856a2dcc0413ce5ff684b9c7db2159da72` |
| `tokenizer_mobile.json` | `f3a87a7f91807320920aa5e4545f9ef03422e506d15bb3a16ebb923e3dfdd16f` |
| `lingoboard_vocab.lbtrie` (not needed) | `ff72355243d132b7f3696a91791b4aa55666507f9382e3250067b9494b4774e5` |
