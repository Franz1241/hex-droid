# Automatic tap corrections · 26 December 2026

## What happened to Screenjhot

The original English and Automatic HXTM files both contained `screenshot` and `screenshots`. Each cost 108 eighths of a nat. In a fresh field the real four-language model returned only the literal and left it unchanged on space. A tap at the centre of J cost 148.63 for S, above the spatial cut-off of 9. S never entered that tap's choices. Losing it happened before the Automatic beam of 80 prefixes, the eight readings sent for language scoring, the confidence margin or initial-capital handling. A prefix completion could not match `screenj`. Equal-width slots then clipped the only suggestion.

The [JVM reproduction](../../app/src/test/java/com/hex/droid/typing/TapEditsTest.kt) checks the original spatial exclusion and the new strip, `Screenjhot · Screenshot · Screenshots`. Space selects `Screenshot`. The quoted literal shares the row by measured width, including empty slots. Android drawing and actual device latency remain untested.

## How it works

The ordinary spatial decoder already handles adjacent swaps, extra and missing taps, missed spaces and near-key slips. English also has explicit fixes such as `teh` and `recieve`. With spatial autocorrect enabled on Automatic, [TapEdits](../../app/src/main/java/com/hex/droid/typing/TapEdits.kt) walks only existing HXTM prefix ranges whenever there are fewer than two cheaper spatial candidates for an unknown or rare listed spelling. At three letters it tries a substitution anywhere, an adjacent swap, an extra tap or a missing letter. From eight letters it permits two edits. Exhausting the edit budget restricts the rest to exact letters and their accent variants. A held accent locks that position.

The distance penalty for substitution grows with key distance but stays finite. Longer words cost less per slip. Readings share the existing word and pair costs, language weights, output filter and literal margin. A confident spatial fix takes priority. Spelling-only changes require at least five letters, an unknown literal and a two-point lead. Words known in any selected language, personal and learned spellings are protected from these extra changes. The existing context and accent rules still work. If every three-key sequence, including word boundaries, occurs in at least ten dictionary entries of the same selected language, the literal gets a stronger prior. This helps unseen inflections such as `mantenedla`. A weaker suggestion remains tappable.

## Vocabulary

[Detailed Tatoeba exports](https://tatoeba.org/en/downloads) for all five languages, dated 19 December 2026, are the comparison corpus. [The audit](modern_vocabulary.py) verifies each SHA-256 and excludes held-out IDs and normalized sentence matches. It ranks lowercased NFC alphabetic tokens from each layout's alphabet, excluding compounds with apostrophes or hyphens. Ties sort by spelling. Names count. Each gap below means no scored entry for that language in Automatic. A literal-only spelling or an entry available only through a different language still counts as missing. This is coverage of the source used to build the supplement. It overrepresents names and translated examples and cannot estimate chat usage independently.

| Language | Missing from top 20,000 | Missing from top 50,000 | Remaining gaps |
|---|---|---|---|
| en | 497 (2.48%) → 425 (2.12%) | 6,306 (12.61%) → 5,906 (11.81%) | ziri, yanni, rima, skura |
| es | 1,379 (6.89%) → 656 (3.28%) | 9,268 (18.54%) → 7,917 (15.83%) | tom, tatoeba, sami, yanni |
| pt | 879 (4.39%) → 442 (2.21%) | 11,270 (22.54%) → 10,381 (20.76%) | fadil, tatoeba, h, c |
| fr | 736 (3.68%) → 398 (1.99%) | 9,796 (19.59%) → 8,429 (16.86%) | ziri, youba, yanni, tatoeba |
| it | 1,622 (8.11%) → 812 (4.06%) | 13,189 (26.38%) → 11,018 (22.04%) | ziri, yanni, tatoeba, mennad |

[Filtered counts](automatic-counts.tsv) are attributed to [Tatoeba contributors](../../app/src/main/assets/licenses/tatoeba-typing.txt) under [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/). Hex retained spellings and quantized costs. A scored addition needs at least four occurrences and dictionary or multi-author support, with separate capital evidence for names. Costs are at least 12 nats to limit repetition bias. Lower-confidence forms can join the validity list only. To avoid importing quoted foreign words, entries already scored in another language retain their original tags except for independently attested names and intentional chat terms. [FrequencyWords](https://github.com/hermitdave/FrequencyWords#license) was left out because its CC BY-SA 4.0 content would require sharing adaptations under compatible share-alike terms.

[Hex's chat list](automatic-chat.tsv) supplies missing words at 11.5–13.5 nats, including English `autocorrect` and `could've`, Spanish `jaja`, `finde` and `videollamada`, Portuguese `ecrã` and `ficheiro`, French `applis` and `balado`, and Italian `caricabatterie` and `videochiamata`. English already scored `emoji`, `wifi`, `podcast` and `whatsapp`. The builder applies the output exclusions and preserves existing costs within each language. New entries use ordinary unigram backoff. Distinct words grew from 421,086 to 426,566 with 1,779,439 pairs unchanged. The four pinned Automatic files grew from 23,949,010 to 24,265,278 bytes (+316,268), excluding the attribution notice. Single-language files are unchanged.

## Non-spatial edits

[nonspatial.py](nonspatial.py) starts from the gate's 2,000 held-out sentences per set. It picks one eligible word per sentence and cycles evenly through arbitrary substitutions, unequal adjacent swaps, deletions and insertions using the seed `hex-20261226-` plus the set name. Targets have at least three letters. Edits can create real words. Only the damaged word uses base keys for its accents, retaining ñ. Other letters use exact centres or an explicit hold. English and Spanish mixed sentences come from the gate's deterministic splices. All five languages are enabled with English and Spanish first. The score is the share of damaged positions restored in the final case-insensitive word alignment. The false-change rate comes from a separate replay of every clean sentence. Four French sentences had no eligible target.

| Set | Typos | Corrected | Clean words | False changes | Corrected counts in the four edit categories, in order |
|---|---|---|---|---|---|
| en | 2000 | 49.95% → 59.85% | 13870 | 0.180% → 0.029% | 42, 467, 236, 254 → 151, 468, 236, 342 |
| es | 2000 | 46.85% → 59.60% | 13301 | 0.135% → 0.105% | 42, 432, 234, 229 → 175, 436, 236, 345 |
| pt | 2000 | 45.50% → 56.10% | 12873 | 0.427% → 0.303% | 37, 411, 215, 247 → 162, 411, 216, 333 |
| fr | 1996 | 41.68% → 53.06% | 13661 | 0.198% → 0.154% | 31, 425, 166, 210 → 153, 426, 167, 313 |
| it | 2000 | 46.60% → 59.25% | 12025 | 0.200% → 0.150% | 46, 437, 227, 222 → 192, 441, 234, 318 |
| mix | 2000 | 46.35% → 57.65% | 17875 | 0.196% → 0.090% | 42, 433, 237, 215 → 160, 431, 239, 323 |

For mixed text the second pass requested the live strip after each letter and predictions after each space. After warming up on 100 sentences, 19,201 letters and 4,403 spaces remained. Host JVM p95 was 0.317 → 0.364 ms per letter and 0.686 → 0.612 ms per space. A repeat on the updated engine measured 0.305 and 0.595 ms.

[TypingLatencyTest](../../app/src/test/java/com/hex/droid/keyboard/TypingLatencyTest.kt) measured five-language p95 per key of 1.690 → 1.880 ms and slowest space of 2.308 → 2.487 ms in the baseline and final full-suite runs. Repeated runs ranged from 0.880 to 5.643 ms per key at p95 and 1.401 to 8.301 ms for the slowest space, within the 25 and 50 ms budgets. These measure host code and exclude the phone editor, rendering and display. The final JVM suite passed 789 tests, including 168 typing tests, nine in TapEditsTest. Both APK variants built successfully.

## Tap quality gate

The full gate returned status 1 before and after. The same three single-language checks failed each time. German and Italian restored 17.31% and 76.71% of unambiguous accents, and Bokmål changed 0.648% of clean words. Every Automatic configuration passed its requirements, including the guest critical cases. Every single-language row was unchanged. The previously quoted 4.203% and 7.796% belong to the dedicated English and Spanish layouts. The mixed figure of 5.220% belongs to two-language Automatic.

| Languages enabled · set | Noisy WER | Clean words changed |
|---|---|---|
| de | 5.705% → 5.705% | 0.192% → 0.192% |
| en | 4.203% → 4.203% | 0.346% → 0.346% |
| es | 7.796% → 7.796% | 0.113% → 0.113% |
| fr | 6.303% → 6.303% | 0.271% → 0.271% |
| it | 6.395% → 6.395% | 0.491% → 0.491% |
| nb | 5.131% → 5.131% | 0.648% → 0.648% |
| pt | 6.968% → 6.968% | 0.155% → 0.155% |
| 2 · en | 4.218% → 3.792% | 0.231% → 0.050% |
| 2 · es | 7.488% → 7.323% | 0.150% → 0.120% |
| 2 · mix | 5.220% → 4.862% | 0.229% → 0.106% |
| 4 · en | 4.009% → 3.699% | 0.202% → 0.043% |
| 4 · es | 7.623% → 7.496% | 0.143% → 0.113% |
| 4 · mix | 5.208% → 4.906% | 0.196% → 0.101% |
| 4 · pt | 9.656% → 9.477% | 0.427% → 0.311% |
| 4 · mix-pt | 7.961% → 7.747% | 0.462% → 0.350% |
| 4 · fr | 8.125% → 7.972% | 0.198% → 0.154% |
| 4 · mix-fr | 7.477% → 7.295% | 0.270% → 0.177% |
| 5 · en | 4.037% → 3.727% | 0.180% → 0.029% |
| 5 · es | 7.804% → 7.661% | 0.135% → 0.105% |
| 5 · mix | 5.270% → 4.945% | 0.196% → 0.090% |
| 5 · pt | 9.780% → 9.563% | 0.427% → 0.303% |
| 5 · mix-pt | 8.062% → 7.893% | 0.445% → 0.333% |
| 5 · fr | 8.184% → 8.045% | 0.198% → 0.154% |
| 5 · mix-fr | 7.521% → 7.388% | 0.254% → 0.160% |
| 5 · it | 7.418% → 7.202% | 0.200% → 0.150% |
| 5 · mix-it | 5.859% → 5.601% | 0.230% → 0.149% |

## Swipe

Typical paths on the same geometry, using [SwipeReplay](SwipeReplay.java). Four languages means English and Spanish plus Portuguese and French. Five adds Italian. The benchmark omits out-of-model targets and reports the historic English exclusion list separately. Adding vocabulary therefore changes the denominator. The last column compares first-choice hits on identical sentence, word position and target triples present in both runs. Four-language Spanish gained eight such hits while adding 33 newly eligible targets. Five-language Portuguese lost one shared hit. Top four includes the typed word and strip.

| Languages | Set | Scored paths | First right | Top four | Net hits / shared paths |
|---|---|---|---|---|---|
| 4 | en | 12515 → 12515 | 96.5% → 96.5% | 99.4% → 99.4% | +0 / 12515 |
| 4 | es | 12701 → 12734 | 93.5% → 93.4% | 98.9% → 99.0% | +8 / 12701 |
| 4 | mix | 16951 → 16975 | 94.1% → 94.1% | 99.1% → 99.1% | +12 / 16951 |
| 4 | pt | 11599 → 11619 | 92.5% → 92.5% | 99.1% → 99.1% | +0 / 11599 |
| 4 | fr | 12674 → 12689 | 92.1% → 92.2% | 98.8% → 98.7% | +14 / 12674 |
| 4 | mix-pt | 16371 → 16402 | 92.3% → 92.3% | 98.9% → 99.0% | +10 / 16371 |
| 4 | mix-fr | 17007 → 17027 | 91.9% → 91.9% | 98.7% → 98.7% | +13 / 17007 |
| 5 | en | 12515 → 12515 | 96.4% → 96.4% | 99.4% → 99.4% | +0 / 12515 |
| 5 | es | 12703 → 12736 | 93.3% → 93.3% | 98.9% → 98.9% | +4 / 12703 |
| 5 | mix | 16955 → 16979 | 94.0% → 94.0% | 99.0% → 99.1% | +9 / 16955 |
| 5 | pt | 11600 → 11620 | 92.3% → 92.2% | 99.0% → 99.0% | -1 / 11600 |
| 5 | fr | 12675 → 12690 | 92.0% → 92.1% | 98.7% → 98.7% | +13 / 12675 |
| 5 | it | 11015 → 11051 | 93.6% → 93.6% | 98.7% → 98.6% | +1 / 11015 |
| 5 | mix-pt | 16373 → 16404 | 92.1% → 92.1% | 98.9% → 98.9% | +4 / 16373 |
| 5 | mix-fr | 17010 → 17030 | 91.7% → 91.8% | 98.7% → 98.6% | +11 / 17010 |
| 5 | mix-it | 16258 → 16301 | 93.0% → 93.0% | 98.6% → 98.6% | +8 / 16258 |

## Examples

These [regression cases](tap-edit-cases.tsv) use the real five-language assets, with each phrase before the cursor supplied to the decoder. Results are the word on space, including capital letters. The final group checks preservation. The examples are deliberate checks, separate from the rates above.

| Set | Context | Typed | Before | After | After strip |
|---|---|---|---|---|---|
| en | — | Screenjhot | Screenjhot | Screenshot | Screenjhot, Screenshot, Screenshots |
| en | — | Jcreenshot | Jcreenshot | Screenshot | Jcreenshot, Screenshot, Screenshots |
| en | — | teh | the | the | teh, the, tech |
| en | — | recieve | receive | receive | recieve, receive, relieve |
| en | — | tonigt | tonight | tonight | tonigt, tonight |
| en | — | messsage | message | message | messsage, message, messuage |
| en | — | downloxd | downloxd | download | downloxd, download, downloads |
| en | — | autocorreqt | autocorreqt | autocorrect | autocorreqt, autocorrect |
| en | — | podcaqt | podcaqt | podcast | podcaqt, podcast, pódcast |
| en | — | impoqtaqt | impoqtaqt | important | impoqtaqt, important, importait |
| en | — | Screenhsot | Screenshot | Screenshot | Screenhsot, Screenshot, Screenshots |
| en | — | autocorect | autocorect | autocorrect | autocorect, autocorrect |
| en | — | emkji | emkji | emoji | emkji, emoji, émoji |
| es | — | qracias | qracias | gracias | qracias, gracias |
| es | — | gracjas | gracjas | gracias | gracjas, gracias, granjas |
| es | — | trabjao | trabajo | trabajo | trabjao, trabajo, trabajó |
| es | — | graciass | gracias | gracias | graciass, gracias, gracias a |
| es | — | tambien | también | también | tambien, también, tan bien |
| es | — | tambqen | tambqen | también | tambqen, también |
| es | — | españjl | españjl | español | españjl, español |
| es | — | teléfqno | teléfqno | teléfono | teléfqno, teléfono, teléfonos |
| es | — | videollqmada | videollqmada | videollamada | videollqmada, videollamada, videollamadas |
| es | — | comunicqciqn | comunicqciqn | comunicación | comunicqciqn, comunicación |
| es | — | mañna | mañana | mañana | mañna, mañana, maña |
| es | — | mesnaje | mensaje | mensaje | mesnaje, mensaje, menaje |
| es | — | videollamda | videollamda | videollamada | videollamda, videollamada, videollamadas |
| pt | obrigado pela | atenqao | atenqao | atenção | atenqao, atenção |
| pt | um | coraqao | coraqao | coração | coraqao, coração |
| pt | preciso de | inforqação | inforqação | informação | inforqação, informação, infração |
| pt | uma | ligaçqo | ligaçqo | ligação | ligaçqo, ligação |
| pt | — | minhha | minha | minha | minhha, minha |
| pt | muito | obrigdao | obrigado | obrigado | obrigdao, obrigado, obrigada |
| pt | uma | menssagem | mensagem | mensagem | menssagem, mensagem, massagem |
| pt | uma | ligacão | ligacão | ligação | ligacão, ligação, ligarão |
| fr | — | Bonjqur | Bonjqur | Bonjour | Bonjqur, Bonjour |
| fr | merci | beauqoup | beauqoup | beaucoup | beauqoup, beaucoup |
| fr | je parle | françqis | françqis | français | françqis, français, François |
| fr | mon | téléphqne | téléphqne | téléphone | téléphqne, téléphone, téléphoné |
| fr | le | garqon | garqon | garçon | garqon, garçon, gardon |
| fr | — | Bonjuor | Bonjour | Bonjour | Bonjuor, Bonjour |
| fr | mon | téléphne | téléphne | téléphone | téléphne, téléphone, téléphoné |
| fr | — | aujourdhui | aujourd'hui | aujourd'hui | aujourdhui, aujourd'hui |
| it | — | Buongiorqo | Buongiorqo | Buongiorno | Buongiorqo, Buongiorno |
| it | la | tastiqra | tastiqra | tastiera | tastiqra, tastiera, testiera |
| it | una | videochiqmata | videochiqmata | videochiamata | videochiqmata, videochiamata, videochiamate |
| it | — | universiqà | universiqà | università | universiqà, università |
| it | non so | perche | perché | perché | perche, perché, perchè |
| it | — | Grzaie | Grazie | Grazie | Grzaie, Grazie |
| it | un | messagio | messaggio | messaggio | messagio, messaggio, message |
| it | una | videochiamta | videochiamta | videochiamata | videochiamta, videochiamata, videochiamate |
| mix | necesito un | screeqshot | screeqshot | screenshot | screeqshot, screenshot, screenshots |
| mix | please send the | documeqto | documeqto | documento | documeqto, documento, document |
| keep | — | the | the | the | the, they, their |
| keep | — | té | té | té | té, términos, técnica |
| keep | — | si | si | si | si, sin, sino |
| keep | — | el | el | el | el, ella, ellos |
| keep | — | esta | esta | esta | esta, estado, estaba |
| keep | — | mas | más | mas | mas, mass, más |
| keep | — | Mary | Mary | Mary | Mary, Maryland, Maryann |
| keep | — | Madrid | Madrid | Madrid | Madrid, Madridista |
| keep | — | jaja | haja | jaja | jaja, jajaj, jajaja |
| keep | — | porfa | porfa | porfa | porfa |
| keep | — | finde | fin de | finde | finde, findes, finder |
| keep | — | adn | adn | adn | adn, adnate, and |
| keep | — | reunion | reunion | reunion | reunion, reunión, reuniones |
| keep | — | come | come | come | come, comercio, comercial |
| keep | — | emoji | emoji | emoji | emoji, emojis |
| keep | — | podcast | podcast | podcast | podcast, podcasts, podcasting |
| keep | — | wifi | wifi | wifi | wifi |
| keep | — | WhatsApp | WhatsApp | WhatsApp | WhatsApp |
| keep | — | mantenedla | mantenedla | mantenedla | mantenedla, mantenerla, mantenerlo |
| keep | — | exiliarme | exiliarme | exiliarme | exiliarme, exiliarse, explicarme |
| keep | — | cepillas | cepillas | cepillas | cepillas, capillas, cerillas |

Some ambiguity remains. `grajias` now offers `gracias` and `pantallqzo` offers `pantallazo` without changing either on space. After `una`, `notifiqa` previously stayed literal. It now offers Italian `notifica` but commits Spanish `noticia`. After Portuguese `um`, `abraqo` still selects `Abraão`.

## Reproduce on the host

Use JDK 21 and the Android SDK from the project instructions. The two checked-in vocabulary inputs are sufficient for an offline rebuild. Use a fresh swipe output directory if changing geometry.

```sh
python3 benchmark/typing/build-multilingual-model.py --check
./gradlew --console=plain :app:verifyTypingModels :app:testDebugUnitTest :app:assembleDebug :app:assembleDroid
python3 benchmark/typing/nonspatial.py --timing
python3 benchmark/typing/quality-gate.py all
python3 benchmark/typing/swipe-bench.py auto:en,es,pt,fr auto:en,es,pt,fr,it
```

For a source audit, place the five original SHA-matched exports in the directories named in [modern_vocabulary.py](modern_vocabulary.py) and run `python3 benchmark/typing/modern_vocabulary.py /tmp/hex-vocab-work`. The source service rotates snapshots. The audit rejects changed archives. Use `--write` only to regenerate the derived table and attribution, rebuild the Automatic files and refresh their SHA256SUMS entries. For before/after comparisons, save the original compiled engine and assets together before rebuilding. The non-spatial replay accepts `--classpath` and `--models` for that purpose.
