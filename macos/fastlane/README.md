# M1K3 macOS — distribution automation

Three tools, each doing only what it's best at (the prior knowledge-server's proven split):

| Job | Tool | Where |
|---|---|---|
| Build / sign / **notarize** (direct DMG + App Store .pkg) | **bash** | `../tools/release/release-macos.sh`, `release-mas.sh` |
| **Test + TestFlight + App Store binary** | **Xcode Cloud** | `../ci_scripts/` + a workflow in App Store Connect |
| **ASO: metadata + screenshots + TestFlight notes** | **Fastlane** (metadata-only) | this folder |
| PR tests | GitHub Actions | `../../.github/workflows/` (already there) |

## Fastlane (metadata-only)

```bash
cd macos
bundle install                      # after a Gemfile.lock change; gems go to ~/.gem/m1k3-bundle (macos/.bundle/config)
bundle exec fastlane mac metadata       # push name/subtitle/keywords/description
bundle exec fastlane ios metadata       # the same for iPhone + iPad (metadata_ios/)
bundle exec fastlane mac screenshots    # push screenshots_mac/
bundle exec fastlane mac deliver_all    # both
bundle exec fastlane mac beta_metadata  # update TestFlight "What to Test"
bundle exec fastlane mac previews       # Mac App Preview: previews_mac/en-US/*.mov (1920×1080)
bundle exec fastlane ios previews       # iPhone 6.9" App Preview: previews_ios/en-US/*.mov (886×1920)
#   …previews dry_run:true             # check the files + show the target version (read-only), upload nothing
```

The bundle lives in `~/.gem/m1k3-bundle`, not Homebrew's gem home: there, installing rdoc writes through
`plugins/rdoc_plugin.rb`, a symlink into the read-only Ruby Cellar, and `bundle install` dies with EACCES
(2026-12-03, the 1.6.1 What's New deliver). One shared folder serves every worktree.

Run fastlane with Homebrew's Ruby first on the PATH: `PATH="/opt/homebrew/opt/ruby/bin:$PATH" bundle exec fastlane …`.
Without it a post-step falls back to the system Ruby 2.6 and crashes after the upload has already gone through, so
the run looks failed when it wasn't: read the fields back before re-running (2026-12-11, the 1.6.2 deliver).
`DELIVER_APP_VERSION=X.Y.Z` in front of a metadata lane creates that version in App Store Connect if it isn't there yet.

App Previews: the videos are gitignored binaries — render + encode them in
`marketing/motion` (`PREVIEW-CAPTURE.md`, `tools/encode_preview.py`) and copy
them into `previews_mac/en-US/` and `previews_ios/en-US/`. The lanes call
Spaceship directly: deliver's `app_previews_path` silently skips every Mac
preview (fastlane's resolution table has no DESKTOP entry). A re-run skips
anything already uploaded (checksum match).

ASO copy is version-controlled in `metadata_mac/<locale>/` — eight languages:
en-US, de-DE, es-ES, fr-FR, ja, ko, pt-BR, zh-Hans. **The keyword field
(`keywords.txt`) is the real ASO lever** — edit it freely; it's invisible to
users and re-uploadable any time (unlike the bundle ID, which is neither).

### Riffing on the copy

1. Edit any `.txt` under `metadata_mac/<locale>/` (one field per file).
2. `python3 tools/ci/check_store_metadata.py` — Apple counts **characters**, not
   bytes: name/subtitle 30, keywords 100, promo text 170, description 4000.
   CI runs the same check on every PR.
3. `bundle exec fastlane mac metadata` pushes every locale in one go. Promo text
   goes live without a new build; everything else rides the next version.

What each file sets, and where:

- **Shared across Mac, iPhone and Vision Pro (app info):** `name.txt`,
  `subtitle.txt` and `privacy_url.txt`. A subtitle that says "on Mac" therefore
  shows on the iPhone store as well.
- **Mac storefront only:** `description.txt`, `keywords.txt`,
  `promotional_text.txt`, `support_url.txt` and `marketing_url.txt`. The iOS and
  visionOS versions keep their own copies in App Store Connect, and the en-US
  promo text is written differently for each platform on purpose.

Auth: an App Store Connect API key when one is present — the fastlane JSON
format (`key_id`, `issuer_id`, `key`) at `APP_STORE_CONNECT_API_KEY_PATH`, or at
`~/.appstoreconnect/private_keys/asc_api_key.json`. Otherwise `apple_id`
(Appfile) → interactive session login with 2FA. `deliver`'s precheck skips
in-app purchases (`precheck_include_in_app_purchases: false`): precheck cannot
read IAPs under an API key and aborts the upload.

This README is hand-written. The Fastfile sets `FASTLANE_SKIP_DOCS` so a lane
run no longer overwrites it with fastlane's generated lane list (which it did,
2026-09-12).

## Xcode Cloud

The `ci_scripts/` sit next to `M1K3.xcodeproj` so Xcode Cloud finds them.
`ci_post_clone.sh` runs **`xcodegen generate` first** — M1K3's pbxproj is
gitignored, so without it Xcode Cloud has no project to build (the one real
difference from the prior knowledge-server, which commits its pbxproj).

To turn it on: App Store Connect → your app → **Xcode Cloud** → create a workflow,
point it at this repo, scheme **M1K3**. Suggested:
- **Test** workflow on pull requests (runs the M1K3 suite).
- **Beta** workflow on `master`/tags → Archive → **TestFlight** (distributed natively).

Direct notarized DMGs are *not* an Xcode Cloud thing — those stay in
`tools/release/release-macos.sh` (run locally or from GitHub Actions on a tag).
