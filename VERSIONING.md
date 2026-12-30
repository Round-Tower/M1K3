# Versioning

One user-facing version per release for the Apple apps (Mac, iPhone, iPad).
Android has its own number, on its own tags. `1.0.0` is the store debut.

## The scheme

**Semantic versioning, three components: `MAJOR.MINOR.PATCH`.**

- **MAJOR** — a new era of the product (the store launch is 1).
- **MINOR** — features (new senses, new brains, new surfaces).
- **PATCH** — fixes.

An Apple release bumps **one line in one commit**, `MARKETING_VERSION`, and
every Apple target reads it. Android moved in the same commit up to 1.2.1
(2026-10-22) and has not since: 1.3.0 to 2.0.0 changed `macos/project.yml`
alone, and Android ships builds of 1.2.1. Its version moves when an Android
release needs it to.

A hotfix bumps the version on its own branch, so master can pass over a number
(1.6.2 was `hotfix/1.6.2` only: master went from 1.6.1 to 2.0.0).

## Where each platform reads it

| Surface | Source of truth | Build number |
|---|---|---|
| macOS (TestFlight / MAS / nightly DMG) | `macos/project.yml` → `MARKETING_VERSION` | **Xcode Cloud auto-managed** — increments per cloud build, no repo commit. The repo's `CURRENT_PROJECT_VERSION: "1"` only feeds local/nightly builds, which never ship to a store. |
| iOS / iPadOS (TestFlight / App Store) | `macos/project.yml` → `MARKETING_VERSION` (inherited by the `M1K3iOS` target — one number, no second edit) | **Xcode Cloud auto-managed**, the same counter as macOS: Mac and iOS archive in one `Release` run into the single universal `app.m1k3` record, so a run mints e.g. build `266` for both platforms (ASC keys build numbers per platform, so the shared number is legal and convenient). |
| visionOS (target exists, no archive action yet) | same `MARKETING_VERSION` (`M1K3visionOS`) | Xcode Cloud, once a visionOS archive action is added to the workflow. |
| Android (Play) | `app/composeApp/build.gradle.kts` → `m1k3Version` (`versionName`) | `versionCode = (MAJOR×10000 + MINOR×100 + PATCH) × 1000 + BUILD` (so `1.2.1` build 7 → `10201007`). BUILD is 1–999 and comes from the `android-<version>-<build>` tag (`app/docs/PLAY.md`); a local build is 0. Monotonic and derivable — never hand-pick an unrelated integer. |
| Desktop (Compose, unshipped) | `app/composeApp/build.gradle.kts` → `packageVersion` | — |

The App Store Connect **version string must match `MARKETING_VERSION`
exactly** when creating/submitting a store version (the current draft record
should read `1.0.0`).

## Release checklist (versioning part)

1. Pick the new version by the scheme above.
2. Update `MARKETING_VERSION` in one commit: `chore(release): v<X.Y.Z>`.
3. Merge to `master`, then cut a release tag (`macos/tools/asc/release_tag.py cut --confirm`):
   the tag starts Xcode Cloud, which archives the new version and mints the build number
   itself. A merge alone builds nothing on Xcode Cloud (2026-10-17).
4. Android: a tag `android-<version>-<build>` builds the AAB and sends it to
   Play's internal track (`app/docs/PLAY.md`). A new Android version is a change to
   `m1k3Version`, in its own commit; `versionCode` follows from it. Play rejects a reused
   `versionCode`, which is the guard the scheme exists to satisfy.

<!--
Signed: Kev + claude-sonnet-5, 2026-09-01, Confidence 0.9 (the Mac half is the
already-live Xcode Cloud behaviour, written down; the Android scheme is the
standard derivable-versionCode pattern, chosen ahead of the first Play upload
so there is no legacy integer to migrate around). Prior: none (new file).
Review: Kev + claude-opus-5-5, 2026-10-17 — step 3: a release tag starts Xcode Cloud, not the merge
(the compute hours ran out on per-merge archives). Confidence 0.85.
Review: Kev + claude-fable-5.2, 2026-12-09 — the Android code gains a build (× 1000 + BUILD): the
internal track takes many builds of one version and Play takes a code once. No bundle had been
uploaded under the old scheme, so nothing migrates. Permanent from the first upload: Play never
takes a lower code again. Confidence 0.8 (the arithmetic is pinned in tools/play/test_play.py).
Review: Kev + claude-opus-5-6, 2026-12-30 — says what releases do: Android's number has stood at 1.2.1
since v1.2.1 while the Apple apps went on (read from every chore(release) commit), and a hotfix's bump
stays on its branch. Confidence 0.85; whether Android should follow the Apple number again is Kev's call.
-->
