# M1K3 — App Store Connect assets

The screenshot system for the iPhone, iPad and Mac listings, built the way
Cartogram's v2 set was built: **real app pixels in `plates/`, the brand layer
rendered over them**, at Apple's exact spec, reproducible from source.

```
marketing/app-store/
├── frames.js        layout + which capture each frame uses  (locale-independent)
├── strings.js       copy per locale (+ Mac overrides)         (a locale = a translation job)
├── config.js        canvas sizes, brand tokens, font paths
├── render.js        HTML/CSS → PNG via headless Chrome (+ .plates.json for the drift check)
├── placeholders.js  labelled stand-in plates until real captures land
├── flatten.py       strips alpha (ASC rejects it, silently in some tools)
├── mask.py          PLATE_MASKS retouches → out/.plates (copies; plates stay as shot)
├── verify.py        spec check: sizes, alpha, count, placeholder plates, plate drift, video, text limits
├── plates.lock.json the plates' hashes at the last by-eye approval (verify.py --approve)
├── contact.py       thumbnail contact sheet — the "does it read cold?" test
├── plates/<ios|ipad|mac>/<name>.png   ← YOUR CAPTURES GO HERE
├── out/<target>/<locale>/NN_id.png    ← rendered set (+ contact-*.png)
└── CAPTURE-PLAN.md  the shot list and how to capture each plate
```

## Run it

Needs Google Chrome (the renderer drives the installed one; no browser download), Node and
`uv` (it supplies Pillow to the Python steps; no venv to make).

```bash
cd marketing/app-store
npm run setup          # fonts + playwright (no browser download; `npm run setup:browser` if no Chrome)
npm run mac            # one command: render en-US → out/contact-mac.png → verify (also ios, ipad)
npm run approve:mac    # ONLY after looking at the contact sheet: stamps plates.lock.json
npm run render         # every target × locale; or: node render.js ios de-DE 03
npm run placeholders   # only writes plates that don't exist yet
```

**Plate drift.** A hand-tuned crop (`focus`, `bands`, `lifts`) is only right for the capture it
was cut on. `render.js` writes `out/<target>/<locale>/.plates.json` (frame → plates read) and
`verify.py` fails every frame whose plate changed since the last `approve`, by name. So a
recapture can never ship an unseen crop (2026-11-24: the 1.6 Settings panes moved under two Mac
crops and the old "spec OK" passed both). Look, fix the crop, then approve.

**A laptop shows the whole window.** No crop, band or zoom inside a Mac screen: `render.js`
refuses one. Compose the shot in the app instead (`ScreengrabHarness`: the plate's recipe, an
anchor the pane scrolls to, a real turn), so every Mac frame is the window a new owner sees.

`macos/tools/screengrab/capture.sh mac|ios` fills `plates/` from the app itself
(CAPTURE-PLAN.md §0b). Or drop a capture in `plates/ios/chat.png` by hand, re-run
`node render.js ios 01`, look at it. Plates are `object-fit: cover`, top-anchored, so any iPhone's screenshot
works — it doesn't have to be a Pro Max. (Portrait frames put the type on top
and the panel below, precisely so the capture never has to be full-canvas.)

## The 2.0 iPhone and iPad set (2026-12-28; every language since 12-30)

`ANSWERS` in `frames.js`, for every locale in `strings.js` `ANSWER_COPY`: English there, the other ten languages in
`answers-l10n.js`. The iPhone Duo takes the iPhone's words and shows each whole screen. Its uploaded set is the
**outer** screen's (`duo-outer`, 1398×2034), because the simulator can't unfold without hands: 01, 04, 05, 07, 08 (the
gecko, so two frames don't show one fox) and 09. No Mac-brain frame, no voice frame (that plate's answer is one dim
word), and 03 joins `DUO_OUTER` in `strings.js` when an `ask-pdf` plate exists. The inner set (`duo`, 2853×2007) still
renders once `plates/duo` has every name, and the render refuses to start, naming them, while any is missing. The
plates are not translated, so every language's pictures show English answers. `test_copy.py` pins the copy rules in all twelve; no native speaker has read the translations.

| # | Frame | Plate | The real turn behind it |
|---|---|---|---|
| 01 | Local AI that works offline. | answer | "Three names for a grey cat, in one line" (iPhone: Lil on a real phone in Airplane Mode; iPad: Mini, web off, no ", in one line") |
| 02 | Talk to it. It talks back. | voice-answer | "pick one name for a grey cat", spoken |
| 03 | Ask your PDFs and photos. | ask-pdf | "What does the lease say about pets?" over `demo-corpus/apartment-lease.md`, printed to PDF and imported |
| 04 | Looks things up when you're online. | web-answer | "When is the next total solar eclipse?" |
| 05 | It remembers. You can read every memory. | memories-list | the persona's memories, in the list a person sees |
| 06 | Borrow your Mac's brain. | home-answer | a dinner menu, answered by Big on a Mac over Brain at Home |
| 07 | No account. No subscription. | face-fox + privacy-card | Apple's label, from the live listing |
| 08 | Pick a face. | face-* | |
| 09 | Pick a brain. It runs on your iPhone. | brains | the `onboarding` capture: first run's own cards, filed as `brains` |

- **Every answer is a real turn.** The old `chat` plate is seeded text and backs none of these. Read each
  answer before it ships, and ask a new question several times first: one lucky run is not what people get.
  Mini got about 2 of 12 general-knowledge questions right with no network, so its frames ask for a
  name, a fact in a file and a fact on the web, which it got right every time.
- **No price words.** Guideline 2.3.7 keeps prices and terms out of screenshots, so "Free" is not on a frame.
- **No model maker's name.** The app hides them while store art is captured, so 09 says Mini and Lil. It leads the
  Models product page (`macos/fastlane/custom_product_pages.json`).
- **Photos are qualified** (Lil, or Mini on iOS 27), and nothing says companion, friend or pet.
- **Replies are in the Serif reading mode** (Kev, 2026-12-28), a choice in Settings. The app's default is sans.
- **01 on iPhone is a real phone** (`capture-phone.sh`, 2026-12-28): a simulator has no Airplane Mode. Lil answers
  because Mini on that phone (iOS 27.3) put invented source tags in square brackets in 18 of 20 answers; Lil
  gave three names and no tags in all 19 takes with "in one line". The time and battery are the phone's own.
- **Text size does the zooming.** iPhone at XXXL (01 at XL), iPad chat at AccessibilityL: real settings, so no lifts.

```bash
cd macos && xcodegen generate       # then build M1K3iOS for the simulator
APP=<DerivedData>/Build/Products/Debug-iphonesimulator/M1K3.app
TEXT=XXXL WEB=NO SIGNAL=NO tools/screengrab/capture-sim.sh <udid> $APP <out> answer    # iPad's 01
tools/screengrab/capture-phone.sh <phone-udid> <out> "Three names for a grey cat, in one line"   # iPhone's 01
TEXT=XXXL WEB=NO DOCUMENT="Apartment lease.pdf" tools/screengrab/capture-sim.sh <udid> $APP <out> ask-pdf
TEXT=XXXL WEB=NO BURST=14 tools/screengrab/capture-sim.sh <udid> $APP <out> voice-answer   # pick a frame
tools/screengrab/capture-sim.sh <udid> $APP <out> companion-fox companion-gecko companion-inkfish companion-colobus
TEXT=XL tools/screengrab/capture-sim.sh <udid> $APP <out> onboarding    # 09: file it as brains.png (iPad: TEXT=XXL)
```

Take 09 only through the script. It runs under the screengrab harness, which hides the model makers' names; a shot
from TestFlight or by hand shows them. Never file it as `onboarding.png`: the other languages use that plate.

`home-answer` needs a Mac serving: launch a Debug Mac build with the same `M1K3_SCREENGRAB_LINK`,
`M1K3_SCREENGRAB_PLATE=home-answer` and `-brainServe.enabled YES -brainServe.port <mainPort>`, then run the
script with `LINK=` that link. File the shots under the plate names above; `companion-<x>` becomes `face-<x>`
and `memories` becomes `memories-list`, so the older sets keep their own plates.

Upload with `macos/tools/asc/screenshots.py` (Kev's): every language, iPhone, iPad, Duo and Mac, each as a set of
its own. A language with no set for a display size shows the primary language's (en-US). Never use
`fastlane ios screenshots`: it deletes the iPhone Duo's set with the rest.

## The 2.0 Mac set (2026-12-30, every language)

`MAC_ANSWERS` in `frames.js`, copy in `strings.js` `MAC_ANSWER_COPY` (English) and `answers-l10n.js` (the other ten).
01-04 are real turns on Lil: offline, voice, the seeded notes, the web. The rest are memories, brains, privacy, faces, the
constellation and script approval.

- **Plates:** build the Mac app at the release's version (the badge shows it), then
  `tools/screengrab/direct/capture-direct.sh <M1K3.app>`. `PLATES=answer QUESTION="…" WAIT=28` auditions one.
- **Questions used:** "Three names for a grey cat, in one line" · "pick one name for a grey cat" (spoken; pick a burst frame) ·
  "What do my planning notes say about the roof, in one line?" · "When is the next total solar eclipse, in one line?"
- **Check every fact in an answer before it ships.** Of about 20 takes shot, several were wrong in part (an eclipse 90% covered over
  Ireland, a made-up action list). Many quick web takes in a row get rate limited, and the answer then comes from memory.
- **Nothing else heavy on the Mac:** a test run beside the capture left the memories empty.

## The set (v2, 2026-10-22; no locale renders it since 2026-12-30)

| # | Frame | Layout | Plate(s) | Job |
|---|---|---|---|---|
| 01 | Local AI. Works offline. Stays private. | top | chat | Search words first. Billboard. |
| 02 | Your AI. Your devices. Private by design. | duo | mac + ios/ipad brain-at-home | Mac + iPhone together; the tagline's home. Billboard. |
| 03 | Talk to it. It talks back. | top-pair | voice-listening, voice-speaking | Voice, on-device (English). Billboard. |
| 04 | Pick a brain. Not a plan. | top | onboarding | Free, no account |
| 05 | Ask your PDFs and notes. | top | documents | RAG over your files |
| 06 | It remembers. You can read every memory. | top | memories | Memory you can audit |
| 07 | A companion, if you want one. | top-grid | companion-* | Secondary hook |
| 08 | 0 bytes collected by us. | stat | privacy-label | Trust |
| 09 | Say "please." It takes its turn. | top (+lift) | voice-listening | iPhone/iPad only |
| 10 | One scan. Encrypted. Your Wi-Fi only. | top | brain-at-home | iPhone only (iPad: 9 frames until a scanner/QR capture exists) |

Mac: 01–08 in landscape (duo = laptop + iPhone), plus `06b_constellation` and
`09_you-approve` (Mac only, `targets: ["mac"]`). Ten per target, Apple's limit.
Billboards (01–03) get a 192px h1, a lighter `<dim>` and a 40px eyebrow (`billboard`, `h1px`).

### Why the copy is what it is

- **Apple OCRs screenshot text.** Every headline carries a real keyword from
  `ios-launch/M1K3-iOS-Launch-Package.md` §3 — private, offline, on-device,
  local, voice, notes, PDFs. The frames are a discovery surface, not just conversion.
- **Dry, not snarky.** "0 bytes of your data sent to a server", "Pick a brain.
  Not a plan.", "No account. No cloud. No tracking." The contrast with cloud AI
  does the work; no competitor is named on a store frame (guideline 2.3 and,
  more to the point, taste). Name names in the Reddit / HN posts instead.
- **Nothing invented.** "0 network calls" is the app's own status line;
  Mini/Lil/Big and their taglines are from `BrainTier.swift`; Bonjour / QR /
  TLS from the Brain at Home feature; the 3D companions are the ones vendored on
  the site. If a feature is renamed, rename it here the same day.
- **Frame 08 has a precondition.** "Data Not Collected" must actually be what
  the App Store privacy card says. Set the nutrition label in App Store Connect
  first; if anything is declared, rewrite the sub before shipping.

### Device frames

Every capture sits inside a rendered device — iPhone (titanium rail, Dynamic
Island, side buttons), iPad Pro (thin rail, centre camera) or MacBook Pro (lid,
notch, deck) — with a light 3D perspective, sheen and ground shadow, all CSS in
`render.js` (`.device.*`). For pixel-exact hardware, drop Apple's official
product bezel PNG from developer.apple.com/design/resources into
`bezels/phone.png`, `bezels/pad.png` or `bezels/laptop.png`; `device()` picks it
up automatically and sets `--bezel-inset` for the screen window.

### Brand rules baked in

Canvas `#050505`, monochrome ink, no accent colours — deliberately the opposite
of every purple-gradient AI listing. Titles in VT323 with the phosphor glow — the site's `h1.headline` face
(`M1K3_TITLE=mono` renders the Plex Mono variant for comparison) — the third line in `#8a8a8a` (the "Nothing leaves." move from the
site hero, via `<dim>`). The 2.0 English iPhone and iPad set keeps VT323 without the scanlines or the glow, and its
second line is `#dcdcdc` (Kev, 2026-12-28, over Plex Mono and Inter at search size); that is `.clean` in
`render.js`, and the other sets keep the old treatment. Eyebrows in Plex Mono, tracked uppercase, like the site's `.label`; no mark — the device is the logo. Note the app itself uses Silkscreen as its in-app pixel accent (`PixelFont.swift`); the site and store use VT323. Worth a line in the brand notes so it stays a decision, not drift. The
perspective floor grid from the readme hero sits under everything. Inter for
body only. One idea per frame; the headline does the work.

## Shipping

1. Real plates in, `npm run render`, `npm run verify` — it must print
   `✔ spec OK` three times with no placeholder warnings.
2. Look at `out/contact-*.png` cold. Can a stranger say what the app does from
   frame 1? Are 1–3 the strongest three? Same product across all eight?
3. Copy `out/ios/en-US/*.png` to the iOS fastlane screenshots dir (mirror of
   `macos/fastlane/screenshots_mac/` for the iOS platform), `out/mac/en-US/*.png`
   to `macos/fastlane/screenshots_mac/en-US/`. Then `fastlane <platform> screenshots`
   — this hits live App Store Connect metadata, so it's a deliberate step, never
   part of `render`.
4. iPad: Apple requires a 13" set if the app runs on iPad. Same frames, iPad
   plates. If you'd rather not maintain two sets right now, drop iPad from the
   build target until the iPad shell is worth showing.

## Locales

`LOCALES` in `strings.js` has all twelve store locales (en-US, en-GB, de-DE, es-ES,
es-MX, fr-FR, ja, ko, pt-BR, zh-Hans, ru, ar-SA). The app UI and voice are English-only,
so feature names stay English and every non-English voice frame says the voice is
English — `strings.js` throws at load if one doesn't, and `render.js` throws before
rendering if any frame's copy or `TYPE` is missing (no "undefined" on a frame).

Faces: VT323 titles cover Latin only. ru titles use Plex Mono 700 (Cyrillic faces
are loaded); ja / zh-Hans / ko / ar-SA titles and body use Hiragino Sans / PingFang SC /
Apple SD Gothic Neo / Geeza Pro by `<html lang>`. `TYPE[loc]` scales h1/sub and
line-height; ar-SA sets `dir: "rtl"` on the caption blocks only, and Latin runs in its
strings sit in `<bdi>`. `M1K3_FONTREPORT=fonts.json node render.js` records which
faces each text role actually used, to catch a fallback.

Without Pillow on the system python: `M1K3_PY="uv run --quiet --with pillow python3"`.

## Provenance

Pipeline lifted from `cartogram/CartogramMac/marketing/previews-v2` and the
`app-store-previews` skill on the `marketing/app-store-previews-v2` branch —
same frames/strings/render/verify split, same "real pixels only" rule, re-skinned
for the M1K3 brand. Specs checked against App Store Connect's screenshot
specifications, September 2026.

Signed: Kev + Claude, 2026-09-03

Review: Kev + claude-opus-5.5, 2026-10-22
Screenshots v2: the 10-frame order (duo replaces 06_brain-at-home; 09/10 new for
iPhone/iPad; Mac 06b + 09_you-approve), all 12 locales, Cyrillic/CJK/Arabic faces, RTL,
the duo layout, per-target frame filters, loud copy checks. The duo's Mac plate still has
"Serve my brain" OFF; its screen is cropped to keep the toggle and the MCP picker out.
Confidence: 0.7 — rendered and eyeballed per contact sheet; translations unreviewed by natives.

Review: Kev + claude-opus-5.5, 2026-10-22 (QA round 1)
Fixed the QA blockers/majors in the renderer: crop focus is now aspect-independent (the
laptop constant was wrong, hence the duo's black band) and takes a band [x,y,w,h,fill];
lifts can anchor over their own source; Mac caption lines step clear of lifts; the Life
field keeps out of measured type boxes; top-pair draws scaled devices (clock no longer
sliced); top-grid fills the canvas; eyebrows are capped in JS so iPhone/iPad/Mac keep their
casing; ja/ko subs break by phrase/word. Plates were not recaptured: 08 (web search ON),
Mac 05 (two rows), 10 (paste fallback), the Mac duo toggle OFF are framed around, not fixed.
Confidence: 0.75 — all 36 sets rendered and verified; contact sheets checked by eye on a
sample, not every frame at full size.

Review: Kev + claude-opus-5.5, 2026-10-22 (QA round 2)
New: `focus.bands` (stack bands of a capture at one scale, dropping rows: iPhone/iPad 08's
"Version 1.0.0 (1)", the memory naming a firm, the Speaking card's "I am Mike.", Mac 06's
"cold retard" row), `PLATE_MASKS` + mask.py (retouched copies in out/.plates: the Mac's
v1.0.0 badges and OFF switch, the ghost "I kno…" marquee, fox mesh in onboarding gaps and
beside the Mac card), `tileFocus` (07 tiles clear the status bar), `pairFocus`/`pairNudge`,
anchor `img` index, lifts keep a bottom margin, "Mac" caps in prose. Mac 01/04/05/06 lifts
anchored over their sources; Mac 08 is header + Spotlight (no Private Cloud Compute);
the duo screens show the window header and tabs. iPad drops 10. Copy: pt-BR 09 says
"inglês", ar-SA/zh-Hans/en Mac subs wrap by phrase.
Confidence: 0.75 — 36 sets re-rendered, verified, contact sheets opened for 11 of them.
Open: recapture the Mac brain-at-home (toggle ON, paired device), documents with a grounded
answer (05, every target), the iPad/iPhone Speaking plate on a line without "Mike", and the
privacy-label plates on 1.2.1 with web search OFF; each retires a mask or band above.

Review: Kev + claude-opus-5.5, 2026-10-22 (iPhone/iPad recapture, 1.2.1)
Every iPhone/iPad lift, mask, band and tile focus was measured again on the new plates
(frames.js). Retired: the Speaking "Mike" bands (03, both targets), the iPhone memories band
(06; no firm in the new list), and the old gap masks, which had been painting black stripes
across the Lil card. Kept, re-measured: the onboarding gap masks (the fox still shows between
the four cards) and an iPad 06 band that drops "Niamh Cullen…", a person's full name. New:
bands on 09 that take out empty black, so the "please" hint shows above the fold. verify.py
no longer flags a real plate that is a thin wireframe on black (the iPad fox) as a placeholder.
Confidence: 0.75. 24 sets rendered and verified; contact sheets read for en-US, ar-SA, ja and
ru, plus frames 01-04 and 09 at full size.
Open: the iPad onboarding plate shows Private Cloud Compute "unavailable" (Simulator), with
lattice through its dimmed card, under a sub that names Apple's private cloud. Recapture it on
an iPad with Apple Intelligence, or give iPad its own frame-04 sub. brain-at-home and
privacy-label (02/08/10) are still the September plates (14:08 clock).

Review: Kev + claude-opus-5.5, 2026-10-22 (QA round 1 on the 1.2.1 plates)
iPad 04 drops the PCC card (screen band + lift end at Home) and its sub says the private cloud
is there "where available" (strings.js IPAD_04_SUB, 12 locales); the screen starts below the
status bar, so the lift sits over its source unclamped (no doubled card). Card-corner lattice
goes via mask.py `keep` (rounded cards are never painted). iPad 03 bands both voice plates: the
reply card shows on the front device, the back shows fox + pill + mic (no transcript under the
bezel). 09 lifts only the "please" pill, `bare` (no box round the pill), on both targets.
iPhone 05 lifts the list; iPad 05 lifts toolbar + title + whole card. iPad 06 drops row 4 so the
lift's edge lands in padding. 07 crops each creature on its own (`tilePlateFocus`), band fade on
iPhone. Old plates (02/08/10) have the status bar banded out and the Settings nav ghosts
painted to the bar's grey. iPhone 03: the grey "N" face between the fox's legs keyed out
(`key: "bright"`). RTL: device tags stay left, the 2×2 grid reads from the right. de-DE tags.
Confidence: 0.75 — 24 sets rendered and verified; contact sheets read for en-US, de-DE, ja,
ar-SA (both targets), full-size crops of every changed frame in en-US.
Open: recapture documents with a PDF and a grounded answer (05 is still a two-row list over
black), voice-listening with a short utterance ending in "please" (the transcript is truncated
by the app), brain-at-home and privacy-label on 1.2.1 at 09:41 (retires the status bands and nav
masks), iPad onboarding where PCC is available, and chat with the fox clear of the action row.

Review: Kev + claude-opus-5.5, 2026-10-22 (QA round 2 on the 1.2.1 plates)
iPhone 03: `pairFocus.ios` drops the back screen's transcript and "please" pill (they ran under
the front bezel mid-word); fox, then mic. The pair spreads 25u/20u so the tail clears the bezel.
08: the nav-bar ghosts are now each column's own clean tone (mask.py `fill: "col"`, ramped up
from black), not a flat slab with hard edges; iPad's flat fill no longer smears the blue glow.
05/10 iPhone lifts are the card alone, `bare` with the card's own 80 px corner (no box in a
box). 06 iPhone ends on row 6's separator and empty card padding, not mid-row. iPad: mask.py
`key: "solid"` (a 7 px opening, 2 px rim) removes the fox's grey leg faces on the Speaking,
Listening, chat and Fox-tile plates and keeps the lattice. iPad 04 shows the PCC card as shot
("unavailable") under the lifted three, then "Private by design", and the band ends above the
resize grip; the iPhone 04 sub now carries the same "where available" hedge (IPAD_04_SUB).
iPad 03 tags sit in black above each fox (front device 160u higher, Interrupt out); 06 row 5
clear of the lift's shadow; 07 Inkfish window ends above "Listening…"; 09 pill 14u down; 01
lift drops the toolbar band and starts at the question; 02 grip painted out.
Confidence: 0.75 — 24 sets re-rendered and verified; contact sheets read; changed frames
checked at full size in en-US and spot-checked per locale.
Open: 08's corner "No data centers were harmed." beside 04's PCC card is Kev's call (brand
line). Still owed captures: documents with a PDF and a grounded answer (05), chat with the fox
clear of the action row (01), voice-listening with a short "please" line (09 truncation), the
iPad Speaking plate on a plain answer (03), brain-at-home and privacy-label on 1.2.1, and an
iPad onboarding plate with PCC available.

Review: Kev + claude-opus-5.5, 2026-10-23 (QA round 5: brain-at-home + privacy-label on 1.2.1)
New plates: iPhone/iPad brain-at-home ("Pair with your Mac", 09:41) and privacy-label (Settings at
Content Controls + Grounding; the iPad's also shows Answer ratings). Retired with the September
plates: `BAH_NO_STATUS`, both nav-bar `privacy-label` masks and the iPad brain-at-home grip mask.
02: the screen is the sheet's rows (`BAH_SHEET`). The sheet is the top ~51% of the iPhone plate
and ~28% of the iPad's, so DUO_PORTRAIT draws the device larger (800/900u) running off the
canvas's right and bottom edges, the `top` layout's bleed: the visible device is the sheet, text
whole. 08: the screen is Content Controls + Grounding on black (status and nav bars, Voice,
Appearance and Reading out); iPad adds the Answer ratings header and its "They stay on this
device" footer (the card's rows dropped to fit), with the resize grip masked black. 10: the
"No camera? Paste the link" section is banded out, "Codes expire…" follows the lifted card.
04 iPad: the band ends at the Home card (PCC "unavailable" and the lock line out) and
`IPAD_04_SUB` names only the device and the Mac over your own Wi-Fi (12 locales); the hedged
"where available" line is now `PHONE_04_SUB`, the iPhone's alone.
Fox legs (QA claim on the iPhone chat / Listening / Speaking / Fox plates), measured in the leg
rows: lattice lines are mid-grey (median 171-178, nothing above 200), so the grey/white split
doesn't separate them; a 7 px morphological opening does. chat, Listening and the Fox tile have
0.4-0.5% solid pixels in the region (largest patch 13×23 px, an edge-on sliver): black faces under
the lattice, the claim isn't borne out. Speaking has one solid 39×58 px face (the QA r3 "N",
already keyed by the existing mask); the iPad reference plates QA r4 flagged run 6.4%.
Confidence: 0.75 — 24 sets rendered and verified; contact sheets read for ios-en-US, ipad-en-US,
ios-ar-SA and ipad-ja; 02 (both targets), iPad 04 and iPad 08 montaged across all 12 locales, and
the changed frames checked at full size in en-US (02 also in ja and ar-SA).
Open: 08 shows "Web search in chat" ON with a footer naming DuckDuckGo and Apple's PCC under
"Nothing phones home." (honest, but Kev's call; a capture with it OFF reads cleaner). The Mac duo
draws plates/ios/brain-at-home whole: the new plate changes it on the next Mac render, which this
round did not run. The Speaking "N" face is an app render defect worth a look in the fox mesh.
iPad 04 translations unreviewed by natives.

Review: Kev + claude-opus-5.5, 2026-10-23 (QA round 6: 05 is a grounded chat turn)
iPhone/iPad 05 now use `ask-documents` (1.2.1 + #670, Mini answering "what do my lair notes say
about the roofline?" from the seeded notes, with the "Lair — planning notes" source chip and "Used
knowledge search"); documents.png stays on disk for the Mac 05 frame, which is unchanged. The lift
is the whole turn, question to "Used knowledge search", ~1.3× its source and anchored over it; the
answer is whole and unedited. The toolbar rows are banded out so the lift's top edge meets black,
not half-icons. New mask.py key `neutral`: on the iPhone plate the fox lattice (neutral grey) behind
the action row and chip goes black, while the chip text and icons (tinted, b - r 2-6) stay; the
answer bubble's rows are outside the mask. Every locale's 05 sub ("answers from your own files,
searched on the device") matches the turn.
Confidence: 0.8 — 24 sets rendered and verified; 05 read at full size on both targets and in the
ios-en-US, ipad-en-US and ios-ar-SA contact sheets.
Open: the iPhone answer names "Architect Niamh Cullen", the seeded full name that 06 bands out on
iPad. It can't be cut without editing the answer, so it's Kev's call: keep it, or recapture with
notes that use a role instead of a name. The iPhone and iPad turns are different runs (the iPad
answer is one line: "The original roofline is kept.").

Review: Kev + claude-opus-5.5, 2026-11-25 (lean pipeline; tracked in the repo)
Kev: "get lean, and optimal and keep refining the design and bugs". The code is tracked now (plates,
out/ and node_modules stay ignored). The renderer drives the installed Chrome (the bundled
chromium-1148 hung four hours unpacking; Chrome renders the Mac set in about 14 s). uv supplies
Pillow. `npm run <target>` is the whole pass, and verify.py's plate-drift check fails any frame
whose plate changed since the last by-eye `approve`. Mac 1.6 set: no lifts (Kev, 11-24); 04 on the
brain-picker plate; 08 re-cut for the Settings panes; 09 on the new agent-scripts plate (the pane
scrolls itself under the harness, and capture runs pin dark). Confidence 0.8: the drift check is
unit-tested, and the rest was run once end to end.

Review: Kev + claude-opus-5.5, 2026-11-25 (the Mac set looks like a real Mac)
Kev on the shipped 1.6 Mac set: "cropping oddly, and stretched in places - don't look like they're
running on a real device". Three causes: the laptop ran 280u off the right edge by design; 05, 06, 08
and 09 put zoomed (1.4–1.9×) or stitched crops of a window on the screen; the constellation plate was
1280×1024 blown up 2.2×. Now the whole laptop sits on the canvas at a gentle turn (-5°, was -12°), a
Mac screen is always the whole window (render.js refuses a crop), and plates are shot at the app's
first-launch 1280×800 (2560×1600 px), so the UI reads larger. Composition moved into the app: 05 is a
real grounded turn (ask-documents on the Mac), the recipe launches at shipped defaults (Context senses,
Spotlight, generation stats and chat auto-speak off; the introduction offer dismissed: each leaked from
the owner's defaults into a plate), and 07's companions are whole 16:10 windows. The Mac masks are
retired (the recapture cleared every defect they patched). The demo persona lost its villain beats and
its "I lied" row. Confidence 0.8: approved by eye; the UI is still small at store size, the honest cost.
Closes the 10-23 Open on the iPhone answer naming "Architect Niamh Cullen": the seeded notes give a first
name only now (the iPhone set's own recapture is still owed). Not mirrored: site/vr.html and demo-corpus/
keep the old persona text (demo-corpus/ is the hand-capture import, CAPTURE-PLAN §0; neither feeds
the harness plates). Re-tone both with the next hand capture.

Review: Kev + claude-opus-5-6, 2026-12-28 (the 2.0 iPhone/iPad set: a real answer in every frame)
The live frames were mostly settings and lists on black.
New English set (`ANSWERS`), new capture lane (`capture-sim.sh`), five answer plates in the harness, and the
search image with an exchange in it (`store_creative.py --answer`). Confidence 0.8: rendered, verified and
read at full and search size. The headlines lost their scanlines and glow the same day (`.clean`). Open: the iPad's 01 has no Airplane Mode icon (a simulator has none; the iPhone's
was shot on a phone the same day), and the Duo's English set still shows the old frames. (05's caption was ahead of the iPhone until the same day:
Memories there now lists every memory, and the plate shows that list.)

Review: Kev + claude-opus-5-6, 2026-12-30 (the 2.0 Mac set)
Real answers in the first four Mac frames, in the clean type of the iPhone's 2.0 set; 03 and 04 hide the face, which an answer
covers. The demo memories no longer say nothing is sent. Confidence 0.8: rendered, every answer read against its source, not yet
seen on the store. Open: the app's text is still small at search size, and the Mac set outside English is the 1.6 one.

Review: Kev + claude-sonnet-5-6, 2026-12-30 (the 2.0 set in every language)
The ten translated languages get the answer set on iPhone, iPad, Duo and Mac (`answers-l10n.js`), so no render carries
"Nothing phones home" or a companion any more. `screenshots.py` uploads all of it. Confidence 0.65: every iPhone, iPad
and Mac contact sheet read; the copy is machine-written and unread by a native, its privacy lines included; the Duo's
2.0 frames wait for plates. Open: the older `COPY` / `PORTRAIT` / `LANDSCAPE` frames are now dead code; the demo memory
"Has asked me four times whether I phone home" is still on every 05.

Review: Kev + claude-sonnet-5-6, 2026-12-30 (corrected memories, the Duo's outer set)
The iPhone and iPad `memories-list` plates that no longer claim nothing phones home are stamped: looked at by the
coordinating session, which approved them, and by this one; not yet by Kev. The Duo set is built from the outer
screen. Russian Mac 07 and Arabic 01 say what they mean at the cost of a line. Confidence 0.7. Open: the Duo plates
are not stamped, so the uploader refuses that set until someone runs `verify.py --approve` on it; App Store Connect
has not yet been given a 1398×2034 Duo picture.

Review: Kev + claude-sonnet-5-6, 2026-12-30 (second review on #1057)
The Japanese and Korean Mac-brain frames say your own Wi-Fi, not a home one. The pictures uploaded from the merged set
still carry the old line until those frames are rendered and sent again. Confidence 0.7: no native read.
