# M1K3 for Android on Google Play

How a build gets from this repo to a tester's phone through Play's **internal testing** track,
with nobody at the Mac. Production is not in here: a store release is Kev's, by hand.

## The loop, once it is set up

```bash
tools/play/play.py next                      # prints the next tag, e.g. android-1.2.1-7
git tag -a android-1.2.1-7 -m "android-1.2.1-7" && git push origin android-1.2.1-7
gh run watch -R Round-Tower/m1k3 "$(gh run list -R Round-Tower/m1k3 --workflow android-play.yml --limit 1 --json databaseId --jq '.[0].databaseId')"
```

The tag **is** the release (`.github/workflows/android-play.yml`). It may sit on a branch commit:
merging to master ships the Mac's public nightly, and an Android build must not need that.

| Tag | What happens |
|---|---|
| `android-<version>-<build>` | tests, the unsigned store bundle, then signed and sent to `internal` |
| `android-<version>-<build>-dryrun` | tests and the bundle only: no key, no upload, needs no setup |

The run's summary ends with one of two lines, read back from Play after the commit:

- `LANDED completed`: testers get it from the Play Store (auto-update, or Play Store ▸ M1K3 ▸ Update).
- `LANDED draft`: Play still calls the app a draft and takes only drafts. A draft reaches nobody.
  Owed: Play Console ▸ Testing ▸ Internal testing ▸ the draft ▸ Review and roll out.

One tag at a time: wait for a run's `LANDED` line before pushing the next tag (runs share one
queue, and GitHub drops a run that is still waiting when a third arrives).

`<version>` must be the tree's (`val m1k3Version` in `app/composeApp/build.gradle.kts`). The version
code is derived (`/VERSIONING.md`): version × 1000 + build, so `android-1.2.1-7` is `10201007`.
A dry run uses up its build number too.

## The listing: words, icon, pictures

What the Play Store shows for M1K3 lives in `app/store/play/` and goes up by a tag too.

```bash
tools/play/listing_art.py icon && tools/play/listing_art.py feature   # redraw the icon and the feature graphic
tools/play/listing_art.py shots --captures <folder>                   # captures + captions.tsv → phone screenshots
tools/play/listing.py --check                                         # Play's limits and sizes, no network
tools/play/play.py next --listing                                     # prints e.g. android-listing-3
git tag -a android-listing-3 -m "android-listing-3" && git push origin android-listing-3
```

| Tag | What happens |
|---|---|
| `android-listing-<n>-dryrun` | the check, then Play judges the words and pictures in an edit that is thrown away |
| `android-listing-<n>` | the same, then the commit: Play holds them |

- **Words:** `listing/en-US.md` (`## title` 30 characters, `## short` 80, `## full` 4,000).
  `listing/LANGUAGES` names the languages; a new one needs its file and its line.
- **Pictures:** `pictures/icon.png` (512×512), `pictures/feature_graphic.png` (1024×500),
  `pictures/phone/<language>/` (2 to 8). A screenshot is a real capture of the store build under one
  line of caption: a phone's own screen is taller than Play allows (the long side at most twice the
  short), so a capture never goes up as it is.
- **Only what differs is sent.** A second run of the same tag's content sends nothing.
- **A listing that fails its check stops build tags too:** the tool's tests run first on every tag,
  and one of them is the check of what `app/store/play/` holds. Keep the folder whole on any commit
  that may be tagged.
- **Every claim in the words is checked against the code, not the README.** Three that are easy to
  get wrong: web search is ON by default; a model for searching notes (about 320 MB) downloads at
  first launch with no tap; and on phones with Gemini Nano, Google's library sends Google anonymous
  usage and crash counts. So never "nothing leaves the phone", and never "no data collected".
- **What the tool does not hold:** the category, contact details, the privacy policy link, and the
  App content declarations (Data safety, content rating, target audience, ads). Those are Kev's, in
  the Console. Production needs them; the internal track does not.
- While the app has never been in production, a commit changes what internal testers see and
  nothing else. Once it has, Play reviews every listing change.

## What the Play build is, and is not

- It is the `release` build type: R8, no developer rows: no model names under the brains, no
  fox switch, no eval door (`DevBuild.kt`).
- **Big's engine is a choice here too** (Kev, 2026-12-10: "I think we need LiteRT as standard"):
  the brain menu has "Big runs on" with llama.cpp, LiteRT · CPU and LiteRT · GPU.
- **A new Big is LiteRT · CPU** (Kev, the same day: "bigs default should be lite RT"): picking Big
  on a phone with no Big file fetches LiteRT's own file (about 2.6 GB) and no llama.cpp file.
  GPU is one touch away on the same file. A phone that already holds Big's llama.cpp file stays
  on llama.cpp until a LiteRT row is touched.
- **If LiteRT will not load on a new Big** (one with no llama.cpp file): the GPU row steps down
  to LiteRT · CPU on the same file and says so in the chat. If CPU itself will not load, the
  "M1K3 needs a model" screen says why and its button tries the load again; it fetches nothing.
  The 3.1 GB llama.cpp file is fetched only when the llama.cpp row is touched.
- Before 12-10 (builds 1 and 2) the store build had no engine rows at all.
- It is arm64 only (`-Pm1k3.abis=arm64-v8a`).
- It is signed by Play. A phone carrying a build installed over adb (debug key) must **uninstall it
  first**, and that removes its chats, memories, recordings, places and model files, and the home
  and assistant roles. After that, adb installs of `optimized` no longer go over the Play build.

## One-time setup (Kev)

All of it has run (2026-12-11).

- [x] **Play Console ▸ Create app**: M1K3, package decided by the first bundle (`app.m1k3`), free.
      Accept Play App Signing (Google holds the signing key; ours is the upload key).
- [x] **The upload key**: `tools/play/setup.zsh key`. Then a second copy of the keystore and its
      password somewhere that is not this Mac.
- [x] **The first bundle, by hand** (Play takes an app's first bundle only through the Console):
      `tools/play/setup.zsh bundle 1`, then Testing ▸ Internal testing ▸ Create new release ▸ upload
      the file it names ▸ **roll it out**. Add yourself under Testers and open the opt-in link on the
      Pixel. The Console may ask for declarations first (foreground services: microphone, media
      playback, data sync; the Data safety form): what it asks for on an internal track is not
      something this repo could check.
- [x] **The identity Play knows**: `gcloud auth login`, then `tools/play/setup.zsh cloud`. It prints
      an address: Play Console ▸ Users and permissions ▸ Invite, **M1K3 only**, "Release apps to
      testing tracks", never production.
- [x] **GitHub**: `tools/play/setup.zsh github` (the `play-internal` environment taking `android-*`
      tags only, the key and two variables in it, and a ruleset so only an admin makes such a tag).
- [x] **Prove it before relying on it**: a `-dryrun` tag (the first Linux build of the native code),
      then a real tag, then the build installed from the Play Store on the Pixel and opened.
      If that run says `LANDED draft` after the hand roll-out above, hands-off delivery does not
      work yet and each build needs the roll-out tap.
      **2026-12-11: `android-1.2.1-3` said `LANDED completed`** (run 48774144530). Not yet done:
      that build installed from the Play Store on the Pixel and opened.

## When a run is refused

- **"The given credential is rejected by the attribute condition"** (the `auth` step): Google's
  provider condition does not match the token GitHub sent. It compares the repo's name with its
  capitals as GitHub spells them. `tools/play/setup.zsh cloud` writes the right condition and prints
  the old and the new; then re-run only the failed job (`gh run rerun <run> --failed`). The bundle
  is kept for 14 days, so nothing is rebuilt and the build number is not used up.
- **A 403 from Play in the `listing` job:** the service account may not edit the listing. It needs
  "Manage store presence" on M1K3 in the Console's Users and permissions.
- **`play.py next` names a build that is already on Play:** it reads tags only, and a bundle
  uploaded by hand has no tag. Use the next number up.

## Where the keys are

| What | Where | If it is lost |
|---|---|---|
| Upload keystore | `~/.android/m1k3-upload.jks`; a copy in the `play-internal` environment's secrets | Play support resets the upload key |
| Its password | Keychain `claude-env` / `M1K3_PLAY_UPLOAD_KEY_PASSWORD`; the same environment | as above |
| Play's identity | service account `m1k3-play`, reachable only by Workload Identity from this repo, an `android-*` tag, the `play-internal` environment | make another and invite it |

What that identity can do: send builds to the testing tracks, and (since the listing tag,
2026-12-11) rewrite the store listing's words and pictures. A listing tag is as much an admin's act
as a build tag.

The Play client the `deploy` job installs is hash-locked in `tools/play/requirements.txt`. To move
it: `uv pip compile --generate-hashes --python-version 3.12` over the two top-level pins
(`google-auth`, `requests`), and commit the result.

Branch code runs beside the upload key in the `deploy` job (the tool, and the workflow file as the
tag has it). What bounds that: only an admin can push an `android-*` tag; Gradle and every
third-party build step run in the keyless `build` job; the key can only upload, and only to this
app's testing tracks. The `listing` job holds no key: it runs with the identity alone.

<!--
Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.5, Prior: none (new file).
  Context: Kev, 2026-12-09: "we need to get M1K3 onto the Play Console for internal testing, and
  deploying while I'm away". The shape follows mariachi-rumble's docs/RELEASING.md, which is live on
  Play; what differs is that no reviewer stands between a tag and the internal track. Nothing in
  "One-time setup" had run when this was written, and whether Play takes a completed release from
  the API after one hand roll-out is from community reports, not from Google or from a run of ours.
  Open: after the first real tag, write here which LANDED line it gave.
Review: Kev + claude-fable-5.2, 2026-12-11 — the Open is closed: `LANDED completed` on build 3, so
  the API takes a completed release on this app. The setup list is ticked from what ran, "When a run
  is refused" is from that day's one refusal, and the listing section is new and had not met Play
  when written. Confidence 0.7 for the build loop, 0.5 for the listing.
-->
