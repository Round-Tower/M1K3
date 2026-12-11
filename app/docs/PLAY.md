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

Nothing below has been run yet (2026-12-09). Tick as it goes.

- [ ] **Play Console ▸ Create app**: M1K3, package decided by the first bundle (`app.m1k3`), free.
      Accept Play App Signing (Google holds the signing key; ours is the upload key).
- [ ] **The upload key**: `tools/play/setup.zsh key`. Then a second copy of the keystore and its
      password somewhere that is not this Mac.
- [ ] **The first bundle, by hand** (Play takes an app's first bundle only through the Console):
      `tools/play/setup.zsh bundle 1`, then Testing ▸ Internal testing ▸ Create new release ▸ upload
      the file it names ▸ **roll it out**. Add yourself under Testers and open the opt-in link on the
      Pixel. The Console may ask for declarations first (foreground services: microphone, media
      playback, data sync; the Data safety form): what it asks for on an internal track is not
      something this repo could check.
- [ ] **The identity Play knows**: `gcloud auth login`, then `tools/play/setup.zsh cloud`. It prints
      an address: Play Console ▸ Users and permissions ▸ Invite, **M1K3 only**, "Release apps to
      testing tracks", never production.
- [ ] **GitHub**: `tools/play/setup.zsh github` (the `play-internal` environment taking `android-*`
      tags only, the key and two variables in it, and a ruleset so only an admin makes such a tag).
- [ ] **Prove it before relying on it**: a `-dryrun` tag (the first Linux build of the native code),
      then a real tag, then the build installed from the Play Store on the Pixel and opened.
      If that run says `LANDED draft` after the hand roll-out above, hands-off delivery does not
      work yet and each build needs the roll-out tap.

## Where the keys are

| What | Where | If it is lost |
|---|---|---|
| Upload keystore | `~/.android/m1k3-upload.jks`; a copy in the `play-internal` environment's secrets | Play support resets the upload key |
| Its password | Keychain `claude-env` / `M1K3_PLAY_UPLOAD_KEY_PASSWORD`; the same environment | as above |
| Play's identity | service account `m1k3-play`, reachable only by Workload Identity from this repo, an `android-*` tag, the `play-internal` environment | make another and invite it |

The Play client the `deploy` job installs is hash-locked in `tools/play/requirements.txt`. To move
it: `uv pip compile --generate-hashes --python-version 3.12` over the two top-level pins
(`google-auth`, `requests`), and commit the result.

Branch code runs beside the upload key in the `deploy` job (the tool, and the workflow file as the
tag has it). What bounds that: only an admin can push an `android-*` tag; Gradle and every
third-party build step run in the keyless `build` job; the key can only upload, and only to this
app's testing tracks.

<!--
Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.5, Prior: none (new file).
  Context: Kev, 2026-12-09: "we need to get M1K3 onto the Play Console for internal testing, and
  deploying while I'm away". The shape follows mariachi-rumble's docs/RELEASING.md, which is live on
  Play; what differs is that no reviewer stands between a tag and the internal track. Nothing in
  "One-time setup" had run when this was written, and whether Play takes a completed release from
  the API after one hand roll-out is from community reports, not from Google or from a run of ours.
  Open: after the first real tag, write here which LANDED line it gave.
-->
