# Hex Droid settings inventory

The old Labs screen had 54 fixed switches across its three sections, including the switches inside row components. A clean install showed 52. The other two required the signature or hardware shortcut. This count excludes pickers, sliders, actions and one switch per learned word pair.

Each table names the new destination. **Old location** uses K for Keyboard, D for Dictation, L for Labs (including its Keyboard and Dictation groups), M for the in-keyboard Hex menu and A in the decision column for the page’s collapsed Advanced section. Defaults are the effective values on a clean install. An arrow marks a change. Keys use their stored names, in the typing or speech preferences. Component names identify switches Android stores itself. Actions have no key.

## Languages

| Key | Default | Old location | Decision and reason |
|---|---|---|---|
| `languages` | Derived from phone, layout and last choice | K, D | Move once here. Automatic typing and dictation share this ordered list, with two main languages. |
| `spoken` | Automatic | D, M | Move the dictation language here and keep the menu shortcut for a quick override. |
| `layout` | Automatic | K | Move here to pin a keyboard independently of speech. Automatic uses several supported languages or follows speech. |
| `arabicLayout` | Off → listed | L | Remove gate. Arabic keys type literally and belong in More layouts. |
| `koreanLayout` | Off → listed | L | Remove gate. Korean two-set keys compose syllables and belong in More layouts. |
| `hungarianQwerty` | Off → listed | L | Fold into More layouts as a Hungarian alternative with the same accents. |
| `compactGerman` | Off → listed | L | Fold into More layouts as a German alternative with umlauts on hold. |
| `listenForLanguage` | On | L | Move to A. Automatic can recognize which language you speak. Picking several languages enables it. |
| `recentLanguagesFirst` | Off | L | Move to A. Optionally put the three last manual picks first in the menu. |

## Typing

| Key | Default | Old location | Decision and reason |
|---|---|---|---|
| `autocorrect` | On | K | Keep on to correct spelling on space. |
| `spatial` | On | K | Keep under autocorrect because nearby taps help choose a correction. |
| `swipe` | On | K | Keep on for sliding through a word. |
| `autoCapitalize` | On | K | Keep on to follow capital requests from the text field. |
| `emojiSuggestions` | Off → on | L | Show emoji for matching English words without setup. |
| `emojiSearch` | Off → on | L | Find emoji by English name directly in the picker. |
| `emojiFavourites` | Off | L | Move to A. Pins and frequent emoji take an extra row. |
| `suggestSwearWords` | Off | K | Keep opt-in for profanity suggestions. Slurs stay filtered. |
| `learnWords` | Off | L | Move alongside the dictionary. Saving unfamiliar spellings there can affect other keyboards. |
| Personal dictionary | Android | K | Keep one link for words and typed shortcuts. Explain when Android lacks a dictionary screen. |
| `smartQuotes` | Off | L | Move to punctuation in A. Curly quotes affect typing and dictation. |
| `marksTakeFixSpace` | Off | L | Move to A. A comma or period can reclaim the space after a correction or expansion. |
| `marksKeepSpace` | Off | L | Move to A. Optionally replace the space after moving punctuation against a word. |
| `closingQuoteTakesSpace` | Off | L | Move to A. Optionally trim a space inside a closing quote. |
| `swipeDeleteLetters` | Off | L | Move to A. Delete can remove one letter after swiping instead of undoing the word. |
| `deleteWords` | Off | L | Move to A. Whole-word deletion while holding Delete is more destructive. |
| `deleteWordsDelay`, `deleteWordsSpeedup` | 500 ms, 20% | L | Keep with held Delete. Adjust its initial pause and acceleration only when enabled. |
| `adaptiveTouch` | Off | L | Move to A. Learning average tap positions should remain optional. Keep reset reachable after disabling. |
| `fastTaps` | Off | L | Move to A. Allow more error for quick taps and clear tuning on disable. |
| `letterSpaces` | Off | L | Move to A. Interpret low letter taps as missed spaces only by request. |
| `shiftedWords` | Off | L | Move to A. Try moving a whole mistyped word one key sideways. |
| `importedWords` | Off | L | A → Coming from another keyboard. Suggest words from a SwiftKey export. Keep import and removal together. |
| `swiftKeyLayout` | Off | L | Same group. Use Microsoft SwiftKey’s bottom row, held symbols and symbol pages for familiar muscle memory. |
| `testKeyboardOnHome` | Off | L | Move to A. The temporary practice field normally belongs with typing. |

## Layout & keys

| Key | Default | Old location | Decision and reason |
|---|---|---|---|
| `numberRow` | Off → on | L | Put digits above the letters for direct access. |
| `keyboardHeight` | Normal | K | Keep presets for fast resizing. |
| `customKeyboardHeight`, `customKeyboardHeightPercent` | Off, current preset | L | Move inside Height. Fine-tune the same size in 1% steps. |
| `letterSymbols` | Off | L | Move here. Show extra symbol hints only by choice. |
| `accentFirst` | On | K | Keep Hold a letter for to choose accents or the corner hint first. |
| `holdDelay`, `holdDelayCustom` | Default, 300 ms | L | Move here. Choose how long to hold keys, including custom timing. |
| `holdSpace` | Change language | L | Move here. Choose the language list, cursor or dictation for a still hold. |
| `spaceHoldCursor` | Off | Superseded | Keep only as a fallback when Hold space has no choice. A second switch would conflict. |
| `keyboardTools` | Off → on | L | Offer common shortcuts when the suggestion strip is free. |
| `toolsBetweenWords` | Removed | L | Back always reveals the toolbar while suggestions are showing. |
| `popups` | On | K, M | Move here and keep the quick menu. Show a preview above each letter. |
| `localCurrency` | Off | L | Move to A. Offer the region’s currency in place of the dollar. |
| `hexKeyLeft` | Off | L | Move to A. Put the microphone on the other side for left-handed use. |
| `keyColors`, `keyColor` | Off, Automatic | L | Fold into one color picker in A. Automatic follows the phone, a theme changes just the keys. |

## Sound & vibration

| Key | Default | Old location | Decision and reason |
|---|---|---|---|
| `silentKeys` | Off | L | Fold into Sound on keypress. Preserve an earlier mute choice. |
| `soundOnKeypress` | On | New | Keep key clicks independent of vibrations and speech cues. Silent and vibrate modes mute clicks. |
| `keyClickVolume`, `keyClickPercent` | Off, 50% → 80% | L | Fold the old volume gate into one preview slider. Keep saved values and the old enabled default of 50%. |
| `haptics` | On | K, M | Move here and keep the menu shortcut for key vibrations. |
| `keyVibration`, `keyVibrationPercent` | Off, 50% | L | Keep optional strength control where hardware supports it. |
| `holdClick` | Off | L | Move to A. Vibrate when a held key opens. |
| `slideTicks` | On | L | Move to A. Feel cursor steps and word selection while sliding. |
| `volumeInMenu` | Off | L | Move to A. Add Android’s volume panel to the Hex menu. |
| `dictationSounds`, `soundSet` | Off, Classic | L | Move here. Enable and preview recording cues independently. Kalimba is a sound set. |

## Clipboard

| Key | Default | Old location | Decision and reason |
|---|---|---|---|
| `clipboardHistory` | On | K, M opens clips | Move here. Keep recent texts and images locally and erase them when disabled. |
| `screenshotsSince` | Off | New | Add new screenshots locally only after opt-in and full photo permission. |
| `clipboardLifetime` | Never | K | Move with history. Expire unpinned clips and purge older ones immediately. |
| `offerCopied` | Off → on | L | Offer a recent eligible copy once for quick pasting. Keep sensitive clips excluded. |
| `clipboardKeys` | Off | L | Move here. Hold the shortcut to copy. Without history the shortcut pastes or copies, depending on clipboard contents. |

## Dictation

| Key | Default | Old location | Decision and reason |
|---|---|---|---|
| `cloud` | Off | D → Transcription | Keep local speech by default. Sending audio needs a deliberate choice and a key. |
| `cloudProvider`, `cloudAddress` | OpenAI, blank | D → Transcription | Keep provider and optional custom server together. |
| `cloudModel<provider>` | gpt-transcribe, whisper-large-v3-turbo or whisper-1 | D → Transcription | Keep separate model names for OpenAI, Groq and Custom. |
| API key in `cloud_keys` under the provider name, bound to its origin | None | D → Transcription | Keep encrypted key storage, clear and test controls with the server they affect. |
| `whisperModel` | Standard | D | Group local models and their download, retry and delete actions in Speech model. |
| `npu` | On | New | Use the phone’s NPU, in Dictation under Speech model. Shown on Qualcomm phones. |
| `fastEnglish` | Off | L, D status | Move to Speech model. Faster English requires an extra download and English-only dictation. |
| `pickModel` | Off | L | Move beside faster English. Measuring speed and automatically downloading need opt-in. |
| `style` | Polished | D, M | Keep writing style and its menu shortcut. |
| `clean` | On where supported | D, M | Keep removal of hesitations and repeats where rules exist. Verbatim bypasses cleanup and punctuation formatting, so those controls hide. |
| `translation` | Off | D, M | Keep optional and enable the control when Spanish is available. M can override one dictation. |
| `lowercase` | Off | D | Move to A. Lowercasing all text overrides normal casing. |
| `formatLists` | On | D | Move to A. Turn spoken list cues into formatted items. |
| `spokenPunctuation` | On | D | Move to A. Replace spoken mark names with punctuation. |
| `endWithPeriod` | On | D | Move to A. A final period is usual in prose. |
| `learnFixes` | On | L | Move here. Learn from immediate corrections and reuse them. Disabling preserves records. |
| `keepDictations` | On | New | Recent dictations on Home, in Dictation and in the Hex menu. Disabling deletes all three entries. |
| `dictationFixes`, `dictationFixesOff` | Empty, new pairs active | L | Group pair counts, individual switches and confirmed deletion under Dictation. Deletion also clears touch averages and fast-tap tuning. |
| `customVocabulary`, `vocabularyTerms` | Off, empty | D | Keep special spellings and enable them only when wanted. |
| `wordReplacements` | Empty | D → Custom vocabulary | Keep substitutions for speech beside the terms that enable them. |
| Words file, include learned | No file, off per export | D → Custom vocabulary | Keep open, save, share and undo together. Including learned fixes requires a choice. |
| `QuickDictationTile` | Off | L | Move to A. Dictate to the clipboard from Android’s Quick Settings. |
| `HexRecognitionService` | Off | L | Move to A. Let apps request recognition through Android’s speech service. |
| `SpeechRequestActivity` | Off | L | Move to A. Respond to another app’s voice-input screen and return the text. |
| `voiceOnly` | Off | L | Move to A. Offer a voice-only keyboard that can switch back after dictation. |
| `voiceBarFromMenu` | Off | L | Move to A. Collapse Hex’s own keys into a microphone bar from M. |
| `voiceBarFirst` | Off | L | Keep under the voice bar. Start collapsed until the user shows the keys. |
| `hardwareKeyboard` | Off | L | Move to A. Keep the mic, suggestions and corrections for physical keyboards. |
| `hardwareShortcut`, `hardwareShortcutHold` | Ctrl+Space, off | L | Keep with hardware support. Choose a dictation shortcut and optional hold-to-talk. |
| `signature`, `signatureText`, `signatureSameLine` | Off, Sent from Hex, off | L | Remove the unwanted sign-off and its special insertion and continuation rules. |

## Privacy, About and Home

| Key or action | Default | Old location | Decision and reason |
|---|---|---|---|
| `passwordManagerSuggestions` | Off | L | Move to Privacy. Let Android’s autofill service display its own suggestions. |
| Local data and cloud information | Read-only | Privacy | Keep the summary and policy. Group storage and app-access details so they remain easy to find. |
| Licences and version | Read-only | Privacy | Group under About with attribution and build information. |
| Diagnostics | Debug and Preview only | L | Move under About. Reports and measurements are troubleshooting tools. |
| Setup, Android keyboard settings | Actions | Home | Keep access to setup and the system keyboard picker without adding destinations. |
| Dictate, finish, cancel, copy and clear | Idle | Home | Keep the recorder and temporary result on Home. |
| Send feedback | Build key dependent | Home | Remove entry and capture UI. The upstream inbox does not serve this fork. Retain the feedback package. |
| `updates.automatic`, check now | Preview only, on | Home | Hide the upstream updater here. Retain the build-specific implementation without initiating upstream checks from this fork. |
| Menu actions | Contextual | M | Keep clipboard browsing, next keyboard, accent choices and one-shot language/translation actions close to typing. |

Derived state has no separate control. Examples include setup progress (`page`, `asked`, `enabling`), language history (`picked`, `lastUsed`, `recentLanguages`), pinned emoji, clipboard generation, import counts and revisions, rejected correction counts, tap tuning, model timing and `fastEnglishOffByHand`. Their owning controls above govern them.

## First visit

Count each switch, picker link, slider and collapsed group once. Exclude section headings, status text, the recorder and the temporary practice field. Conditional controls appear as their parent settings change.

| Page | Visible rows | What is included |
|---|---:|---|
| Home | 9 | Seven destinations, Android keyboard settings and setup |
| Languages | 4 | Three choices and Advanced |
| Typing | 10 | Four correction controls, three suggestions, two word controls and Advanced |
| Layout & keys | 9 | Four keyboard controls, three hold choices, keyboard tools and Advanced |
| Sound & vibration | 6 | Click, volume slider, haptics, strength, dictation sounds and Advanced |
| Clipboard | 5 | History, lifetime, screenshots, recent copy and clipboard keys |
| Dictation | 9 | Two recognition rows, three writing options, three word controls and Advanced |
| Privacy & about | 4 | Autofill, policy, licences and Advanced. Debug and Preview add Diagnostics for five rows. |

## Upgrade behavior

The five changed Boolean defaults are fallback values for the original keys. Reading them writes nothing, so an explicit earlier choice survives. The language pin stays in `layout` for typing and speech. A single edit removes the four old layout switches and records the preferred German and Hungarian arrangements in `layoutVariants`. Selecting the standard keys resets only that language. Choosing Automatic clears the pin and retains those per-language arrangements. Arabic and Korean no longer need an enabling switch. A dormant pin explicitly switched off stays on Automatic.

Home has seven destinations plus Android settings and setup. The keyboard’s settings tool opens Typing. Selecting an option returns to the parent page with its scroll position and open sections preserved.
