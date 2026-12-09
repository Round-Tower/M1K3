#!/bin/zsh
# M1K3 for Android on Google Play: the one-time setup, and the signed bundle for a hand upload.
# Kev's to run (keys, sign-ins, cloud, gates). Each step is safe to run again: what exists is kept.
#
#   tools/play/setup.zsh key                 the upload key: ~/.android/m1k3-upload.jks, its password in the Keychain
#   tools/play/setup.zsh cloud [project]     the identity Play will know, and who may become it (needs `gcloud auth login`)
#   tools/play/setup.zsh github [project]    the play-internal environment, its key and variables, the android-* tag rule
#   tools/play/setup.zsh bundle <build>      a signed store bundle of this tree, for the first upload by hand
#
# No step prints a password. The runbook with the Play Console half is app/docs/PLAY.md.
#
# Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.4, Prior: none (new file).
#   `bundle` ran here with a scratch key (the build, jarsigner, play.py check). `key`, `cloud` and
#   `github` have NOT run: they are written from gcloud's and GitHub's references and from
#   mariachi-rumble's tools/deploy_server.sh, which made the same kind of pool. Read each before running it.
set -euo pipefail

REPO="Round-Tower/m1k3"
ENVIRONMENT="play-internal"
KEYSTORE="${M1K3_PLAY_KEYSTORE:-$HOME/.android/m1k3-upload.jks}"
KEYCHAIN_ACCOUNT="M1K3_PLAY_UPLOAD_KEY_PASSWORD"
ALIAS="upload"
SERVICE_ACCOUNT="m1k3-play"
POOL="github-play"
PROVIDER="github-tags"
ROOT="${0:A:h:h:h}"
SELF="$0" # inside a function, zsh's $0 is the function's name

say() { print -r -- "$@"; }
die() { print -r -u2 -- "error: $*"; exit 1; }

# The upload key's password: from the environment when given (a scratch key), else the Keychain.
storepass() {
  if [[ -n "${M1K3_PLAY_STOREPASS:-}" ]]; then
    print -rn -- "$M1K3_PLAY_STOREPASS"
  else
    security find-generic-password -s claude-env -a "$KEYCHAIN_ACCOUNT" -w | tr -d '\n'
  fi
}

step_key() {
  if [[ -e "$KEYSTORE" ]]; then
    say "kept: $KEYSTORE already exists"
  else
    mkdir -p "${KEYSTORE:h}"
    # Letters and digits only, so the line handed to `security -i` below needs no quoting.
    local made
    made="$(openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | cut -c1-40)"
    M1K3_PLAY_STOREPASS="$made" keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -alias "$ALIAS" \
      -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=M1K3 upload, O=Round Tower Software Ltd, C=IE" \
      -storepass:env M1K3_PLAY_STOREPASS
    chmod 600 "$KEYSTORE"
    # Over stdin, so the password is never in an argument list or on screen.
    print -r -- "add-generic-password -U -s claude-env -a $KEYCHAIN_ACCOUNT -w \"$made\"" | security -i
    say "made: $KEYSTORE (password in the Keychain: claude-env / $KEYCHAIN_ACCOUNT)"
    say "Now put a second copy of BOTH somewhere that is not this Mac (1Password)."
  fi
  say "The upload certificate (public; Play shows the same under App integrity once the first bundle is in):"
  M1K3_PLAY_STOREPASS="$(storepass)" keytool -list -v -keystore "$KEYSTORE" -alias "$ALIAS" \
    -storepass:env M1K3_PLAY_STOREPASS | grep -E 'SHA256:|Owner:'
}

project_number() { gcloud projects describe "$1" --format 'value(projectNumber)'; }

step_cloud() {
  local project="${1:-round-tower-m1k3}"
  local account="$SERVICE_ACCOUNT@$project.iam.gserviceaccount.com"
  gcloud projects describe "$project" > /dev/null 2>&1 || gcloud projects create "$project" --name "M1K3"
  gcloud services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com \
    sts.googleapis.com --project "$project"
  gcloud iam service-accounts describe "$account" --project "$project" > /dev/null 2>&1 \
    || gcloud iam service-accounts create "$SERVICE_ACCOUNT" --project "$project" --display-name "M1K3: Play testing tracks"
  gcloud iam workload-identity-pools describe "$POOL" --location global --project "$project" > /dev/null 2>&1 \
    || gcloud iam workload-identity-pools create "$POOL" --location global --project "$project" --display-name "GitHub: Play"
  # Only a job of THIS repo, on an android-* tag, in the play-internal environment, gets a token.
  gcloud iam workload-identity-pools providers describe "$PROVIDER" --location global --workload-identity-pool "$POOL" \
    --project "$project" > /dev/null 2>&1 \
    || gcloud iam workload-identity-pools providers create-oidc "$PROVIDER" --location global \
         --workload-identity-pool "$POOL" --project "$project" \
         --issuer-uri "https://token.actions.githubusercontent.com" \
         --attribute-mapping "google.subject=assertion.sub,attribute.repository=assertion.repository,attribute.ref=assertion.ref" \
         --attribute-condition "assertion.repository == '$REPO' && assertion.ref.startsWith('refs/tags/android-') && assertion.environment == '$ENVIRONMENT'"
  local number
  number="$(project_number "$project")"
  gcloud iam service-accounts add-iam-policy-binding "$account" --project "$project" \
    --role roles/iam.workloadIdentityUser \
    --member "principalSet://iam.googleapis.com/projects/$number/locations/global/workloadIdentityPools/$POOL/attribute.repository/$REPO" > /dev/null
  say "done. Invite this address in the Play Console (Users and permissions), M1K3 ONLY,"
  say "with 'Release apps to testing tracks' and never production:"
  say "  $account"
}

step_github() {
  local project="${1:-round-tower-m1k3}"
  local number
  number="$(project_number "$project")"
  [[ -e "$KEYSTORE" ]] || die "no upload key yet: run '$SELF key' first"

  # The environment takes android-* tags and nothing else; no reviewer, so a tag is the whole go-ahead.
  print -r -- '{"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true}}' \
    | gh api -X PUT "repos/$REPO/environments/$ENVIRONMENT" --input - > /dev/null
  gh api "repos/$REPO/environments/$ENVIRONMENT/deployment-branch-policies" --jq '.branch_policies[].name' \
    | grep -qx 'android-\*' \
    || gh api -X POST "repos/$REPO/environments/$ENVIRONMENT/deployment-branch-policies" \
         -f name='android-*' -f type=tag > /dev/null

  # Both over stdin: neither value is ever an argument or on screen.
  base64 < "$KEYSTORE" | tr -d '\n' | gh secret set PLAY_UPLOAD_KEYSTORE_B64 --env "$ENVIRONMENT" -R "$REPO"
  storepass | gh secret set PLAY_UPLOAD_KEYSTORE_PASSWORD --env "$ENVIRONMENT" -R "$REPO"
  gh variable set PLAY_WIF_PROVIDER --env "$ENVIRONMENT" -R "$REPO" \
    --body "projects/$number/locations/global/workloadIdentityPools/$POOL/providers/$PROVIDER"
  gh variable set PLAY_SERVICE_ACCOUNT --env "$ENVIRONMENT" -R "$REPO" \
    --body "$SERVICE_ACCOUNT@$project.iam.gserviceaccount.com"

  # Only an admin may make, move or delete an android-* tag: a tag here is a build on a tester's phone.
  if gh api "repos/$REPO/rulesets" --jq '.[].name' | grep -qx 'android tags'; then
    say "kept: the 'android tags' ruleset already exists"
  else
    print -r -- '{"name":"android tags","target":"tag","enforcement":"active",
      "conditions":{"ref_name":{"include":["refs/tags/android-*"],"exclude":[]}},
      "rules":[{"type":"creation"},{"type":"update"},{"type":"deletion"}],
      "bypass_actors":[{"actor_id":5,"actor_type":"RepositoryRole","bypass_mode":"always"}]}' \
      | gh api -X POST "repos/$REPO/rulesets" --input - > /dev/null
  fi
  say "done: environment $ENVIRONMENT (android-* tags), its two secrets and two variables, the tag ruleset."
}

step_bundle() {
  local build="${1:-}"
  [[ "$build" == <1-999> ]] || die "usage: $SELF bundle <build 1 to 999>"
  [[ -e "$KEYSTORE" ]] || die "no upload key at $KEYSTORE: run '$SELF key' first"
  local out="$ROOT/app/composeApp/build/outputs/bundle/release"
  local log="$out/../bundle-$build.log"
  mkdir -p "$out"
  say "building (the log is $log) ..."
  # Not piped: a piped Gradle build's exit code is the pipe's.
  (cd "$ROOT/app" && ./gradlew :composeApp:bundleRelease -Pm1k3.abis=arm64-v8a "-Pm1k3.build=$build" --console=plain) \
    > "$log" 2>&1 || { tail -30 "$log"; die "the bundle did not build"; }
  grep -q "BUILD SUCCESSFUL" "$log" || die "no BUILD SUCCESSFUL in $log"
  local signed="$out/m1k3-build-$build.aab"
  M1K3_PLAY_STOREPASS="$(storepass)" jarsigner -keystore "$KEYSTORE" -storepass:env M1K3_PLAY_STOREPASS \
    -sigalg SHA256withRSA -digestalg SHA-256 -signedjar "$signed" "$out/composeApp-release.aab" "$ALIAS" > /dev/null
  jarsigner -verify "$signed" | grep -q "jar verified" || die "$signed does not verify"
  python3 "$ROOT/tools/play/play.py" check --aab "$signed"
  say "ready for the Play Console: $signed"
}

case "${1:-}" in
  key) step_key ;;
  cloud) step_cloud "${2:-}" ;;
  github) step_github "${2:-}" ;;
  bundle) step_bundle "${2:-}" ;;
  *) sed -n '2,10p' "$SELF"; exit 2 ;;
esac
