# Keyboard spacing on the Galaxy S24 Ultra

## Implemented

Option B is the default. At Normal on a 384 dp portrait display (1080 px at 2.8125 px/dp), faces measure **31.64 × 41.24 dp**, pitch **37.33 × 53.33 dp**, gaps **5.69 × 12.09 dp**, margins **8.18 dp**, corners **6.04 dp** and capital height **14.93 dp**. The space face is **180.62 dp** wide. These match the Samsung measurements in pixels. Per the owner's request, digits use the same full step as letters, adding 20 px over Samsung’s shorter digit row. With a 43.73 dp strip, the keyboard measures **317.87 dp** (894 px) before system insets, or **264.53 dp** (744 px) with Number row off.

Host renders from the layout rectangles with an illustrative toolbar show [letters](images/keyboard-letters.svg), [symbols 1/2](images/keyboard-symbols-1.svg) and [symbols 2/2](images/keyboard-symbols-2.svg). The original comparison below documents the earlier Hex layout.

## Original recommendation

**Keep the number row and Ñ. Choose the Samsung layout for this phone.** Hex Android took its dimensions from Gboard. Apple is a useful reference for the amount of space around each letter, but adopting the iPhone pages would put numbers, the period and several everyday symbols farther away.

On the supplied 1080 px renders, adjacent letters are separated by **15 px in Hex and 16 px in Samsung**. The much bigger differences are **22 vs 34 px between rows**, **13 vs 23 px at the edges**, and **46 vs 42 px of capital lettering** inside a *shorter* key. Hex puts six controls where Samsung puts five. Changing only the horizontal gap misses most of what the eye sees.

I recommend [option B](#b-samsung-spacing-and-symbols-recommended) as an optional layout, with the existing Hex strip and dictation gestures. It costs about **108 px of app space** relative to Mid-short. [Option A](#a-keep-the-current-touch-map) is a smaller way to test the visual effect at the current height.

## What the screenshots say

These are measurements of the owner's three cropped JPEGs, in portrait, dark mode. Image 1 is Hex with Number row on and Mid-short. It has Ñ and an English space label. Image 2 is Samsung Español (US). Image 3 is Samsung **English (US)** on page 1/2. The last two agree in size to the pixel. They do not establish that every language uses identical symbols.

**How to read the table.** Each entry is **px / estimated dp / % of screen width**, even for vertical distances. Pitch means centre to centre. Width and height are the bounding box of the coloured face. The side margin ends at the first visible face. Use the pixel column to reproduce this specific render.

| Portrait measurement | Hex letters | Samsung letters | Samsung symbols 1/2 |
|---|---:|---:|---:|
| Ordinary face width | 92 / 32.7 / 8.52% | 89 / 31.6 / 8.24% | 89 / 31.6 / 8.24% |
| Ordinary face height | 102 / 36.3 / 9.44% | 116 / 41.2 / 10.74% | 116 / 41.2 / 10.74% |
| Horizontal pitch | 106.9 / 38.0 / 9.90% | 105 / 37.3 / 9.72% | 105 / 37.3 / 9.72% |
| Vertical pitch, ordinary rows | 124 / 44.1 / 11.48% | 150 / 53.3 / 13.89% | 150 / 53.3 / 13.89% |
| Horizontal gap, typical | 15 / 5.3 / 1.39% | 16 / 5.7 / 1.48% | 16 / 5.7 / 1.48% |
| Vertical gap, ordinary rows | 22 / 7.8 / 2.04% | 34 / 12.1 / 3.15% | 34 / 12.1 / 3.15% |
| Gap before bottom row | 25 / 8.9 / 2.31% | 34 / 12.1 / 3.15% | 34 / 12.1 / 3.15% |
| Left and right margins | 13 / 4.6 / 1.20% | 23 / 8.2 / 2.13% | 23 / 8.2 / 2.13% |
| Corner radius, fitted | ≈19.7 / 7.0 / 1.82% | ≈17 / 6.0 / 1.57% | ≈17 / 6.0 / 1.57% |
| Capital ink height, flat tops | 46 / 16.4 / 4.26% | 42 / 14.9 / 3.89% | No letters on main keys. # ≈42 / 14.9 / 3.89% |
| Number face height | 94 / 33.4 / 8.70% | 96 / 34.1 / 8.89% | 96 / 34.1 / 8.89% |
| Number top to next face top | 116 / 41.2 / 10.74% | 130 / 46.2 / 12.04% | 130 / 46.2 / 12.04% |
| Strip or toolbar | 124 / 44.1 / 11.48% | 123 / 43.7 / 11.39% | 123 / 43.7 / 11.39% |
| Keyboard top to first face | 141 / 50.1 / 13.06% | 145 / 51.6 / 13.43% | 145 / 51.6 / 13.43% |
| Space width | 413 / 146.8 / 38.24% | 508 / 180.6 / 47.04% | 508 / 180.6 / 47.04% |
| Top through last face | 734 / 261.0 / 67.96% | 841 / 299.0 / 77.87% | 841 / 299.0 / 77.87% |
| **Total visible, including navigation area** | **858 / 305.1 / 79.44%** | **966 / 343.5 / 89.44%** | **966 / 343.5 / 89.44%** |

**Density is inferred.** A 1080 px render alone does not determine dp. At 384 dp wide it implies 1080 / 384 = **2.8125 px/dp** (450 logical dpi). Independently, 15 / 5.33 ≈ 2.81 and 102 / (50.3 × 0.92 − 10) ≈ 2.81. This scale also predicts all five Hex row positions after rounding. At 412 dp the 400 dp breakpoint would instead predict a 136 px letter step and 111 px faces. I used the same scale for all three images. The panel's 1440 physical pixels and 6.8-inch diagonal do not determine Android's logical density.

**Reproduction.** With the image origin at top left and exclusive right/bottom edges, the keys occupy these intervals. The leading 16, 34 and 19 px respectively are outside the keyboard.

| Image, dimensions | Toolbar y | Numbers y | Three main rows y | Bottom y | First two main keys x |
|---|---|---|---|---|---|
| Hex, 1080 × 874 | 16–140 | 157–251 | 273–375, 397–499, 521–623 | 648–750 | 13–105, 120–212 |
| Samsung, 1080 × 1000 | 34–157 | 179–275 | 309–425, 459–575, 609–725 | 759–875 | 23–112, 128–217 |
| Samsung 1/2, 1080 × 985 | 19–142 | 164–260 | 294–410, 444–560, 594–710 | 744–860 | 23–112, 128–217 |

I segmented connected bright regions below the strip at mean RGB >38 for Hex and >19 for Samsung, checked straight-edge runs and averaged pitch across nine intervals. One Hex gap is 14 px. Some Samsung third-row keys are 88 px. I fitted a circular corner to median, intensity-normalized corner patches from the two full rows and measured ink above mean RGB 150 on flat capitals such as E, F and H. Q tails, round overshoot and Ñ's tilde are excluded. Allow about ±1 px for edges/ink and ±1–2 px for radii. Samsung's toolbar has a visible boundary. Hex's lower strip edge comes from code and the icon centre because its background is continuous.

The unbroken bottom colour hides the exact system boundary. Hex's computed content height is 124 + 6 + 116 + 3 × 124 + 130 + 18 = **766 px** (272.4 dp, 70.93% width), leaving 92 px. With the same inset, Samsung would be **874 px** (310.8 dp, 80.93%). This latter split is an estimate. The measured top-to-last-face difference of 107 px survives any reasonable choice of bottom boundary.

### How much of the cell looks occupied?

| Ordinary interior key | Hex | Samsung, both pages |
|---|---:|---:|
| Rectangle area / pitch area | 70.8% | 65.5% |
| Rounded face area / pitch area | ≈68.3% | ≈64.0% |
| Typical horizontal gap / face width | 16.3% | 18.0% |
| Vertical gap / face height | 21.6% | 29.3% |
| Capital ink / face height | 45.1% | 36.2% on letters |
| Vertical room above + below a flat capital | 56 px | 74 px |
| Face / gap, median sRGB in JPEG | `#32373D` / `#191C21` | `#312E3F` / `#0A0A0A` |
| Face-to-gap relative luminance contrast | **1.42∶1** | **1.50∶1** |

Rectangle fill is width × height / (pitch X × pitch Y). Rounded fill subtracts (4 − π) × radius² from the numerator. These ratios describe visible separation. They cannot predict hit probability. Colour samples are from clear upper face interiors and channels between keys. Contrast uses linearized sRGB and (lighter luminance + 0.05) / (darker + 0.05), following the [W3C definition](https://www.w3.org/TR/WCAG22/#dfn-contrast-ratio). The ratio compares two surfaces. Text legibility is a separate question. Hex's dark resources are [slightly different from the compressed JPEG](../app/src/main/res/values-night/colors.xml#L5). Samsung's advantage in contrast is modest. The **18 px more room around the letter** and the **12 px wider horizontal bands between rows** stand out more.

Samsung also gives Shift and Delete 125 px faces with 32 px next to Z and M. Hex uses 145 px faces with 15 px gaps. The [earlier Samsung study, §§3.1–3.4](samsung-keyboard.md#32-measurements) found very similar proportions on a support illustration. Its globe/comma configuration differs from this phone. The owner's images take precedence here.

## Where Hex gets its measurements

[README introduction](../README.md#hex-for-android) (line 3) explicitly credits **Gboard 15.1**, measured on an emulator at 13 screen sizes. [Settings](../README.md#settings) (line 70) explains Height, Custom height, Number row, held symbols and SwiftKey. The provenance is mixed across the product. The **Android sizing algorithm is Gboard-derived**. Several language layouts, hold lists and optional themes came from the sibling iPhone Hex. The Android typing benchmark also uses an iOS reference plane. None of those makes the Android rows Apple-sized.

Source links below point into the Android keyboard package. Line ranges identify the relevant declarations in this checkout.

| Part | What actually sets it |
|---|---|
| Screen breakpoint | [KeyRows.kt 14–24, 42–51](../app/src/main/java/com/hex/droid/keyboard/KeyRows.kt#L14) uses smallest screen width in dp. Portrait base pitch / face height is 48 / 37.7 below 360, 50.3 / 40.3 from 360 to 399 and **58.9 / 47** from 400. The README and measurement comment round the last pair to 59 / 46.9. Runtime uses [KeyboardLayout.kt 115–141](../app/src/main/java/com/hex/droid/keyboard/KeyboardLayout.kt#L115). |
| Across the screen | [KeyRowLayout.kt 8–15, 33–56](../app/src/main/java/com/hex/droid/keyboard/KeyRowLayout.kt#L33) uses the available row width W. X pitch = (W − 2 × 1.9) / columns. Face width = span × pitch − 5.33. Outer margin = 1.9 + 5.33/2 = **4.565 dp**. Edges round separately. [KeyboardLayout.kt 183–187](../app/src/main/java/com/hex/droid/keyboard/KeyboardLayout.kt#L183) and [KeyPlaneView.kt 454–474](../app/src/main/java/com/hex/droid/keyboard/KeyPlaneView.kt#L454) centre short rows and flank Z–M with 1½ cells each. |
| Letters and accents | [KeyboardLetters.kt 7–44](../app/src/main/java/com/hex/droid/keyboard/KeyboardLetters.kt#L7) gives English 10/9/7 and Spanish and Automatic 10/10/7 with Ñ. The comments attribute e.g. Hungarian, Swedish, Turkish, Arabic and Korean rows to iPhone Hex. [LetterFeedback.kt 155–204](../app/src/main/java/com/hex/droid/keyboard/LetterFeedback.kt#L155) includes the Portuguese holds. [KeyColors.kt 8–21, 62–70](../app/src/main/java/com/hex/droid/keyboard/KeyColors.kt#L8) credits iPhone Hex's optional palettes. |
| Height and numbers | [KeyboardSize.kt 5–44, 82–87](../app/src/main/java/com/hex/droid/keyboard/KeyboardSize.kt#L5) scales the base pitch, retaining the base gap. Custom height allows 75–125% in 1% steps. [KeyRows.kt 26–40](../app/src/main/java/com/hex/droid/keyboard/KeyRows.kt#L26) then compresses the upper rows. [KeyPlaneView.kt 62–102, 207–213, 596–605](../app/src/main/java/com/hex/droid/keyboard/KeyPlaneView.kt#L62) rounds the pitches and heights separately, splits the remaining pixels above and below and leaves the bottom band at the uncompressed step. |
| Shape and labels | [KeyCap.kt 47–59, 100–128, 168–178](../app/src/main/java/com/hex/droid/keyboard/KeyCap.kt#L47) draws a filled rounded rectangle (7 dp radius), normal and pressed, without a separate cast shadow. Letters and digits use Inter 400 at nominal 26 dp. [KeyLabels.kt 14–56](../app/src/main/java/com/hex/droid/keyboard/KeyLabels.kt#L14) scales by the least of face width / 35.43, base height / 47, and 1.17 × face height / 47. Advance, 3 dp scaled side clearances and optional 9.5 dp scaled corner hints can shrink a label further. These are text sizes before font metrics, independent of system font scaling. |
| Strip and bottom | [StripView.kt 50–51, 76–89](../app/src/main/java/com/hex/droid/keyboard/StripView.kt#L50) and [KeyboardView.kt 35–52](../app/src/main/java/com/hex/droid/keyboard/KeyboardView.kt#L35) place the strip at 44.25 dp, controls centred 21.7 dp from top. The first hit band gets 2 dp extra reach. The bottom has 6.25 dp extra plus system insets. [KeyboardLayout.kt 167–173](../app/src/main/java/com/hex/droid/keyboard/KeyboardLayout.kt#L167) and [KeyPlaneView.kt 374–401](../app/src/main/java/com/hex/droid/keyboard/KeyPlaneView.kt#L374) give the six default bottom keys 1.5 / 1 / 1 / 4 / 1 / 1.5 cells. |

At 384 dp the ten-column pitch is **38.02 dp**, face **32.69 dp**. Bottom faces are 51.70 / 32.69 / 32.69 / 146.75 / 32.69 / 51.70 dp. At 412 dp they are 55.90 / 35.49 / 35.49 / 157.95 / 35.49 / 55.90 dp on 40.82 dp pitch. Neither widths nor strip height depend on Height. The opening README list omits emoji. The six-key implementation and screenshot agree.

### All seven heights, Number row on

All numbers below are **dp before pixel rounding**. Let P = base pitch × Height share, H = P − base gap (10 or 11.9). The bottom uses step P and height H. Letter step L = 0.956P, digit step D = 0.892P, upper gap G = max(2, L − H). Letter height = L − G and digit height = D − G. Here letter height always equals H. Gap before the bottom row is approximately (G + base gap)/2. Height keeps the original gap on a plain four-row keyboard. With numbers on, G actually **decreases** slightly as Height rises.

“Text” gives the scaled letter and digit font sizes before fit checks. Total = 44.25 + 2 + D + 3L + P + 6.25, excluding system navigation. From 384–399 the same vertical values apply, and from 400–412 the second set applies. Labels near 400 can be width-limited.

| Width | Height | Face H | Step L | Gap G | Digit face | Step D | Bottom P | Text, letter / digit | Total |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 384 | Extra short 75% | 27.73 | 36.07 | 8.34 | 25.31 | 33.65 | 37.73 | 17.94 / 16.38 | 232.07 |
| 384 | Short 83% | 31.75 | 39.91 | 8.16 | 29.08 | 37.24 | 41.75 | 20.55 / 18.82 | 251.23 |
| **384** | **Mid-short 92%** | **36.28** | **44.24** | **7.96** | **33.31** | **41.28** | **46.28** | **22.29 / 21.56** | **272.77** |
| 384 | Normal 100% | 40.30 | 48.09 | 7.79 | 37.08 | 44.87 | 50.30 | 22.29 / 22.29 | 291.93 |
| 384 | Mid-tall 108% | 44.32 | 51.93 | 7.61 | 40.85 | 48.46 | 54.32 | 22.29 / 22.29 | 311.08 |
| 384 | Tall 117% | 48.85 | 56.26 | 7.41 | 45.08 | 52.50 | 58.85 | 22.29 / 22.29 | 332.63 |
| 384 | Extra tall 125% | 52.88 | 60.11 | 7.23 | 48.85 | 56.08 | 62.88 | 22.29 / 22.29 | 351.79 |
| 412 | Extra short 75% | 32.28 | 42.23 | 9.96 | 29.45 | 39.40 | 44.18 | 20.89 / 19.06 | 262.77 |
| 412 | Short 83% | 36.99 | 46.74 | 9.75 | 33.86 | 43.61 | 48.89 | 23.94 / 21.91 | 285.20 |
| 412 | Mid-short 92% | 42.29 | 51.80 | 9.52 | 38.82 | 48.34 | 54.19 | 26.00 / 25.13 | 310.43 |
| 412 | Normal 100% | 47.00 | 56.31 | 9.31 | 43.23 | 52.54 | 58.90 | 26.00 / 26.00 | 332.86 |
| 412 | Mid-tall 108% | 51.71 | 60.81 | 9.10 | 47.64 | 56.74 | 63.61 | 26.00 / 26.00 | 355.29 |
| 412 | Tall 117% | 57.01 | 65.88 | 8.87 | 52.60 | 61.47 | 68.91 | 26.00 / 26.00 | 380.53 |
| 412 | Extra tall 125% | 61.73 | 70.39 | 8.66 | 57.01 | 65.67 | 73.63 | 26.00 / 26.00 | 402.96 |

**A useful existing experiment.** At 384 dp, Custom height 111% would give roughly 150 px pitch like Samsung, but also **129 px faces and only 21 px gaps**. Normal would give about 135 px pitch, 113 px faces and 22 px gaps. Either lets the owner judge the reach and vertical cost. Neither reproduces the larger gaps.

## What Apple actually draws

These are **portrait system keyboards in text fields**. A pt is an iOS layout unit. I measured the active display inside each image, excluding bezels and page margins, then multiplied distances by logical width / image display width. See the [device-resolution table](https://www.ios-resolution.com/) for the 393, 402 and 430 pt scales. The estimates concern a visible shape, and Apple's [custom keyboard documentation](https://developer.apple.com/documentation/uikit/configuring-a-custom-keyboard-interface) makes clear the system adapts to screen, orientation and field.

| Evidence | Letter face, pt | X × Y pitch, pt | X / Y gap, pt | Outside margin, pt | Confidence |
|---|---:|---:|---:|---:|---|
| 393 pt, iPhone 15 Pro, iOS 26 Notes | ≈32.6 × 43 | ≈38.6 × 54 | ≈6 / 11 | ≈6.5 | High for this image, ±0.7 pt |
| 402 pt, iPhone 17 Pro, iOS 26 Messages | ≈33.5 × 43 | ≈39.5 × 54 | ≈6 / 11 | ≈6.7 | High, Apple image, ±0.7 pt |
| 402 pt, iOS 27 Sketch example | 33.47 × 43 | 39.47 × 54 | 6 / 11 | 6.67 | Medium, third-party reading of Apple's kit |
| 430 pt inferred, iOS 27 Messages | ≈36.3 × 45 | ≈42.3 × 56 | 6 / 11 | ≈6.7 | Medium, 1290 px active image interpreted at 3× |
| 402 pt, benchmark's iOS reference | 33.5 × 45 | 39.5 × 56 | 6 / 11 | 6.5 | Exact replay parameters, separate from Apple's published images |

- **393 pt.** [Volatile Inputs' method](https://volatileinputs.com/2026/10/the-evolution-of-ios-design-screenshots/) identifies the phone. In [Notes comparison 062](https://volatileinputs.com/wp-content/uploads/2026/10/062-notes-new-note-light-scaled.png), the right display spans about 611.5 px. Straight-edge measurements give 50.7 × 67 px faces, 60 × 84 px pitch, 10 px margin and 24 px flat capitals (≈15.4 pt, **36%** of the key). Suggestions start around y=883 and faces around y=962, about 51 pt apart. The Notes formatting bar above them belongs to the app. The adjacent iOS 18 example has a narrow dark lower lip (about 1 pt), smaller corners and about half the outside margin. The iOS 26 example has **no comparable dark line**.
- **402 pt.** [Apple's iPhone 17 Pro example](https://cdsassets.apple.com/live/7WUAS350/images/ios/ios-26-iphone-17-pro-messages-predictive-text-options.png) from [Apple Support](https://support.apple.com/en-ca/104995) spans 586 px inside the bezel. Faces measure 49 × 63 px with tops at 438, 517, 596 and 675. The suggestion region begins near y=364. [Apple Design Resources](https://developer.apple.com/design/resources/) links the design kits. An independent extraction of [iOS 27 keyboard anatomy](https://skills.haythamasalama.me/skills/apple-ios-27-design/references/keyboards.md) and [key values](https://skills.haythamasalama.me/skills/apple-ios-27-design/references/keyboards-values.md) gives four 43 pt rows at 0, 54, 108 and 162 in a 205 pt key block. Its 332 pt keyboard includes a 49 pt prediction region (24 + 25), that block and 78 pt of lower controls. The optional accessory adds 48 pt plus a 10 pt gap. A [native iOS 26 beta web-field screenshot](https://keyboardkit.com/blog/2025/07/28/custom-ios-keyboard-extensions-and-liquid-glass) instead measures 135 px tall on 168 px pitch at 1206 px wide (45/56 pt at 3×). A single height for every app/version is unjustified.
- **430 pt.** In [iDownloadBlog's iOS 27 image](https://media.idownloadblog.com/wp-content/uploads/2026/08/Siri-icon-in-corner-of-iOS-27-keyboard-on-iPhone.png) from its [Messages walkthrough](https://www.idownloadblog.com/2026/08/19/block-write-with-siri/), the display runs from x=120 to 1410. Outside the magnifier, faces are 109 × 135 px with a 127 px step and row tops 609, 777, 945 and 1113. The implied upper region is about 52 pt. The model and zoom setting were not published.
- **Type and shape.** SF Pro is Apple's general iOS system face. The cited 27 kit extraction specifically reports **SF Compact Regular 23 pt uppercase / 25 pt lowercase** on the key masters, SF Pro Regular 18 pt for suggestions, and **8.5 pt corner radius**. A circular approximation to the 393 pt image gives about 9 pt. Treat the named fonts and exact radius as kit values. The glass panel has its own highlights and inner shadows. A universal per-key shadow specification for current iPhones was **not found**. There is little reason to copy the old shadow.

### Apple, Samsung, Hex and Gboard on the same scale

Every dimension before the last three columns is a percentage of **screen width**. The two fractions show how much of each pitch the face occupies, then their product. A larger fraction leaves less room between keys.

| Sample | Face W × H | Pitch X × Y | Gaps X / Y | Edge | W / X | H / Y | Fill |
|---|---:|---:|---:|---:|---:|---:|---:|
| Hex Mid-short, numbers | 8.52 × 9.44 | 9.90 × 11.48 | 1.39 / 2.04 | 1.20 | 86.1% | 82.3% | 70.8% |
| Samsung, numbers | 8.24 × 10.74 | 9.72 × 13.89 | 1.48 / 3.15 | 2.13 | 84.8% | 77.3% | 65.5% |
| Apple 393, iOS 26 | ≈8.3 × 10.9 | 9.8 × 13.7 | 1.5 / 2.8 | 1.7 | ≈84.5% | 79.6% | ≈67% |
| Apple 402, kit | 8.33 × 10.70 | 9.82 × 13.43 | 1.49 / 2.74 | 1.66 | 84.8% | 79.6% | 67.5% |
| Apple 430, inferred | 8.45 × 10.47 | 9.84 × 13.02 | 1.40 / 2.56 | 1.55 | 85.8% | 80.4% | 69.0% |
| Gboard, 2026 screenshot, numbers | ≈8.51 × 10.89 | 9.90 × 13.05 | 1.39 / 2.16 | 1.18 | ≈86.0% | 83.4% | 71.7% |

The 402 pt Apple example scaled to this render would give **90 × 116 px faces, 16 × 30 px gaps and 18 px margins** before integer rounding of the row grid. The Samsung screenshot already offers similar widths and heights with slightly more separation. Both keep the capital around 36% of key height in the shifted samples.

**Gboard today.** I measured [Android Authority's October 2026 example](https://www.androidauthority.com/gboard-settings-i-always-change-3723138/) in the [1182 × 2560 image](https://www.androidauthority.com/wp-content/uploads/2026/10/gboard-settings-i-always-change-17-scaled.jpg). It shows key borders, small symbol hints and numbers. Uppercase cap height is unavailable. Faces average about 100.6 × 128.7 px on 117 × 154.3 px pitch, with ≈16.4 × 25.6 px gaps. The digit row starts at 1647, letters at 1790, 1945 and 2099. Keyboard top to digit face is about 149 px (12.6% width). The exact toolbar boundary and dp scale are **not found**. The screenshot is a resized publication image. The 384 dp Gboard 18.6 measurement in [KeyboardSize.kt 35–38](../app/src/main/java/com/hex/droid/keyboard/KeyboardSize.kt#L35) is 53 dp row step on an S23 Ultra. The older 15.1 data above are the source for Hex. These are distinct samples. [Gboard supports hiding comma and period](https://9to5google.com/2025/10/21/gboard-period-comma-keys/) and optional emoji, so even its bottom row varies.

## Which actions are within reach?

| Sample | Letters, bottom left to right in ordinary text | Strip / below keyboard |
|---|---|---|
| Hex screenshot | ?123 · comma · emoji · language space · period · Enter | 44.25 dp. Hex dictation, emoji, paste, clipboard, settings and Hex menu here. Suggestions or live dictation can replace tools. Android switcher below. |
| Samsung screenshots | !#1 · emoji · language space with arrows · period · Enter | 123 px, ≈43.7 dp. Emoji, writing assist, translation, clipboard, settings, more. Predictions can replace tools. System controls below. |
| Apple, multilingual example | 123 · emoji · space · Return | Three prediction slots above when enabled, roughly 49–52 pt to first key. Globe at lower left, microphone lower right. |
| Apple, single-language example | 123 · space · Return | Emoji below left, microphone below right. Same 402 pt kit's three bottom widths are about 93 / 191 / 93 pt. |
| Gboard example | ?123 · comma · emoji · space · period · search action | Tools, GIF, Translate, editing, clipboard, settings, mic or suggestions. 44.25 dp in Hex's 15.1 reference. |

[Apple's own multilingual image](https://ipcdn-web.apple.com/assets/v2/web/7950b621-1df1-4380-bb0c-0907686e3f03) and [its Messages image](https://support.apple.com/en-ca/104995) show the two bottom rows. The [iPhone guide](https://support.apple.com/guide/iphone/type-with-the-onscreen-keyboard-iph3c50f96e/27/ios/27) describes holding a letter and sliding to an accent. [Spanish QWERTY](https://apperlas.com/como-anadir-la-n-al-teclado-del-iphone/) places Ñ after L, so the home row aligns with Q–P. English normally staggers nine home keys. There is **no standard always-on number row or Q–P digit hold** on the usual iPhone English keyboard. Use 123, or [slide from it to a digit](https://www.macrumors.com/how-to/speed-up-iphone-typing-simple-keyboard-trick/). See the [number-row survey](https://www.idownloadblog.com/2026/08/13/how-to-get-a-number-row-on-your-iphone-keyboard/) and [US hold inventory](https://ios.gadgethacks.com/how-to/every-hidden-special-character-your-iphones-keyboard-you-can-unlock-right-now-0384666/). [Character Preview](https://www.idownloadblog.com/2015/09/22/how-to-disable-keyboard-characters-previews-ios-9/) is the optional enlarged key on press, separate from the held-character menu. URL, email and search fields can change the bottom controls.

### Symbol maps

Rows below include the bottom controls. The last character row has a page toggle and Delete outside the count. The maps name the marks. Quote glyphs and a middle dot/bullet can vary with typography, locale and smart punctuation.

**Hex default and the Gboard reference**, plain text, Local currency and SwiftKey off. [KeyboardLetters.kt 69–109](../app/src/main/java/com/hex/droid/keyboard/KeyboardLetters.kt#L69), [KeyboardLayout.kt 73–112](../app/src/main/java/com/hex/droid/keyboard/KeyboardLayout.kt#L73), [KeyPlaneView.kt 228–247, 558–586](../app/src/main/java/com/hex/droid/keyboard/KeyPlaneView.kt#L558) and [strings_keyboard.xml 90–98](../app/src/main/res/values/strings_keyboard.xml#L90) give 10/10/7 on each page. The comments abbreviate the page switch as `=<`. The resource draws `=\<`. “1234” means the separate number pad.

~~~text
?123                              =\<
1 2 3 4 5 6 7 8 9 0              ~ ` | • √ π ÷ × § Δ
@ # $ _ & - + ( ) /              £ ¢ € ¥ ^ ° = { } \
[=\<]  * " ' : ; ! ?  [Del]      [?123]  % © ® ™ ✓ [ ]  [Del]
[ABC] , [1234] [space] . [Enter] [ABC] < [1234] [space] > [Enter]
~~~

Number row adds a band **only to letters**. The two symbol pages still divide 116 + 3 × 124 = 488 px among three bands (163, 163, 162 px step, 141, 141, 140 px faces). The larger symbol targets occupy the same screen space as four rows on the letters page. On page one there are **17 marks above the bottom controls** after the digits. Page two loses the digits altogether. Local currency can exchange $ and another currency across pages. The letters-page comma becomes @ for email or / for URL. With Number row off, Q–P hold digits.

**Hex SwiftKey lab**, a useful existing alternative. Page one has 10/10/8 and page two 9/9/7. Letters put emoji before comma and retain both. This option still uses three upper bands.

~~~text
123                               {&=
1 2 3 4 5 6 7 8 9 0              £ € ¥ ¢ © ® ™ ~ ¿
@ # $ & _ - ( ) = %              Tab [ ] { } < > ^ ¡
[{&=]  " * ' : / ! ? +  [Del]    [123]  ` ; ÷ \ | ¦ ¬  [Del]
[ABC] , [space] . [Enter]        [ABC] [space] × § ¶ ° [Enter]
~~~

**Samsung, owner's image 3** gives 10 digits **plus 10/10/7 marks** and the bottom row. Page one contains 27 marks above the controls. It has room for ten extra positions compared with Hex. A [Samsung Members comparison](https://community.samsung.com/my/conversations/galaxy-s/help-samsung-keyboard-missing-symbols/r1_29669517) shows a [number-on English (US) second page](https://prod11-care-community-cdn.sprinklr.com/community/7fc85537-6602-4be8-af14-901191e7253b/HelpSamsungkeyboardmissingsymb-ca0bc303-d219-48c2-ac29-40b517fda3dd-227659253) and a [different number-off S24 Ultra page](https://prod11-care-community-cdn.sprinklr.com/community/7fc85537-6602-4be8-af14-901191e7253b/HelpSamsungkeyboardmissingsymb-9430313f-7be2-4209-a22b-7412023081df-227659253). The right map comes from the example with numbers enabled. The owner’s second page remains unverified. Small geometric glyphs are visual transcriptions.

~~~text
1/2  owner                        2/2  published comparison only
1 2 3 4 5 6 7 8 9 0              1 2 3 4 5 6 7 8 9 0
+ × ÷ = / _ < > [ ]              ` ~ \ | { } € £ ¥ ₩
! @ # $ % ^ & * ( )              ° • ○ ● □ ■ ♤ ♡ ◇ ♧
[1/2]  - ' " : ; , ?  [Del]      [2/2]  ☆ ▪ ¤ 《 》 ¡ ¿  [Del]
[ABC] [emoji] [space] . [Enter]  [ABC] ? [space] . [Enter]
~~~

**Apple English (US)** has 10/10/5 and five wider punctuation keys on both pages. Compare the [iOS 27 kit transcription](https://skills.haythamasalama.me/skills/apple-ios-27-design/references/keyboards.md) and [two-page screenshot](https://www.isunshare.com/images/article/iphone-ipad/type-currency-symbols-in-iphone-ipad/currency-signs-in-numerical-keyboard.webp). The kit displays curly opening quote glyphs and a centred dot (・). The map uses common keyboard labels. There are 15 visible marks alongside the digits. Emoji position follows the configuration above.

~~~text
123                               #+=
1 2 3 4 5 6 7 8 9 0              [ ] { } # % ^ * + =
- / : ; ( ) $ & @ "              _ \ | ~ < > € £ ¥ •
[#+=]  . , ? ! '  [Del]          [123]  . , ? ! '  [Del]
[ABC] [emoji] [space] [Return]   [ABC] [emoji] [space] [Return]
~~~

### Taps from letters to one character

Count a tap for each mode change and one to type. Exclude the return trip, optional hints, slides and field-specific keys. “1 + hold” means open symbols, then press and select. Gboard here is the repo's observed map with numbers on. Samsung † uses the published second-page example above. Its page-one counts are directly visible.

| Character(s) | Hex / Gboard | Samsung | Apple US |
|---|---:|---:|---:|
| 0–9 | 1 | 1 | 2 |
| Period | 1 | 1 | 2 |
| Comma | 1 | 2 | 2 |
| `@ $ & ( ) - / : ; " ' ! ?` | 2 | 2 | 2 |
| `# * _ +` | 2 | 2 | 3 |
| `% ^ = [ ] < >` | 3 | 2 | 3 |
| × and ÷ | 3 | 2 | No dedicated key on these pages |
| `\ { }` | 3 | 3† | 3 |
| € | 3 or 1 + hold $ | 3† | 3 or 1 + hold $ |
| ¿ and ¡ | 1 + hold ? or ! | 3† | 1 + hold ? or ! |

There are faster gestures. Hex lets a press on ?123 slide to one mark and return, and the [period holds three rows](../app/src/main/java/com/hex/droid/keyboard/LetterFeedback.kt#L273) including comma under the finger and %. Optional Symbols on letter keys assigns additional holds. [The iPhone has currency and punctuation holds](https://www.digitalcitizen.life/how-to-type-special-characters-symbols-on-iphone-ipad/). [Samsung's Spanish options](samsung-keyboard.md#25-spanish) have varied, including reported hold-? access. These alternatives require learning or waiting. Visible keys matter when the complaint is finding symbols.

## What changes accuracy?

[Google's accessibility guidance](https://support.google.com/accessibility/android/answer/7101858?hl=en) recommends 48 × 48 dp touch targets with 8 dp separation where possible and explains that visible controls can be smaller than their touch regions. [Apple's button guidance](https://developer.apple.com/design/human-interface-guidelines/buttons) generally calls for 44 × 44 pt hit regions. These are general controls. Ten nonoverlapping 48 dp targets alone need 480 dp. Even Apple's measured 393 pt keyboard has only about 39 pt between columns. A drawn 6 dp gap does not imply a 6 dp dead strip.

- [Chang and Jung, IEEE Access, 2019](https://doi.org/10.1109/ACCESS.2019.2919108) varied width and height from 4 to 8 mm across six locations with 32 two-thumb users. Height mattered more than width at the upper corners for time and errors. This supports checking reach to Q/P and the digits.
- [Vertanen et al., VelociTap, CHI 2015, experiment 3](https://www.pokristensson.com/pubs/VertanenEtAlCHI2015.pdf#page=8) reduced a whole keyboard from 60 to 40 to 25 mm wide. Mean character errors after decoding were 3.0%, 4.0% and 10.7%. The smallest condition was significantly worse. Scaling changes pitch and size together. It cannot predict an error change from a few pixels of paint.
- [Azenkot and Zhai, MobileHCI 2012](https://research.google/pubs/touch-behavior-with-different-postures-on-soft-smartphone-keyboards/) found systematic offsets and distinct patterns for one thumb, two thumbs and an index finger. [Schedlbauer, 2007](https://journals.sagepub.com/doi/10.1177/154193120705100501) found no significant spacing effect at 1.5 vs 4.5 mm gaps on much larger 10/15 mm keypad buttons. Evidence for a single optimum visual gap on modern predictive phone keyboards is weak.

### The specific risk in Hex

[KeyRowLayout.kt 33–56](../app/src/main/java/com/hex/droid/keyboard/KeyRowLayout.kt#L33) splits each gap at its midpoint and gives the edge keys the remaining side space. Every point within a row hits a key. The full band height responds. That is why leaving the targets intact while showing more background can improve separation without mechanically losing taps. People may still move their aim.

[KeyPlaneView.kt 1243–1284](../app/src/main/java/com/hex/droid/keyboard/KeyPlaneView.kt#L1243) reads centres from actual view bounds and padding, derives both pitches from the first keys, includes the padded space rectangle and passes **both cap and cell rectangles** to Adaptive touch. [AdaptiveTouch.kt 52–64, 190–201](../app/src/main/java/com/hex/droid/typing/AdaptiveTouch.kt#L52) learns offsets in cap widths and heights. The plane signature here includes width bucket, orientation and number row, plus [letters and row membership](../app/src/main/java/com/hex/droid/typing/AdaptiveTouchModel.kt#L17). It lacks an explicit spacing preset identifier.

[SpatialDecoder.kt 5–26](../app/src/main/java/com/hex/droid/typing/SpatialDecoder.kt#L5) uses horizontal spread 0.29X, vertical spread 0.26 × max(Y, X × 56/39.5), and missed-space cost max(3.9, 6 × min(1, Y/(X × 56/39.5))²). The screenshot's first two centres are 107 px apart. At 107 × 124 the cost is about **4.0**. At Samsung's 105 × 150 it reaches **6.0**, even before moving space 53.5 px left. [SwipeDecoder.kt 18–24](../app/src/main/java/com/hex/droid/typing/SwipeDecoder.kt#L18) also measures paths in key pitches.

**What the benchmark covers.** The evidence does not establish a decoder trained on this S24's Mid-short centres. [Replay.java 10–40](../benchmark/typing/Replay.java#L10) uses a 402 pt iOS reference with 39.5 × 56 pitch by default for English and Spanish. The [benchmark notes, lines 84, 217 and 256](../benchmark/typing/README.md) distinguish synthetic taps, a replay with measured Android geometry and the production grid. The [standard quality gate](../benchmark/typing/README.md#run-the-per-language-quality-gate) is essential for decoder regressions. An unchanged reference score alone cannot validate a new UI.

| Proposed change | Validation for a future implementation |
|---|---|
| Colour, radius, label scale, or a symmetric inset **inside the face background only** | Compare screenshots across heights, hints, long labels, dark/light and pressed states. Add JVM tests for sizing. Assert identical cells, padding, centre coordinates, pitches, space bounds and adaptive rectangles. No decoder change if these all match. |
| Change GAP, padding or cap height via the existing layout | Even with nominally fixed centres, rounding can change a hit boundary and resized caps alter learning or the space rectangle. Treat as geometry work unless equality is proven. |
| Change SIDE, row steps, digit bands, letter count, stagger, space position/width or bottom order | Run the full gate and replay using both measured geometries. Check adaptive profiles, missed spaces, edge errors, gesture typing, holds and rollover. Separate adaptive profiles by preset if the learned coordinates would otherwise be reused. |
| Only remap symbol rows with unchanged letter/space geometry | Test page transitions, every symbol, slide-to-type, currency, holds, emoji, the number pad and stable total height. The spatial word decoder does not read symbol positions like letters. |

For geometry work I would run `benchmark/typing/quality-gate.py all` (required for changes in typing code or assets), the adaptive variant and the [measured-geometry replay](../benchmark/typing/Replay.java#L38). Compare single-language results, especially Spanish, English and Automatic, with the existing baseline. Run swipe tests separately and exercise a matched short set of Spanish/English sentences, numbers and punctuation with one thumb and two. Compare corrections, unwanted spaces, reach, speed and visual preference, using aggregate counts and scripted test text. Include the [row and label tests](../app/src/test/java/com/hex/droid/keyboard/KeyboardPageTest.kt#L266) and [height tests](../app/src/test/java/com/hex/droid/keyboard/InsertionTest.kt#L760). No typed-text logging is needed.

## Three choices for this Galaxy

These are **proposals**, at the owner's 1080 px render, using 384 dp as the working width. They are separate from the observations above. Scale by available width for other phones, clamp for smaller heights and keep native system insets. Preserve the existing layout as a switchable baseline.

### A. Keep the current touch map

**Smallest change.** Keep Mid-short, all centres, all six bottom keys and the strip. Inset the visible face by **1 px per side and 3 px top and bottom** (0.36 and 1.07 dp here). A 92 × 102 face becomes **90 × 96**, with typical gaps **17 × 28**, corners **17 px**, side margins **14 px** and rectangular fill **65.2%**. Digits become 90 × 88. Target **40 px** flat capitals (about 19.6 dp rendered Inter text), down from 46. Keep the dark face `#32363D`, try `#111316` behind the plane (about 1.53∶1), and leave the strip a separate shade.

Change the background drawable in [KeyCap.fill](../app/src/main/java/com/hex/droid/keyboard/KeyCap.kt#L54), its label fitting in [KeyLabels](../app/src/main/java/com/hex/droid/keyboard/KeyLabels.kt#L37) and the plane's dark colour. Draw inside the existing bounds with zero additional layout padding. Avoid changing the shared GAP or the logical cap rectangles. Verify hint clearance and retain label legibility on Extra short. This saves the full 108 px and isolates appearance. It leaves the narrow space bar and symbol-page limitation intact.

### B. Samsung spacing and symbols (recommended)

**Best fit for the stated habits.** Offer a Samsung-style portrait preset for the ten-column layouts. Keep Hex tools, suggestions, dictation, letter previews, accent holds, Automatic's Ñ, hold-space and cursor gestures. Use the following as the preset's normal size. Do not multiply it by the saved 92% a second time.

| Target | Concrete values at 1080 px |
|---|---|
| Letter and symbol rows | **105 × 150 px pitch**, **89 × 116 px faces**, **16 × 34 px gaps**, **23 px visible edge**, **17 px radius**. In dp, 37.33 × 53.33 pitch, 31.64 × 41.24 faces, 5.69 × 12.09 gaps, 8.18 edge, 6.04 radius. Use **15 px** grid inset before half-gap. |
| Digits, toolbar and total | 89 × 96 px digits on 130 px step, **on all three pages**. 123 px Hex strip + 5 px reach + 130 + 4 × 150 + 16 px under last cell = **874 px before system insets**. First face at y=145 relative to keyboard top. Last ends at y=841. Same total on symbols. |
| Labels and theme | **42 px** flat capitals, about 20.5 dp rendered Inter text at this density. Start with `#312E3F` keys, `#0A0A0A` plane, `#1C1A25` strip/modifiers, light ink. Keep pressed feedback distinct. |
| Third row | Shift/Delete 125 px wide, 32 px gap to Z/M. Keep their logical hit regions contiguous. This needs separate visual insets beside the modifiers. |
| Bottom | **!#1 · emoji · language space · period · Enter**. Use 1.5 / 1 / 5 / 1 / 1.5 cells. Aim for **141 / 88 / 508 / 88 / 141 px** drawn, allowing a pixel for rounding. Centre space at x=540 instead of 593.5. Keep field-specific @ and / by substituting them for emoji in email/URL and retaining strip emoji. |

The space bar gains 95 px (23%). The comma moves to symbols and remains the default period hold. Nine marks move from three taps to two, including the seven in the % row of the tap table plus × and ÷. The trade is about 38 dp less app content, plus the cost of learning the new control positions. The extra height may be uncomfortable one-handed. A compact variant should first reduce row pitch and cap height together to protect the visible gaps.

**Where the thumb lands.** Measured up from the bottom of each crop, the centre of space rises only 8 px (175 → 183). Z rises 31 px, A 57 px, Q 83 px and the digits 103 px. Across the screen Q moves just 8.5 px inward and P mirrors it. For a Samsung typist, adopting the taller grid mainly restores the familiar upward reach. For someone already comfortable with Hex, the top two rows are where relearning will be most obvious.

**Proposed pages**, schematic and unscaled. The second page below is a Hex choice to keep its existing specialist symbols and give ¿ and ¡ their own keys. The first page follows screenshot 3. The arrows printed on Samsung's space bar are omitted because Hex already uses the slide for cursor movement.

~~~text
Letters
 [Hex] [emoji] [paste] [clips] [settings]        [menu]
   1    2    3    4    5    6    7    8    9    0
   Q    W    E    R    T    Y    U    I    O    P
   A    S    D    F    G    H    J    K    L    Ñ
 [Shift]   Z    X    C    V    B    N    M    [Del]
 [!#1]  [emoji] [        Español        ] [.] [Enter]

Symbols 1/2
   1    2    3    4    5    6    7    8    9    0
   +    ×    ÷    =    /    _    <    >    [    ]
   !    @    #    $    %    ^    &    *    (    )
 [1/2]     -    '    "    :    ;    ,    ?    [Del]
 [ABC]  [emoji] [        Español        ] [.] [Enter]

Symbols 2/2
   1    2    3    4    5    6    7    8    9    0
   `    ~    \    |    {    }    €    £    ¥    ¢
   °    •    √    π    §    Δ    ©    ®    ™    ✓
 [2/2]     ±    ≠    …    «    »    ¡    ¿    [Del]
 [ABC]  [emoji] [        Español        ] [.] [Enter]
~~~

**Implementation cost is substantial.** Add a pure preset calculation in KeyRows/KeyboardSize and page data in KeyboardLayout/KeyboardLetters. Reuse the digit band on each symbol page and supply three symbol-only lines. Update KeyPlaneView's `bands`, `upperHeight`, `showPage`, `layBottom`, symbols/emoji actions, description and visibility logic. [KeyboardEngine.kt 447–484, 703–704](../app/src/main/java/com/hex/droid/keyboard/KeyboardEngine.kt#L447) already switches two pages, but the emoji availability rule assumes letters. Preserve the separate 1234 pad via a secondary action such as holding 1/2 or 2/2, with an accessible equivalent. Keep Local currency swaps and period holds in LetterFeedback. Check symbol hints for conflicts, Number row off, SwiftKey, landscape, wider alphabets, TalkBack and field-specific actions. Update setting labels and descriptions in all five locales and document the preset. Run the geometry and page checks above.

### C. Move toward iPhone

Use the 402 pt example scaled to this width. Round to **106 × 145 px pitch, 90 × 116 faces, 16 × 29 gaps, 18 px margins, 23 px radius and 42 px capitals**. Keep the Spanish ten-key home row. Try a multilingual bottom row of **123 / emoji / space / Return**, faces about **116 / 116 / 514 / 250 px** with 16 px gaps. The Apple-style version has no permanent digit row, no direct period and no duplicate Android footer for the iPhone globe/mic. It would fit four 145 px bands plus Hex's strip, reach and bottom allowance in roughly **728 px before navigation**. Keeping the 130 px number band would instead take about **858 px** and be a hybrid.

This requires new spans, pages with five wider punctuation keys, updated gestures, and the same grid, space and swipe validation as B. It makes sense if the priority is future iPhone muscle memory. For this owner the extra trips for punctuation and digits outweigh that benefit. **Borrow Apple's smaller lettering relative to key height. Keep Samsung's direct access.**

## What remains unverified

- Actual Android density, screen zoom, precise system-inset split, Samsung version, theme and resizing settings — **not found** in the crops. All dp conversions and the Samsung content-only total are conditional.
- An Apple specification of every shipping keyboard's font, corner curve, shadow, adaptive touch boundaries and 440 pt dimensions — **not found**. The 430 pt case is inferred. Keyboard choice, locale, display zoom, app and OS matter. The exact current Spanish symbol-page currency order and Character Preview default for every configuration were **not found**.
- The owner's Samsung page 2, actual long-press menus and whether Spanish and English have identical symbol pages — **not found**. The exact current Gboard build, default size table and symbol maps across devices — **not found**. The Gboard map here is the one Hex documents from its emulator.
- Which design will improve this owner's speed, accuracy, comfort or preference — **not found**. This was source research and image measurement only. No phone or emulator was used, no Gradle task or typing gate was run, and no keyboard behaviour was changed.
