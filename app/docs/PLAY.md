# M1K3 for Android on Google Play

How a build gets from this repo to a tester's phone through Play's **internal testing** track,
with nobody at the Mac. Production is not in here: a store release is Kev's, by hand.

## Deliver a build (one command)

```bash
tools/play/ship.py build            # says what would go: the next build of this version, at HEAD. Nothing is done.
tools/play/ship.py build --yes      # tags, pushes, watches the run, and reads its LANDED line
```

That is the whole delivery. It works from any branch, with nobody at the Mac but a session to run it.
What it does, in order, stopping at the first thing that is not right:

1. **Checks.** Nothing uncommitted (a tag carries only what is committed) and no other Play run in flight.
2. **Tags HEAD** with the next build number for this tree's version, pushes the tag, and asks origin
   that it is really there at this commit.
3. **Watches the run** (about 15 minutes: tests, the store bundle, signing, the upload).
4. **Reads the run's last line**, not its colour, and exits by it:

| The last line | Exit | What it means |
|---|---|---|
| `LANDED completed` | 0 | testers get it from the Play Store (auto-update, or Play Store ▸ M1K3 ▸ Update) |
| `LANDED draft` | 2 | a draft reaches nobody. Owed: Play Console ▸ Testing ▸ Internal testing ▸ the draft ▸ Review and roll out |
| none, on a green run | 1 | UNVERIFIED: read the run before believing it |
| a failed run | 1 | it names the job and step, and the command that runs only that job again. The tag is spent: a fix in the tree goes out as the next number |
| "… IS on origin" | 3 | the tag is out but the tool lost sight of its run (GitHub slow, the network, a watch that came back early, Ctrl-C) |

**Exit 3 never means "try again".** The tag is on origin and its run delivers by itself. A second tag
for the same commit is a second delivery. Run `tools/play/ship.py last` until the run has its last line.

**What testers read as "What's new" is the tagged commit's subject line.** `ship.py build` shows it
before anything is done: if it would mean nothing to a tester, make the commit that says it first.

**Before a build that changes what a tester touches**, three things a tag cannot check:

- The version. `val m1k3Version` in `app/composeApp/build.gradle.kts` names it; builds of one version
  are numbered 1 to 999. Bump it when the change is a release's worth, not for every build.
- The Android unit gate runs in the tag's run, but nothing drives the app there. Try the change on the
  emulator (`m1k3_dev`) first, and write the phone check into `macos/docs/QA_2_0.md`.
- A build that changes what a screenshot shows wants the listing's pictures redone (below).

Other commands:

```bash
tools/play/ship.py build --dry-run --yes   # build and judge on GitHub: no key, no upload (it uses up a build number)
tools/play/ship.py last                    # the last few runs and the line each ended on
```

**While Kev is away (14 to 23 Dec 2026):** a build to the internal track is his standing yes
("you can push android branches when you like", 2026-12-10). Tag a branch commit, never merge to
master for it (a master merge ships the Mac's public nightly). Journal each delivery in
`~/.agent-context/desk/journal.md` with the `LANDED` line, and push one line. Production, the
Console's declarations and anything a store user sees stay his.

### By hand, if the tool cannot be used

```bash
tools/play/play.py next                      # prints the next tag, e.g. android-1.2.1-7
git tag -a android-1.2.1-7 -m "android-1.2.1-7" && git push origin android-1.2.1-7
gh run watch "$(gh run list --workflow android-play.yml --branch android-1.2.1-7 --limit 1 --json databaseId --jq '.[0].databaseId')"
```

The tag **is** the release (`.github/workflows/android-play.yml`). It may sit on a branch commit:
merging to master ships the Mac's public nightly, and an Android build must not need that.

| Tag | What happens |
|---|---|
| `android-<version>-<build>` | tests, the unsigned store bundle, then signed and sent to `internal` |
| `android-<version>-<build>-dryrun` | tests and the bundle only: no key, no upload, needs no setup |

The run's summary ends with `LANDED completed` or `LANDED draft`, read back from Play after the
commit (the table above). Since 2026-12-11 this app takes a completed release from the API.

One tag at a time: wait for a run's `LANDED` line before pushing the next tag (runs share one
queue, and GitHub drops a run that is still waiting when a third arrives).

`<version>` must be the tree's (`val m1k3Version` in `app/composeApp/build.gradle.kts`). The version
code is derived (`/VERSIONING.md`): version × 1000 + build, so `android-1.2.1-7` is `10201007`.
A dry run uses up its build number too.

## The listing: words, icon, pictures

What the Play Store shows for M1K3 lives in `app/store/play/` and goes up by one command too.

```bash
tools/play/ship.py listing --dry-run --yes   # Play judges the words and pictures; nothing changes
tools/play/ship.py listing --yes             # the same, then the commit: Play holds them
```

It refuses to start unless `tools/play/listing.py --check` passes, and it ends on `VALIDATED`,
`COMMITTED`, or "Play already holds these words and pictures" (nothing differed). `COMMITTED, and NOT
sent for review` exits 2: Play holds it, and a "Send for review" tap in the Console is owed. The listing on
Play since 2026-12-11 is the one in this folder (`android-listing-3`).

To change it:

```bash
$EDITOR app/store/play/listing/en-US.md                                # the words
tools/play/listing_art.py icon && tools/play/listing_art.py feature    # redraw the icon and the feature graphic
tools/play/listing_art.py shots --captures app/store/play/raw          # raw/*.png + raw/captions.tsv → the phone screenshots
tools/play/listing.py --check                                          # Play's limits and sizes, no network
git add app/store/play && git commit                                   # a tag sends only what is committed
```

**New screenshots** are captures of the STORE build, never a debug one (a debug build shows
developer rows a tester never sees):

```bash
cd app && ./gradlew :composeApp:assembleRelease -Pm1k3.abis=arm64-v8a --console=plain \
  -Pandroid.injected.signing.store.file=$HOME/.android/debug.keystore -Pandroid.injected.signing.store.password=android \
  -Pandroid.injected.signing.key.alias=androiddebugkey -Pandroid.injected.signing.key.password=android
adb -s emulator-5554 install -r composeApp/build/outputs/apk/release/composeApp-release.apk   # the emulator, by serial: never a phone
adb -s emulator-5554 shell settings put global sysui_demo_allowed 1                             # then demo mode for a 9:41 status bar
adb -s emulator-5554 exec-out screencap -p > store/play/raw/<name>.png
```

Add the capture's line to `raw/captions.tsv` (`<file>`, `<name>`, `<caption>`, tab-separated; a `|`
starts the caption's second line; a caption too wide for the picture is refused, not clipped).
Kev, 2026-12-11, of the first set: "should be the fox as the hero avatar though - but these are just
placeholders". So the next set shows the Phosphor Fox as the face.

| Tag | What happens |
|---|---|
| `android-listing-<n>-dryrun` | the check, then Play judges the words and pictures in an edit that is thrown away |
| `android-listing-<n>` | the same, then the commit: Play holds them |

- **Git ignores `*.png` by default** (the root `.gitignore`), and a folder named `captures` under
  `app/`. The listing's pictures are un-ignored by one line there; a picture that is not in git is
  not sent, and the run stays green. A test asks git that they are held.
- **Words:** `listing/en-US.md` (`## title` 30 characters, `## short` 80, `## full` 4,000).
  `listing/LANGUAGES` names the languages; a new one needs its file and its line.
- **Pictures:** `pictures/icon.png` (512×512), `pictures/feature_graphic.png` (1024×500),
  `pictures/phone/<language>/` (2 to 8). A screenshot is a real capture of the store build under one
  line of caption: a phone's own screen is taller than Play allows (the long side at most twice the
  short), so a capture never goes up as it is.
- **Only what differs is sent.** A second run of the same content sends nothing, and each set of
  pictures is read back from Play inside the edit before it is committed.
- **A listing that fails its check stops build tags too:** the tool's tests run first on every tag,
  and one of them is the check of what `app/store/play/` holds. Keep the folder whole on any commit
  that may be tagged.
- **Every claim in the words is checked against the code, not the README.** Three that are easy to
  get wrong: web search is ON by default; every download waits for a yes (the model for
  searching notes, about 334 MB, fetched itself at first launch until 2026-12-11); and on phones with Gemini Nano, Google's library sends Google anonymous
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
  uploaded by hand has no tag. Use the next number up. (Build 2 was the only hand upload; tags
  run from 3.)
- **`ship.py` lost sight of the run (exit 3):** the tag is out. GitHub can be minutes late starting
  a run, and it has dropped a tag's push event here before. Keep asking `tools/play/ship.py last`.
  Only when the tag has had no run for a good half hour AND nothing is queued is it a dropped
  event: then cut the next tag.
- **`git push` prints "Cannot create ref due to creations being restricted" and the tag exists
  anyway** (2026-12-11, an admin's push). `ship.py` asks origin instead of believing the message;
  by hand, `git ls-remote origin 'refs/tags/<tag>^{}'` is the answer.
- **`ship.py` says another run is still going:** wait for it. Runs share one queue, and GitHub
  cancels a run that is waiting when a third arrives.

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
Review: Kev + claude-fable-5.2, 2026-12-11 (the evening; Kev: "ensure we document the deliver process
  and build the correct tooling to support easy / seemless deployments") — delivery is one command
  now, `tools/play/ship.py`, and this file opens with it. The listing has met Play
  (`android-listing-3` committed; a later run read it back and sent nothing). The "while Kev is
  away" paragraph is my reading of his 12-10 words and the desk skill's levels, written here so a
  cold session has it; if the desk skill and this disagree, the desk skill wins. Confidence 0.75.
-->
