# ADR-0006: User-Initiated Network (retire "Zero Network" stance)

**Status:** ACCEPTED
**Date:** 2026-04-19
**Deciders:** Kev Murphy + Claude

MurphySig: kev+claude / confidence 0.9 / 2026-04-19
Context: shipped WebSearchExecutor + HttpModelDownloadManager. Manifest
already grants INTERNET. Privacy test + marketing copy still claim "zero
network" — a lie. Fix the story.

---

## Context

Early M1K3 shipped with a strong narrative: *Zero network permission. 100%
local.* That was true when the app did nothing but on-device inference.
It is no longer true. Two shipped features need the network:

1. **Model downloads** — `HttpModelDownloadManager` + `ModelDownloadWorker`
   pull GGUF weights (Mini/Lil/Big tiers) from HuggingFace on first launch.
   The user triggers the download; there is no reasonable way to ship these
   inside the APK (500MB – 2GB per tier, three tiers, Play 150MB APK cap).
2. **Web search tool** — `WebSearchExecutor` (DuckDuckGo Instant Answer API)
   is one of 15 tools the LLM can invoke. The user (or the LLM acting on
   their behalf) calls it by name; searches are not speculative.

The manifest already declares `INTERNET`, `ACCESS_NETWORK_STATE`, and
`ACCESS_WIFI_STATE`. But:

- `ManifestPrivacyTest.kt` AC1–AC3 assert those permissions do **not**
  exist. The test fails on every CI run.
- User-facing copy in ~8 screens (onboarding, settings, about, eco stats,
  demo) still says *"Zero network permission"* / *"ZERO network"* /
  *"0 bytes transmitted"*. This is dishonest.
- `EcoCalculator.calculateSavings` hardcodes `bytesSent = 0` with the
  comment *"Always 0 - privacy enforcement"*, and `EcoMetricsRepository`
  throws `IllegalStateException` on non-zero bytes. The SQLDelight schema
  has a `CHECK (bytes_sent = 0)` constraint.
- `app/CLAUDE.md` line 126: *"Zero INTERNET permission in manifest."* —
  load-bearing for contributors reading the file to understand the app's
  invariants.
- No ADR documents the permission decision.

Shipping anything marketing-facing without fixing this makes us dishonest.

---

## Decision

**Retire the "zero network" stance.** Adopt a new headline and a clearer
set of invariants.

### New headline

**"Your device is the cloud."**

Support line: *"M1K3 runs on your phone, not in someone else's data centre.
Network is a tool you wield, not a default."*

### New privacy invariants (enforced, not aspirational)

1. **Chat inference stays on-device.** No cloud LLM fallback, ever.
2. **Network calls are user-initiated.** Two callers reach the internet:
   `HttpModelDownloadManager` (user opts into a download) and
   `WebSearchExecutor` (user or LLM explicitly invokes the tool). A third
   stays on the local network: M1K3 Home's Network look (`AroundReader`,
   ADR 0009) asks the system's mDNS discovery who is on the LAN when its
   button is pressed, and keeps counts only.
3. **No analytics, telemetry, crash reporting, or tracking SDKs.**
   Enforced at dependency-classpath level by `ManifestPrivacyTest` —
   any Firebase / Crashlytics / Sentry / Mixpanel / Segment import will
   break the test.
4. **No background network.** WorkManager downloads are user-triggered;
   no periodic sync, no auto-update, no phone-home.
5. **SQLCipher at rest.** Conversations encrypted with a per-device key.

### What we keep

The OnboardingScreen ethos copy (lines 333, 335, 336) is still true and
stays verbatim:
- *"Your conversations never leave your device."*
- *"Your data stays on your device, always."*
- *"No account. No tracking. No compromise."*

These are the strongest parts of the story. They survive the pivot.

---

## Consequences

### Positive
- Honest marketing. Users who inspect the manifest will see INTERNET and
  understand why (ADR reference, manifest comment, onboarding copy).
- Stronger test-level enforcement. Dependency-classpath audit catches
  analytics SDK creep at CI time, not at release time.
- Eco story pivots from a binary "0 bytes" claim to a more defensible
  "cloud inference bytes avoided" metric (see ADR-follow-up for
  EcoMetrics migration).

### Negative
- Loss of the punchy *"Zero network permission"* line. The new headline
  *"Your device is the cloud"* is good but different.
- The `ManifestPrivacyTest` rewrite is a visible reversal — future
  contributors will see the inverted assertions and may need context.
- `EcoMetricsRepository.bytes_sent = 0` database invariant is no longer
  defensible. Schema migration landed in a follow-up commit.
- **ML Kit transitive telemetry — audited 2026-04-19.** `MlKitGenAiEngine`
  (on-device Gemini Nano) pulls in `com.google.android.datatransport` via
  ML Kit vision deps. Concrete findings:
  - **Prompts and responses stay on-device.** AICore processes user
    content locally; no prompt content crosses the wire. Sources:
    developers.google.com/ml-kit/genai/data-disclosure, ml-kit/terms.
  - **What DOES leave:** anonymous API invocation events, latency, model
    version, error/crash reports, aggregated usage counters. Sent via
    Google Play Services' Firelog / `datatransport` to
    `firebaselogging-pa.googleapis.com` / `crashlyticsreports-pa.googleapis.com`.
    Includes install IDs + app metadata; no PII by default.
  - **AICore itself** (the system service backing Gemini Nano) reports
    separately at the OS level, governed by Google Play Services privacy
    policy — outside app control. User-level opt-out: Settings → Google →
    Usage & Diagnostics.
  - **Our position:** we keep ML Kit (killer feature: on-device Gemini
    Nano without a 2GB download). We disable Firebase SDK auto-collection
    as belt-and-braces (`firebase_data_collection_default_enabled=false`
    in manifest) so any transitive Firebase SDK that appears stays dark.
    ML Kit's own datatransport usage-stats stream is NOT app-toggleable
    without stripping the dep entirely (which breaks GenAI init).
  - **User-facing disclosure:** Onboarding + Settings privacy copy calls
    out ML Kit explicitly: "On-device chat uses Google's Gemini Nano.
    Your prompts never leave the device. ML Kit sends Google anonymous
    usage counters (model version, crash reports) as part of Play
    Services — you can disable at the OS level in Settings → Google →
    Usage & Diagnostics."
  - **Addendum, 2026-08.** This whole engine path (`MlKitGenAiEngine`,
    `AndroidOnDeviceAi`, `MlKitAvailabilityChecker`, `OnDeviceAi`) was
    traced and confirmed NEVER wired into the real chat flow —
    `ChatScreenViewModel` has always talked to
    `app.m1k3.ai.assistant.ai.BaseLlmEngine` (Ma/llama.cpp) directly. It
    was dead weight: registered in Koin, never `get()`-ed. Removed
    outright, along with the ML Kit Vision/CameraX deps it dragged in
    (also unreferenced by any real feature). This audit's findings stay
    here as the historical record of what that dependency actually did
    while it shipped — nothing in the app depends on ML Kit any more.

### Alternatives rejected

- **Bundle models in the APK.** Play caps APKs at ~150MB; our smallest
  tier is 484MB. Fails.
- **No web search.** Kills a tool users want. The privacy gain is illusory
  since model downloads already need network.
- **Ship with `INTERNET` but a runtime "network off" toggle.** Complexity
  for no real benefit — the honest story is that downloads and searches
  are user-initiated, which is already a user-visible toggle.

---

## Enforcement

- `AndroidManifest.xml` — inline comment above `INTERNET` cites this ADR.
- `ManifestPrivacyTest.kt` — rewritten to assert INTERNET present + no
  analytics libraries on classpath. Runs on Pixel 9a instrumented test.
- `app/CLAUDE.md` — privacy section rewritten with pointer to this ADR.
- Follow-up task: EcoMetrics schema migration (`CHECK (bytes_sent = 0)`
  removal + `cloudBytesAvoided` field + real byte tracking in
  HttpModelDownloadManager + WebSearchExecutor).

---

## Addendum (2026-08-20)

The ambient-context layer (`WeatherContextProvider`, `LocationContextProvider`,
`HealthContextProvider`, `ScreenTimeContextProvider`, `NotificationContextProvider`
+ `MaNotificationListenerService`) was removed. `WeatherContextProvider` called
`api.open-meteo.com` on its own initiative — not user-triggered — which violated
this ADR's core invariant (#2) outright. The others were a privacy surface the
Mac product (`macos/docs/CONTEXT_TOOLS_PLAN.md`) had already parked on a security
audit: ambient facts spoken in a chat risk getting distilled into permanent
memory without the consent model that owns deliberate writes. Only the user-name
feature survives (`UserNameProvider`, no network, no ambient permission).

## Addendum (2026-12-04)

ONNX Runtime's Android package registers a content provider,
`ai.onnxruntime.TelemetryInitializer`, through manifest merging. A provider runs
at app start, and this one loads the native library and builds a telemetry HTTP
client. It was in the app at 1.29.0 and is still in 1.32.0. On a debug launch of
1.32.0 it logged "Unable to initialize telemetry" (the native half is not in the
published library) and sent nothing, but what it does on another version is not
ours to control, so it is removed from the merged manifest.

Enforcement gained two checks:

- `verifyNoTelemetryComponents<Variant>` (in `composeApp/build.gradle.kts`, run
  by every assemble) fails the build if the merged manifest holds a provider,
  service, receiver or activity whose class name contains "telemetry". Seen to
  fail without the manifest removal and pass with it.
- `ManifestPrivacyTest.androidManifest_registersNoTelemetryProvider` asserts
  the same of a real install.

Both check names only. Not covered: a library that reports under another name.
ML Kit's own counters, which ride Google Play Services (see the manifest
comment), are unchanged and still outside this ADR's control.

## Addendum (2026-12-04, later): M1K3's voice

Settings > Voice > "M1K3's voice" has a Download button. Tapping it fetches two
files from Hugging Face (`onnx-community/Kokoro-82M-v1.0-ONNX`, 93 MB together):
the Kokoro model and Daniel's voice. It is user-initiated (the size and the host
are on the row before the tap) and it goes through `HttpModelDownloadManager`,
so there is no new network caller and the allow-list is unchanged.

Unlike the brains, each file is pinned to one commit of the repository with its
exact size and SHA-256 (`KokoroVoicePack`), and a file that does not match is
deleted, never loaded. Until the files are on the phone, and whenever Kokoro
gives no audio, the phone's own voice speaks. Speaking itself uses no network.

## Addendum (2026-12-04, later): web sources open in a private page

A web search answer ends with its sources as rows, one per site. Tapping a row
opens that page inside the app (`PrivatePage`, a WebView). This is the second
thing in the app that loads arbitrary web content, so its rules are written down:

- **Only a tap opens a page.** `WebAddressPolicy.decide` refuses an address that
  arrives as model output. The rows themselves come from the search tool's
  results; a "Web sources" list the model types is cut from its answer.
- **https only, and never this device or this network.** Loopback, private
  ranges, link-local (cloud metadata), carrier NAT, multicast, `localhost`,
  `.local`, IPv6 local ranges, by literal or by a name that resolves into one.
  A failed lookup refuses. A URL two parsers could read two ways has no host.
  The same check runs on the first page, every redirect and link, and every
  image, script or frame the page asks for.
- **Nothing is kept.** No cookies, site storage, cache or saved forms while it
  is open; history, cache, storage and cookies are cleared when it closes.
- **The page gets nothing of the phone.** No files, camera, microphone or
  location, no downloads, no other apps. Scripts run; no app code is exposed
  to them.

New network callers, both added to the allow-list: `PrivatePageKt` (the WebView)
and `HostLookup` (the name lookup behind the address check).

Known gaps: a web socket, a preconnect and a DNS prefetch are not offered to
the request check; a name can resolve differently for the page than it did for
the check; WebView's Safe Browsing is left on, which
is Google's service. Cookies are turned off for the whole app's WebView, not
only this one: it is the only WebView there is, and a second one would have to
know that.

An independent security read the same evening found two of the claims above
false as first written, and both were fixed before anything was pushed. Some
spellings of local addresses passed; they are now read by value. And a "Web sources"
list the model typed could still become rows with tools off, while an answer
streamed, or with two headings; the list is now cut at every answer exit, from
its first heading, and rows are read only from a finished answer. The rows are
still text in the stored answer, not a field of their own: that cut is what
keeps them honest.
After one page was opened and closed on an emulator there was no cookie file
and the cache folders held only their indexes; that is one look, not a proof.

Signed: Kev + claude-fable-5.2, 2026-12-06 (this addition to invariant 2 only)
Prior: Unknown (the rest of this file carries no signature).
Context: #956's review. Invariant 2 named two callers while M1K3 Home's Network look had become
a third user of the network permission. It is named now, with what makes it different (local
network only, a button press, counts kept).
Confidence: 0.8.

## Addendum, 2026-12-11: every download is accepted first

Invariant 2 says a download is user-initiated. Three were not, found by reading the code on
2026-12-11:

- **EmbeddingGemma** (about 334 MB, the model that finds a note by its meaning) was fetched by
  `MainActivity.onCreate` at every launch until it was on the phone, and again by any chat turn
  that looked for notes and any import. Nothing was asked and nothing was shown.
- **A brain** was fetched by one touch on its row in Settings or the chat's brain menu, and
  "Download again" deleted a brain's file and fetched it again. The size was on the row or nowhere,
  never at the touch.
- **Gemini Nano** was downloaded through Google Play services by the load of Mini on a phone where
  it was downloadable.

Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice animation
for each required". What holds now:

1. **The downloader refuses a file nobody accepted.** `HttpModelDownloadManager.download` checks
   `DownloadConsent` before it opens a connection (`DownloadGate`). So a new caller cannot fetch
   a file by forgetting to ask: it fails. `DownloadNeedsAYesTest` holds this against the real class.
2. **A yes is written only by a control that names the size and the host:** onboarding's brain
   pick, the brain ask (`BrainFetchAsk`, for Settings, the chat's brain and engine menus and
   "Download again"), the notes card on Documents and its Settings row, the voice's row and
   onboarding card, and the Look panel's "Download N MB" button.
3. **A yes lasts until the file lands, the fetch stops, or the person cancels.** A fetch that
   stops by itself (a dropped connection, a file that fails its check) gives its yes back, in the
   chat, in the notes model's store and in both workers, so trying again is asked for. Only a
   fetch the app's closing cut short keeps its yes and resumes: WorkManager's workers while the
   system still retries them, and the notes model at launch when part of it is already here. It
   is not a standing permission: a touch on a brain always asks, whatever is on record. It is kept in its own preferences file, which is left out of backups, so
   a restored phone asks again.
4. **Loading never fetches.** `MaEmbeddingEngine.loadModel` fails without its file, and notes are
   found by their exact words until it is there; notes saved meanwhile get their vectors when it
   arrives (`SqlDelightPassageRepository.embedMissing`). `GeminiNanoEngine.initialize` fails when
   Nano is not on the phone, and `MiniBrainPolicy` picks Nano only when it already is. The notes
   model is pinned to a commit and a SHA-256; one that is here and will not load says so, and is
   fetched again only after its own yes.
5. **Each download is seen arriving:** `DownloadArrival`, the thing's own pixel picture filling.

Not covered: ML Kit's own traffic (the ML Kit addendum above), and whatever Android's AICore
fetches for itself; if a phone fetches Nano by itself, Mini changes to it at the next launch.
A debuggable build's eval run says yes for itself (`EvalHarness.embedderForEval`); it is started
over adb by a developer.

Signed: Kev + claude-fable-5.2, 2026-12-11 (this addendum only)
Prior: Unknown (the rest of this file carries its own signatures or none).
Context: Kev's ruling above, after the Play listing's claims were read against the code.
Confidence: 0.75. The gate and each way in are unit-tested, and the notes model's ask, fetch, landing
and backfill were walked on the m1k3_dev emulator. No phone has run it, and no phone with a
downloadable Gemini Nano has been tried. Four independent reads before the first push (three of the
code, one of its security) found, among other things, that a yes could outlive what the person meant;
points 2 and 3 are as they stand after that.

## Addendum, 2026-12-31: M1K3's ears

Two files from Hugging Face (`TelegramMessenger/TinyASR`, 34 MB together), pinned and hashed, through
`HttpModelDownloadManager` after a tap on a control that names the size and the host (Settings > Voice, or the recorder's
list). No new network caller. Once here, voice mode and dictation listen with them and not with the phone's recogniser, so the
warning that speech may use the internet (`SpeechWhere`) has nothing to warn of. Signed: Kev + claude-opus-5-6 (this addendum
only). Confidence 0.85.

## Addendum, 2026-12-15: a tapped source can be read

A web answer was built from the search service's snippets alone, and on Kev's Pixel those answers
ran to 34 to 74 tokens. The first plan was to fetch the top result pages after every search. A
challenger read stopped that: it would have made the phone visit sites the person never chose, which
is what "Only a tap opens a page" (the addendum of 2026-12-04) rules out, and web search is on by
default. What was built instead:

- **More from the same search, no new party.** The service's own summary is kept at up to 1,200
  characters (it was cut to a snippet's 250), and the results are fetched beside a summary
  (`WebGrounding.wantsResults`). Both requests go to DuckDuckGo, as before.
- **"Read <site>" under a web answer.** One chip, naming the site of the answer's first source. A tap
  fetches that one page (`PageReader`), and the question is answered again from the parts of it that
  bear on the question (`PageText.passages`, by shared words: no model picks them). The tap is the
  person's line in the chat ("Read corkjazz.ie"), and the page is the one source under the new answer.

`PageReader` is a new network caller. Its rules, each in code:

1. **Only that tap.** The chat fetches an address only if it is a source under its last answer
   (`WebGrounding.isSourceOf`; sources come from the search tool's results, and a list a model types
   is cut). A search never fetches a page. It follows the web search switch.
2. **https only, never this device or this network**, by `PrivatePageGuard` on the first address and
   on every redirect before it is opened. Redirects are followed by hand, three at most.
3. **One GET and nothing of the phone.** No cookies sent or kept, no referrer, a plain user agent,
   no images, scripts or frames.
4. **A page of text only**, 400 KB at most, uncompressed, within six seconds by the clock for the
   whole read; the connection is closed under a read that runs over.
5. **The page is untrusted text.** Scripts, styles, navigation and elements a reader could not see
   are dropped; what is left is framed and cleaned like a search result (angle brackets replaced,
   invisible and control characters removed, one line a passage). A read turn offers no tools, and
   its prompt holds the page and the question only: no notes, memories, earlier chat or Home facts,
   so a page cannot ask the brain to repeat what it was never shown.
6. **A page cannot make the phone work hard.** It is turned into text in one forward pass
   (`PageText.readable`), pinned by a timing test on 400 KB of the worst inputs found.

What the site learns: the phone's network address and that this page was asked for, as if the
source row had been tapped and opened. It is not told the question.

Known gaps: a name can resolve differently for the connection than for the check (https stands
behind that, as for the private page); text hidden by a stylesheet class, not an inline style, is
still read; a consent wall or a bot challenge is read as if it were the page. The Play listing says
web search "goes to DuckDuckGo": still true of the search, but it does not mention this tap, and
its wording is Kev's.

Signed: Kev + claude-opus-5.5, 2026-12-15 (this addendum only)
Prior: Unknown (the rest of this file carries its own signatures or none).
Context: Kev, after reading his Pixel's log: "adding better search tool capabilities ... would be
the next two levers", then "Let's do all the above".
Confidence: 0.75. Each rule is unit-tested with fakes (`PageReaderTest`, `PageTextTest`,
`ChatScreenViewModelReadPageTest`). A security read and a code review before the first push changed
rules 4 to 6 (a hostile page could stall the first cut for minutes; a read that gave up could still
open its next redirect; the page shared a prompt with the person's notes). One real page has been
read, on the m1k3_dev emulator: nhs.uk, 68 KB in 528 ms, and a 32-token search answer became a
90-token one.
Open: read five real pages on the Pixel (a news site, Wikipedia, a consent wall, a PDF link, a slow
one) and say what came back.
