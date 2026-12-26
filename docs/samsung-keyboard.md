# Samsung Keyboard reference

How Samsung Keyboard (`com.samsung.android.honeyboard`, "Honeyboard") behaves and is built, as a spec to implement against. Researched 2026-12-25 from public sources; nothing here was tested on a phone.

## How to read this

Each claim carries its evidence type:

| Tag | Meaning |
| --- | --- |
| **[official]** | Samsung or Google documentation |
| **[code]** | Decompiled Samsung framework or keyboard code, or a published mod or forensic parser that depends on it |
| **[measured]** | Pixels measured by us in a screenshot Samsung published |
| **[press]** | One tech article or how-to site |
| **[community]** | Forum posts by users |
| **[inferred]** | Our conclusion from the other evidence |

"Not found" means we looked and could not verify it.

Decompiled framework code comes from [488315/samsung_framework](https://github.com/488315/samsung_framework), last pushed December 2024 (Android 14 generation, One UI 6.x). Keyboard internals come from mods written against these versions:

| Honeyboard version | Seen on |
| --- | --- |
| 5.9.20.89 | Last version known to include the Text editing panel ([source](https://github.com/ciall0o721/HoneyBoardTextEditing/blob/HEAD/docs/analysis.md)) |
| 5.9.30.97 | One UI 8, Android 16 ([source](https://github.com/ciall0o721/HoneyBoardTextEditing)) |
| 5.9.40.75 | One UI 9 stable, Android 17, S25 Ultra ([source](https://github.com/igorcv88/HoneyBoard-Tweaks)). Another mod lists the same build as One UI 8, Android 16–17 ([source](https://github.com/sampple-korea/honeyboard-x)) |

Settings live at Settings › General management › Samsung Keyboard settings.

## 1. Clipboard

### 1.1 Numbers

| Rule | Value | Evidence |
| --- | --- | --- |
| Items kept | **40** | [code] `MAX_DATA_COUNT = 40` in [`ClipboardConstants`](https://github.com/488315/samsung_framework/blob/HEAD/framework/sources/android/sec/clipboard/data/ClipboardConstants.java) |
| Items kept, some builds | **40 or 200**, chosen by a stock condition | [code] [DZIF hook map](https://github.com/igorcv88/HoneyBoard-Tweaks/blob/HEAD/docs/DZIF-hooks.md), 5.9.40.75. Single source; what selects 200 was not found |
| Pinned items | **20** (10 on Android 10 and older) | [official] [Samsung Japan](https://www.samsung.com/jp/support/mobile-devices/how-do-i-use-the-galaxy-clipboard); [code] `MAX_DATA_LOCK_COUNT = 20` |
| Time expiry | **None.** Items stay until evicted or deleted | [community] [Samsung US forum](https://us.community.samsung.com/t5/Suggestions/Implement-Auto-Delete-Clipboard-History-to-Prevent-Sensitive/td-p/3200743), [press] [Tom's Guide](https://www.tomsguide.com/computing/online-security/samsung-phone-security-flaw-leaves-passwords-exposed-protect-yourself-now). No auto-delete setting found up to One UI 9 |
| Maximum text length | Not found. A `SAFETY_STRING_LENGTH = 131072` constant exists; its use was not verified | [code] same constants file |

Sources disagree on the count. One user reports [24 visible items](https://r2.community.samsung.com/t5/Others/Feedback-on-Samsung-Clipboard-Feature/td-p/17749657), and SamMobile says [10 to 25](https://www.sammobile.com/news/what-is-clipboard-on-a-phone-keyboard-and-how-do-i-use-it/). Prefer 40: it is in Samsung's own code, and a search excerpt of Samsung Japan's page from November 2025 gave 40 (20 on Android 10 and older). The current page only states the pin limit.

### 1.2 Eviction

From the [hook map](https://github.com/igorcv88/HoneyBoard-Tweaks/blob/HEAD/docs/DZIF-hooks.md) **[code]**, 5.9.40.75:

- Trimming happens before a new item is inserted.
- At the limit, the oldest unpinned item goes. Pinned items are never evicted.
- Items copied on another device have origin 1 or 2. A new one replaces the previous item of the same origin, so remote copies do not pile up.
- The list is per Android user and ordered by timestamp.
- Deleting an item removes its database row and its media file.

Copying the same thing again probably moves it to the top instead of adding a second item **[inferred]**. The framework has `CLIP_DUPLICATED` and `CLIP_UPDATE_TIMESTAMP` events ([`SemClipboardManager`](https://github.com/488315/samsung_framework/blob/HEAD/framework/sources/com/samsung/android/content/clipboard/SemClipboardManager.java)), and forensic data shows rows whose only change was the timestamp ([ALEAPP](https://github.com/abrignoni/ALEAPP/blob/HEAD/scripts/artifacts/samsung_honeyboard_clipboard.py)).

### 1.3 What gets in

- **Text and HTML**, from any app.
- **Copied images**, for example Gallery › Copy to clipboard.
- **Screenshots**, automatically, when "Save screenshots to clipboard" is on. It is in Samsung Keyboard settings and needs Android 13 or later. Screenshots taken while it is off are not added later. **[official]** [Samsung Japan](https://www.samsung.com/jp/support/mobile-devices/how-do-i-use-the-galaxy-clipboard). The default state was not found.
- **Copies from other Galaxy devices** (text, images, video, files) on the same Samsung account, with Wi-Fi and Bluetooth on. They carry a device icon. **[official]** same page.

Deleting a screenshot from the clipboard does not delete it from Gallery **[official]**, so the keyboard keeps its own copy.

The history also fills while Gboard or SwiftKey is the active keyboard **[community]** ([forum](https://us.community.samsung.com/t5/Suggestions/Implement-Auto-Delete-Clipboard-History-to-Prevent-Sensitive/td-p/3200743)). The code in 1.6 explains why.

Whether Samsung skips clips marked sensitive (`EXTRA_IS_SENSITIVE`): not found.

### 1.4 The panel

Flow **[official]**, from the [Samsung Japan page](https://www.samsung.com/jp/support/mobile-devices/how-do-i-use-the-galaxy-clipboard), last updated 2026-09-17 with 2023 screenshots:

1. The clipboard button in the toolbar replaces the keys with the panel. The keyboard height does not change.
2. The header has a back arrow, the title "Clipboard", a pin button and a trash button.
3. Tapping an item pastes it.
4. **Pin** enters selection mode: an "All" checkbox, a selected count and "Done". Ticked items are pinned; unticking unpins.
5. **Trash** enters the same selection mode, then asks for confirmation. Deletion cannot be undone. "Delete all" is Trash › All › Delete.
6. After a copy, the copied content also appears in the toolbar strip for one-tap paste.

Layout **[measured]** from the [pin-step screenshot](https://images.samsung.com/is/image/samsung/assets/jp/support/mobile-devices/how-do-i-use-the-galaxy-clipboard/20230526-11.png). The dp column assumes a 360 dp wide screen, which the image does not state.

| Element | % of screen width | ≈ dp at 360 |
| --- | --- | --- |
| Columns | 3 (inferred: one tile shown, and three fit exactly) | |
| Tile width × height | 31% × 29% | 112 × 104 |
| Side margin | 1.2% | 4 |
| Gap between tiles | 2% | 7 |
| Header height | 12% | 42 |

- Tiles are rounded rectangles with a thin border. Text starts at the top left.
- A round backspace button floats at the bottom right.
- The pinned state is labelled in the header or on the item; exact placement was not verified.
- Sort order of pinned against recent items: not found.
- One UI 8.5 changed the panel's colours, not its structure **[press]** ([Sammy Fans](https://www.sammyfans.com/2026/01/18/one-ui-8-5-retouches-the-clipboard-theme/), search excerpt only).

The same history appears in the Clipboard edge panel, where pin and delete come up on long press **[community]** ([forum](https://us.community.samsung.com/t5/Galaxy-S23/Edge-Panel-Clipboard-won-t-allow-pin-or-individual-deletes/m-p/2836691)).

### 1.5 Pasting an image

Android's mechanism is the Commit Content API **[official]** ([guide](https://developer.android.com/develop/ui/views/touch-and-input/image-keyboard)):

1. The editor lists the MIME types it accepts in `EditorInfo.contentMimeTypes`.
2. The keyboard calls `InputConnectionCompat.commitContent()` with an `InputContentInfoCompat` holding a `content://` URI, a `ClipDescription` with the MIME type, and `INPUT_CONTENT_GRANT_READ_URI_PERMISSION`.
3. The editor opens the URI and reads the bytes.

We found no decompiled code showing Samsung Keyboard's own call, so its use of `commitContent` is **[inferred]** from behaviour that depends on the editor:

- Pasting works in Samsung Notes and WhatsApp and is refused in Google Docs. In Docs, a long press on the page and Paste does work **[community]** ([forum](https://eu.community.samsung.com/t5/mobile-apps-services/why-pasting-images-from-clipboard-works-only-on-some-apps/td-p/9879852)).
- On One UI 7, a user in that thread sees images in the panel that cannot be selected. Greying out unsupported items would look like this.
- A developer saw the toast "Can't enter this content here" when Samsung Keyboard did not deliver a GIF to their editor **[community]** ([Kotlin Slack](https://slack-chats.kotlinlang.org/t/22712663/hey-folks-i-m-having-trouble-with-gif-image-insertion-using-?t=v2), search excerpt only).

Samsung also has a private route. An app can call `SemClipboardManager.filterClip(type, OnPasteListener)`, and `paste(ClipData)` then hands it the clip directly **[code]** ([source](https://github.com/488315/samsung_framework/blob/HEAD/framework/sources/com/samsung/android/content/clipboard/SemClipboardManager.java)). Which apps use it was not verified.

### 1.6 The system service behind it

**[code]**, Android 14 generation:

```
app: ClipboardManager.setPrimaryClip(clip)
  └─ system_server: ClipboardService
       ├─ stores the Android primary clip (one item)
       ├─ schedules auto-clear (default 3,600,000 ms)
       └─ SemClipboardService.setPrimaryClip(clip)     ← every copy, whatever the keyboard
            └─ Honeyboard's own history
                 content://com.samsung.android.honeyboard.provider.RichcontentProvider/clipboard
```

- [`ClipboardService`](https://github.com/488315/samsung_framework/blob/HEAD/services/sources/com/android/server/clipboard/ClipboardService.java) calls the `semclipboard` service after every accepted `setPrimaryClip`. The active keyboard makes no difference.
- The step from `SemClipboardService` into the provider is **[inferred]**. The provider URI is a framework constant, a mod feeds the same provider "as Samsung's service does" ([`LocalClipboard`](https://github.com/Rocket-Space/rocket-morphe-patches/blob/HEAD/extensions/samsungkeyboard/src/main/java/org/ungoogled/samsungkeyboard/LocalClipboard.java)), and the method itself did not decompile.
- Android's one-hour auto-clear and Samsung's history are separate. The primary clip can expire while the history keeps the item.
- A Samsung app can set the `direct_clip` extra to add a clip to the history **without** replacing the primary clip.
- `SemClipData` types: text 1, image 2, HTML 4, intent 8, URI 16, URI list 32.
- The old `showDialog`, `dismissDialog` and `isShowing` clipboard UI calls have done nothing since Android 13. The panel now belongs to the keyboard.

Storage inside Honeyboard's private directory **[code]** ([ALEAPP](https://github.com/abrignoni/ALEAPP/blob/HEAD/scripts/artifacts/samsung_honeyboard_clipboard.py), seen on Android 13–15):

- `databases/ClipItem.db`, table `clip_table`: `id`, `time_stamp` (Unix ms), `type`, `text`, `html`, `uri`, `caller_app_uid` or `caller_package_name`, `user_id`. The current `Clip` entity also has `origin` and `pinned`.
- `clipboard/<13-digit ms>/clip`: one JPEG per image clip, with no file extension.

### 1.7 What a third-party keyboard can access

| Access | Possible? | Why |
| --- | --- | --- |
| Read the current clip, in the background too | Yes, as the default keyboard | [official] Android 10+ allows the [default IME or the focused app](https://developer.android.com/about/versions/10/privacy/changes) |
| Get told about every copy | Yes, while the process runs | [code] Listeners pass the same check in [AOSP `ClipboardService`](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/clipboard/ClipboardService.java) |
| Read without the "pasted from your clipboard" toast | Yes, as the default keyboard | [code] AOSP skips the notice for the default IME |
| Read a copied image | Usually | [code] `getPrimaryClip()` grants the reader access to the clip's URI, and the next copy revokes it. **Copy the bytes at once** |
| Read an image a system process put on the clipboard | May fail with `SecurityException` | [code] Android refuses URI grants whose source is the system UID ([analysis](https://github.com/HandLive/handlive/blob/HEAD/plans/20260925-implementation/reports/research-samsung-clipboard-images-2026-10-05.md), reviewer's note). Single source for Samsung |
| Read Samsung's 40-item history | **No** | [code] The provider answers only Samsung packages by name and signature ([mod notes](https://github.com/Rocket-Space/rocket-morphe-patches/blob/HEAD/extensions/samsungkeyboard/src/main/java/org/ungoogled/samsungkeyboard/LocalClipboard.java)) |
| Write to `SemClipboardManager` | **No** | [code] [`SemClipboardPolicy`](https://github.com/488315/samsung_framework/blob/HEAD/framework/sources/android/sec/clipboard/util/SemClipboardPolicy.java) requires a system app, the `ACCESS_SEMCLIPBOARD` permission or a Samsung signature |
| Stop Samsung's history from recording | **No** | [code] The copy is made in `system_server` |

Do not look for a way around the private service. Samsung treats it as a security boundary and patched an authorization bypass in August 2026 ([CVE-2026-21062](https://github.com/trickest/cve/blob/HEAD/2026/CVE-2026-21062.md)).

**Sensitive clips.** Android 13 added `ClipDescription.EXTRA_IS_SENSITIVE` (`"android.content.extra.IS_SENSITIVE"`). It hides the text in the system's copy preview; it does not block reading **[official]** ([guide](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)). Honouring it is the keyboard's job.

**Auto-clear.** AOSP clears the primary clip after 3,600,000 ms (one hour) by default **[code]**. A history must keep its own copy.

**Screenshots.** Options for a keyboard without Samsung's privileges:

| Option | Verdict |
| --- | --- |
| Android 14 `registerScreenCaptureCallback` | No. It is per activity and gives [no image](https://developer.android.com/about/versions/14/features/screenshot-detection) |
| `ContentObserver` on `MediaStore.Images` with `READ_MEDIA_IMAGES` | Works while the process runs. Needs **full** photo access: with Android 14's [partial access](https://developer.android.com/about/versions/14/changes/partial-photo-video-access), new screenshots are not included. Google Play restricts this permission |
| The primary clip | Unverified. Whether Samsung's screenshot setting also sets the primary clip is the first thing to test on the phone |

## 2. Multilingual typing

### 2.1 One language at a time

Samsung Keyboard has **one active language**. Predictions and corrections follow it, and the user switches by hand:

- Samsung's page says an added language changes "typing predictions and layouts", and describes only manual switching **[official]** ([Samsung Australia](https://www.samsung.com/au/support/mobile-devices/adding-second-language-to-keyboard/)).
- Users who mix languages report having to choose the language first and losing corrections when they forget **[community]** ([forum](https://eu.community.samsung.com/t5/mobile-apps-services/samsung-keyboard-language-selection/m-p/8307350/highlight/true)).
- An undated thread from the Android 8 period says simultaneous prediction existed earlier and was removed **[community]** ([forum](https://r1.community.samsung.com/t5/galaxy-note/bring-multilingual-typing-support-back/td-p/1528913)). Single source.

No sign of its return was found up to One UI 9, but no release note states its absence either.

### 2.2 Switching

- Language switching method: **Language key**, **Space bar swipe**, or **both** **[official]** ([Samsung Colombia](https://www.samsung.com/co/support/mobile-devices/galaxy-note20-how-to-choose-keyboard-language-change-method/)). The setting appears only with two or more languages.
- Swiping left or right on the space bar changes language. The space bar shows the active language's name, for example "Español (US)".
- Tapping the globe key goes to the next language. Holding it lists them all.
- Up to four languages can be active **[official]** ([Samsung UK](https://www.samsung.com/uk/support/mobile-devices/how-do-i-use-the-keyboard-on-my-phone), 2021). Not confirmed for newer versions.

### 2.3 Language data and corrections

- Every layout ships in the app. Only the prediction data is downloaded, per language **[code]** ([patch notes](https://github.com/Rocket-Space/rocket-morphe-patches/blob/HEAD/patches/src/main/kotlin/org/ungoogled/patches/samsungkeyboard/misc/LanguageDownloadsPatch.kt)). Without it, typing works but suggestions do not.
- After the One UI 8 update, the data had to be downloaded again **[community]** ([forum](https://eu.community.samsung.com/t5/galaxy-s24-series/missing-predictive-text-after-upgrading-to-one-ui-8-0/td-p/13298844)).
- Predictive text has a switch **per language** **[official]** ([Samsung US](https://www.samsung.com/us/support/answer/ANS10013525/)).
- Auto replace per language: a forum answer says languages can be added under Auto replace and Suggest text corrections **[community]** ([forum](https://eu.community.samsung.com/t5/mobile-apps-services/samsung-keyboard-language-selection/m-p/8307350/highlight/true)). Samsung's page shows only one switch. The per-language default was not found.

### 2.4 The engine

SwiftKey's, in the versions we could check **[code]**:

- **2015:** Samsung's older keyboard fetched language packs from `skslm.swiftkey.net` into `app_SwiftKey/` ([NowSecure](https://www.nowsecure.com/blog/2017/06/16/remote-code-execution-as-system-user-on-samsung-phones/)).
- **2026:** Honeyboard includes `libfluency-java.so`, the SwiftKey Fluency engine, and stores learned words in `dynamic.lm` and `learned.json` ([parser](https://github.com/h4vrut4/HoneyBoard-OffDevice-Parser)). ALEAPP reads that model from Samsung Keyboard's `app_SwiftKey` folder ([PR 1485](https://github.com/abrignoni/ALEAPP/pull/1485), merged October 2026).

Whether other engines serve some languages, whether XT9 was used, and the split by One UI version: not found.

### 2.5 Spanish

From Samsung's own screenshots for "Español (US)", layout "Qwerty Español (EUA)", One UI 7 or 8 style ([page](https://www.samsung.com/co/support/mobile-devices/galaxy-note20-how-to-choose-keyboard-language-change-method/), updated 2025-08-02) **[official]**:

- **Ñ is its own key**, right of L. The second letter row has 10 keys and lines up with the first, with no half-key indent.
- English keeps 9 keys in that row, indented by half a key.
- Accented vowels come from holding the vowel. Samsung says accents are either separate keys or appear on existing letters ([Samsung UK community](https://eu.community.samsung.com/t5/community-newsroom/multi-language-keyboard/ba-p/1464411)). The order inside the popup was not found.
- "Numbers and symbols" in Languages and types defaults to "Depends on language" in that screenshot.

**¿ and ¡** have no key on the current letter layout. Users report three ways **[community]** ([forum](https://r1.community.samsung.com/t5/galaxy-s/s%C3%ADmbolo-de-apertura-de-interrogaci%C3%B3n/td-p/25483664)):

1. `!#1`, then hold `?` for `¿`.
2. `!#1`, then `1/2` for the second symbol page.
3. Add them to the period key's custom symbols.

On the 2019 S10 layout they were hints on letters: `¿` on K and `¡` on L ([screenshot](https://images.samsung.com/is/image/samsung/assets/co/support/hhp/galaxys10/DisenoTeclado6.png)). Automatic insertion of the opening mark: not found.

## 3. Layout and metrics

### 3.1 Rows

Current Spanish portrait layout **[official]** ([screenshot](https://images.samsung.com/is/image/samsung/assets/co/faqs-help-contents/hhp/deslizar-para-escribir-teclado-samsung/01_Swipe-to-type.png)). The small hint in each key's top right corner is what a long press types:

```
toolbar   writing assist · emoji · translate · clipboard · settings · …
numbers   1  2  3  4  5  6  7  8  9  0
row 1     q+ w× e÷ r= t/ y_ u< i> o[ p]
row 2     a! s@ d# f$ g% h^ j& k* l( ñ)
row 3     ⇧  z- x' c" v: b; n, m?  ⌫
bottom    !#1  [globe]  ,  space  .  ⏎
```

- The globe key appears only when the switching method includes the language key.
- The Enter key shows the editor's action, such as "Done".
- With several languages or gestures active, older versions drew small arrows on the space bar.
- The microphone sits in the **navigation bar** at the bottom left, outside the key area.

First symbol page **[official]** ([screenshot](https://www.samsung.com/co/support/mobile-devices/galaxy-s21-how-to-use-custom-symbols-on-samsung-keyboard/)). It has the same characters, in the same positions, as the hints:

```
1 2 3 4 5 6 7 8 9 0
+ × ÷ = / _ < > [ ]
! @ # $ % ^ & * ( )
1/2  - ' " : ; , ?  ⌫
ABC  globe  ,  space  .  ⏎
```

Holding the period key opens a 6 × 2 popup of 10 replaceable symbols, an edit button and "…" **[official]** (same page):

```
✎ & ^ % $ #
… @ ' ! ? +
```

"Keep symbol panel open" leaves that popup up after the finger lifts **[press]** ([SamMobile](https://sammobile.com/news/one-ui-feature-focus-samsung-keyboard-tips-tricks-hidden-features), One UI 5).

### 3.2 Measurements

**[measured]** from the same [Samsung screenshot](https://images.samsung.com/is/image/samsung/assets/co/faqs-help-contents/hhp/deslizar-para-escribir-teclado-samsung/01_Swipe-to-type.png) (624 × 1077 px, screen 493 px wide). It is a support illustration, so expect an error of about 1 px (0.7 dp). Published dp values from Samsung: **not found**. The dp column assumes a 360 dp screen.

| Element | % of screen width | ≈ dp at 360 |
| --- | --- | --- |
| Letter key width | 8.1% | 29 |
| Horizontal gap | 1.6% | 6 |
| Column pitch | 9.7% | 35 |
| Side margin | 2.0% | 7 |
| Letter key height | 10.8% | 39 |
| Number key height | 8.9% | 32 |
| Vertical gap | 3.2% | 11 |
| Letter row pitch | 13.9% | 50 |
| Shift, backspace width | 11.8% | 42 |
| `!#1`, Enter width | 13.2% | 47 |
| Comma, period width | 8.1% | 29 |
| Space width, no globe | 47% | 169 |
| Space width, with globe | 39% | 140 |
| Toolbar height | 12.2% | 44 |
| Toolbar top to last row's bottom | 79% | 284 |

Design rules visible in these numbers: the number row is about 82% of a letter row's height; row 3 has a wider gap beside Shift and Backspace; function keys are darker than letter keys.

A [2021 UK screenshot](https://www.samsung.com/uk/support/mobile-devices/how-do-i-use-the-keyboard-on-my-phone) gives similar widths with a tighter vertical gap (2.2%) and a taller key.

### 3.3 Toolbar

- Default buttons vary by version. One UI 7 or 8, from the screenshot above: Writing assist, emoji, translate, clipboard, settings, "…". Samsung's text pages list emoji, stickers, GIF, voice input and settings ([US](https://www.samsung.com/us/support/answer/ANS10001592)).
- **At most 7 buttons** before "…" **[code]** ([patch](https://github.com/Rocket-Space/rocket-morphe-patches/blob/HEAD/patches/src/main/kotlin/org/ungoogled/patches/samsungkeyboard/sboard/FeaturePatches.kt)), matching **[press]** ([SamMobile](https://sammobile.com/news/one-ui-feature-focus-samsung-keyboard-tips-tricks-hidden-features)).
- "…" expands the rest as a labelled grid. Users drag buttons between the toolbar and the grid to reorder them.
- Seen in the expanded grid: Samsung Pass, Handwriting, Modes, Themes and third-party content such as Spotify or Bitmoji.
- One UI 8.5 removed Text editing, Extract text and Keyboard size from the grid and added Themes **[press]** ([SamMobile](https://www.sammobile.com/news/you-can-still-resize-samsung-keyboard-one-ui-8-5-just-not-as-quickly/)). Samsung confirms Extract text ([support page](https://www.samsung.com/ae/support/mobile-devices/i-cannot-see-the-extract-text-menu-in-the-samsung-keyboard-on-my-galaxy-s26-series/)).
- The toolbar can be turned off with the "Keyboard toolbar" switch **[official]**.
- While typing, suggestions take the toolbar's place. In the 2021 layout, a button on the left swapped the two **[official]** ([UK](https://www.samsung.com/uk/support/mobile-devices/how-do-i-use-the-keyboard-on-my-phone)). The current switching rule was not verified.

**Text editing panel** (Honeyboard 5.9.20 and older). It had arrow keys around a Select toggle, Cut, Copy, Paste, Enter, Home, Select all, End and Backspace. All actions use standard `InputConnection` calls. The [analysis](https://github.com/ciall0o721/HoneyBoardTextEditing/blob/HEAD/docs/analysis.md) lists every key's position as a fraction of the keyboard area **[code]**.

### 3.4 Size, modes and look

- **Modes:** Standard, One-handed (left or right), Floating, and Split in landscape or on wide screens **[official]** ([US](https://www.samsung.com/us/support/answer/ANS10001592)). Portrait and landscape have separate modes ([au manual, S25](https://www.au.com/online-manual/galaxy_s25/galaxy_s25_01/m_03_02_02.html)).
- **Size:** drag handles at the edges, a centre arrow to move the keyboard, plus Reset and Done **[official]**. Internally each mode has a `{smallest, default, largest}` table of fractions of a base size **[code]** ([patch](https://github.com/Rocket-Space/rocket-morphe-patches/blob/HEAD/patches/src/main/kotlin/org/ungoogled/patches/samsungkeyboard/sboard/FeaturePatches.kt)). The values were not found.
- **Transparency:** only for the floating keyboard **[official]** ([Philippines](https://www.samsung.com/ph/support/mobile-devices/how-to-use-keyboard-settings-on-your-galaxy-device/)). Range not found.
- **Layout switches:** Number keys and Alternative characters **[official]** ([Colombia](https://www.samsung.com/co/support/mobile-devices/galaxy-s10-how-to-configure-the-samsung-keyboard-design)). With number keys off, digits become hints on the top letter row **[community]**.
- **Look:** themes, high contrast keyboard (disables resizing in the 2021 version), and font size.

### 3.5 Settings list

One UI 7, Galaxy S25, in order, translated from the [au manual](https://www.au.com/online-manual/galaxy_s25/galaxy_s25_01/m_03_02_02.html) **[official]**:

Languages and types · Writing assist · Drawing assist · Predictive text · Auto replace · Suggest text corrections · Suggest emojis · Suggest stickers while typing · Text shortcuts · More typing options · Keyboard toolbar · High contrast keyboard · Theme · Mode · Size and transparency · Layout · Font size · Custom symbols · Swipe, touch, and feedback · Handwriting · Translation · Save screenshots to clipboard · Select third-party content · Reset to default settings · About.

Labels are our English renderings where Samsung's US page does not give one. Japan-only input options are left out.

## 4. Gestures and typing

### 4.1 Swipe, touch, and feedback

| Setting | Options and values | Evidence |
| --- | --- | --- |
| Keyboard swipe controls | No swipe gestures / Swipe to type / Cursor control. **One at a time** | [official] [Samsung NZ](https://www.samsung.com/nz/support/mobile-devices/enabling-swype-mode-in-samsung-keyboard-settings/) |
| Touch and hold space bar | No action / Cursor control / Voice input. Default not found | [press] [TechBone](https://www.techbone.net/samsung/galaxy/action-for-holding-the-space-bar), [SamMobile](https://www.sammobile.com/news/samsung-keyboard-tip-fix-typos-faster-cursor-control/) |
| Touch and hold delay | Short / Medium / Long / Custom slider. Default **about 300 ms**; other values not found | [press] [TechBone](https://www.techbone.net/samsung/galaxy/keyboard-touch-and-hold-delay), One UI 2–3, single source |
| Backspace speed | Repeat every **140 / 100 / 60 ms** (Slow / Normal / Fast), **halved while the key keeps repeating** | [code] [patch comment](https://github.com/Rocket-Space/rocket-morphe-patches/blob/HEAD/patches/src/main/kotlin/org/ungoogled/patches/samsungkeyboard/sboard/FeaturePatches.kt), 5.9.30–5.9.50. When the halving starts was not found |
| Touch feedback | Sound, Vibration, Character preview, each a switch | [official] [Samsung UK](https://www.samsung.com/uk/support/mobile-devices/how-do-i-use-the-keyboard-on-my-phone) |

One guide describes backspace speed as a [continuous slider](https://www.techbone.de/samsung/galaxy/tastatur-loeschen-geschwindigkeit-beim-halten-der-ruecktaste-aendern) on One UI 6, which disagrees with the three steps in the code. Vibration strength and sound volume are not in Samsung's keyboard settings pages; the values were not found.

### 4.2 Gestures

- **Hold space and slide** moves the cursor in all four directions **[press]** ([SamMobile](https://www.sammobile.com/news/samsung-keyboard-tip-fix-typos-faster-cursor-control/), December 2026). It is separate from "Keyboard swipe controls", so it can be combined with swipe typing. A quick swipe on space still changes language.
- **Two-finger swipe left undoes, right redoes** **[official]** ([Samsung Gulf](https://www.samsung.com/ae/support/mobile-devices/how-to-find-the-useful-features-of-the-samsung-keyboard-on-your-galaxy-phone/), June 2026). A One UI 2.1 guide says it needs swipe typing **off** and swipe controls set to Cursor control **[press]** ([Gadget Hacks](https://android.gadgethacks.com/how-to/use-samsungs-hidden-undo-redo-gesture-for-galaxy-devices-0384154)). Samsung's pages do not mention that limit.
- **Hold Shift and press Backspace** deletes forwards **[press]** ([SamMobile](https://sammobile.com/news/one-ui-feature-focus-samsung-keyboard-tips-tricks-hidden-features), One UI 5).
- **Double-tap Shift** turns on caps lock **[official]** ([UK](https://www.samsung.com/uk/support/mobile-devices/how-do-i-use-the-keyboard-on-my-phone)).

### 4.3 Typing help

**[official]**, from [Samsung US](https://www.samsung.com/us/support/answer/ANS10013525/) and [Samsung UK](https://www.samsung.com/uk/support/mobile-devices/how-can-i-personalise-and-turn-predictive-text-on-and-off-on-my-samsung-galaxy-device):

- **Predictive text:** three suggestions. Holding one offers to remove it. A new word is learned when followed by a space.
- **Auto replace:** the middle suggestion turns blue. Space or Enter applies it.
- **Auto spell check:** red underline with likely corrections.
- **Suggest text corrections:** green underline for grammar and phrasing, with a per-app list under Manage apps.
- **Auto capitalize:** first letter of each sentence.
- **Auto spacing:** adds a space after a chosen suggestion.
- **Auto punctuate:** double space types a period and a space.
- **Text shortcuts:** typing the shortcut shows the full phrase in the suggestion strip. It is inserted by tapping, not automatically.
- **Suggest emojis and stickers while typing:** shown in the strip. In 2020, emoji suggestions covered eight languages, including English and Spanish ([Samsung Spain](https://news.samsung.com/es/como-sacar-el-maximo-partido-al-teclado-de-samsung)).
- **Reset** can separately erase learned words, touch recognition data and cache ([US](https://www.samsung.com/us/support/answer/ANS10001592)). The touch data means key hit areas adapt to the user.

Defaults for these switches were not found.

## 5. Voice input and Galaxy AI

- **Two engines:** Samsung voice input (Samsung Keyboard only) or Google Voice Typing, chosen under Samsung Keyboard settings › Voice input **[official]** ([US](https://www.samsung.com/us/support/answer/ANS10001592)). Samsung's supports offline packs per language.
- **Where the mic is:** in recent versions, at the bottom left of the navigation bar, tied to "Keyboard button on navigation bar". Users report that the space bar's Voice input option also needs that button **[community]** ([forum](https://us.community.samsung.com/t5/Suggestions/Samsung-keyboard-Voice-Input/td-p/3149526)). Samsung's text still describes a toolbar mic.
- **Use:** tap, speak, tap again to stop. The text is cleaned up and punctuated at the end **[press]** ([BGR](https://www.bgr.com/2188515/cool-things-you-didnt-know-samsung-phone-keyboard-could-do/)).
- **Writing assist** (Chat assist before One UI 7) offers chat translation, composer, writing style, and spelling and grammar. It needs One UI 6.1 or later on supported models **[official]** ([US](https://www.samsung.com/us/support/answer/ANS10000943/)).
- From One UI 7, Writing assist also opens from selected text, **with any keyboard** **[press]** ([SamMobile](https://sammobile.com/news/one-ui-7-0-galaxy-ai-writing-tools-any-keyboard)). Hex users already have it, so there is no need to copy it.
- **Translate** in the toolbar turns the strip into a source field and puts the translation in the editor.

## 6. Keys Cafe (Good Lock)

Needs One UI 2.1 or later ([Samsung](https://news.samsung.com/global/customize-more-and-connect-better-with-the-updated-good-lock-app)). Version 1.8 is for One UI 8.

- Height, width and alignment **per key**; extra rows; QWERTY, QWERTZ or AZERTY ([SamMobile](https://www.sammobile.com/?p=16600262), 2025).
- Rearranged keys, changed long-press actions, and emoji or arrow rows ([Android Police](https://www.androidpolice.com/2020/10/18/hands-on-good-locks-keys-cafe-brings-extensive-keyboard-customization-to-samsung-phones/), 2020).
- Colours, key effects, sounds and photo backgrounds.
- Sticker maker and two typing games.
- One UI 8: typing statistics and custom keyboard gestures ([Samsung Members](https://r2.community.samsung.com/t5/Galaxy-Store-Apps-more/Keys-Cafe-Good-Lock-gets-a-major-upgrade-with-One-UI-8/td-p/20877740), [Sammy Guru](https://sammyguru.com/navstar-and-keys-cafe-updates-to-bring-new-features-for-one-ui-8-devices/)).

A forum user maps period + swipe up, down, left or right to `?`, comma and others **[community]** ([forum](https://us.community.samsung.com/t5/Galaxy-S26/Toolbar-Microphone-Button-Missing/m-p/3504032)). The full gesture list was not found.

## 7. What a third-party keyboard can replicate, and how

The API advice in this section is ours unless linked. Hex has `minSdk` 31.

### 7.1 Clipboard

Hex's `ClipboardRules` against Samsung today:

| Rule | Hex now | Samsung |
| --- | --- | --- |
| Recent items | 20 | 40 in total, pinned included |
| Pinned items | 20 | 20 |
| Expiry | 1 hour, unless pinned | None |
| Images, screenshots | No | Yes |
| Sensitive clips | Skipped | Not found |

Matching Samsung's expiry means keeping copied passwords that apps do not mark sensitive. That is Samsung's most criticised behaviour, so make it a choice (for example 1 hour, 1 day, never) and keep skipping sensitive clips.

**Reading an image clip:**

1. Register `OnPrimaryClipChangedListener`, and also call `getPrimaryClip()` when the keyboard opens, since copies made while the process was dead are missed.
2. Keep the current checks for sensitive clips and secure fields.
3. If the item has a `content://` URI, get its type from `ContentResolver.getType()` and accept `image/*`.
4. On a worker thread, copy the bytes to private storage **right away**, with a size limit. Catch `SecurityException` and `IOException`.
5. Store a small thumbnail for the grid.
6. Remove the file when the item is evicted, expires or is deleted.

**Pasting an image:**

```kotlin
val accepted = EditorInfoCompat.getContentMimeTypes(editorInfo)
val fits = accepted.any { ClipDescription.compareMimeTypes(mime, it) }
if (fits) {
    val uri = FileProvider.getUriForFile(context, "$applicationId.clips", file)
    InputConnectionCompat.commitContent(
        inputConnection, editorInfo,
        InputContentInfoCompat(uri, ClipDescription("image", arrayOf(mime)), null),
        InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null,
    )
}
```

- `commitContent` returning `true` means the editor took the request, not that the image is visible.
- If the editor takes PNG but the clip is WebP or HEIC, convert it first.
- Do not delete the file right after committing; the editor reads it later.

**When the editor does not accept images:**

1. Dim the tile, and explain on tap.
2. Optionally put the image back on the clipboard with `setPrimaryClip` and try `performContextMenuAction(android.R.id.paste)`. This may reach apps with their own paste code, such as Docs. It also adds the image to Samsung's history again.
3. Offer Android's share sheet as a last resort.

**Screenshots:** make them a separate opt-in that requests full photo access. Observe `MediaStore.Images` and accept only new rows in a Screenshots folder; confirm the folder name on the phone. Test first whether One UI already sends screenshots through the primary clip.

### 7.2 Feature map

| Samsung feature | Android API | Possible? |
| --- | --- | --- |
| Text history, pin, delete | `ClipboardManager` as default IME, private storage | Yes |
| Image history and paste | `ContentResolver`, `FileProvider`, `InputConnectionCompat.commitContent` | Yes, where the editor accepts images |
| Automatic screenshots | `MediaStore`, `ContentObserver`, `READ_MEDIA_IMAGES` | Partly; needs full photo access and a running process |
| Reading or changing Samsung's own history | `SemClipboardManager`, `RichcontentProvider` | **No**; Samsung signature only |
| Copies from other Galaxy devices | Reach Hex only if One UI sets the primary clip | Unverified |
| Clipboard edge panel | Edge panel belongs to One UI | **No** for this panel's data |
| Language on space swipe or globe | Own state; `InputMethodSubtype` optional | Yes |
| Both languages at once | Score candidates from both dictionaries, weighted by recent words | Yes, and **better than Samsung** |
| Ñ key, hints, accents, period popup | Own key views | Yes |
| Hold-space cursor | `setSelection`, or `sendDownUpKeyEvents(KEYCODE_DPAD_*)` for up and down | Yes |
| Two-finger undo and redo | `performContextMenuAction(android.R.id.undo / redo)`, then Ctrl+Z | Depends on the editor |
| Forward delete | `deleteSurroundingTextInCodePoints(0, 1)` | Yes |
| Backspace repeat | Own timer: 140 / 100 / 60 ms, then half | Yes |
| Auto replace, spacing, double-space period | `setComposingText`, `commitText` | Yes |
| Red and green underlines | `SuggestionSpan` on committed text; the editor decides | Partly |
| Vibration | `performHapticFeedback(KEYBOARD_TAP)` or `VibrationEffect` | Yes; Samsung's private patterns no |
| Floating, one-handed, split | Own layout plus `onComputeInsets` touch region | Yes |
| Mic in the navigation bar | That area belongs to the system | **No**; use the toolbar or space bar |
| Samsung voice input | Samsung Keyboard only | **No**; Hex has its own dictation |
| Writing assist | Text selection menu, One UI 7 and later | Already works with any keyboard |
| Samsung Pass panel | Private; use inline autofill | Partly, through the autofill service |
| Keys Cafe themes and layouts | Applies to Samsung Keyboard only | **No**; build equivalents |

### 7.3 Suggested targets for "like Samsung"

1. **Clipboard:** 3-column grid, 40 items, 20 pins, image tiles, header pin and trash with multi-select, a floating backspace, and a paste chip in the strip after copying.
2. **Spanish and English:** space swipe with the language name on the bar, Ñ key in Spanish only, and suggestions from both languages.
3. **Hints:** the exact long-press characters in 3.1, with ~300 ms delay. Add `¿` and `¡` somewhere easier than Samsung does.
4. **Metrics:** the percentages in 3.2, not the dp values, so the layout holds on every screen width.
5. **Backspace:** 100 ms repeat, dropping to 50 ms.

## 8. Check on the phone

These need the owner's Galaxy; no public source settles them:

1. Clipboard capacity: copy 45 short texts and count.
2. Screenshot path: with Hex as the default keyboard and "Save screenshots to clipboard" on, does a screenshot trigger `OnPrimaryClipChangedListener`, and is its URI readable?
3. Shape of image clips from Gallery and Samsung Internet: `adb shell dumpsys clipboard`.
4. Whether Samsung keeps clips marked `EXTRA_IS_SENSITIVE`.
5. Order of pinned items, and what an image tile looks like in an editor without image support.
6. Exact keyboard and key sizes: take a full screenshot and divide pixels by the density from `adb shell wm density`.
7. Short, Medium and Long hold delays, and when backspace speeds up.
8. Popup contents and order for vowels, `n`, `?` and `!` in Español.
9. Default state of the space-bar hold, screenshot and auto replace settings.
10. Whether two-finger undo works with Swipe to type on.
