#!/bin/zsh
# iPhone and iPad store plates off a simulator, one launch per plate, no XCUITest.
#
#   tools/screengrab/capture-sim.sh <simulator-udid> <M1K3.app> <out-dir> <plate> [plate ...]
#
# The brain is Mini (a simulator has no MLX; Mini is the Mac's own Apple Intelligence), except on
# home-answer, where a Mac answers. Every plate that asks a question is a REAL turn: read the frame
# before it goes anywhere.
#
#   QUESTION="..."   another question for the plate (auditions; the persona's own otherwise)
#   DOCUMENT=a.pdf   the PDF the ask-pdf plate imports (copied into the app's container first)
#   LINK=m1k3-pair…  the home-answer plate's pairing link; the serving Mac is launched with the same one
#   TEXT=XXL         the text size, a UIContentSizeCategory suffix (default L, what a new phone has)
#   WEB=NO           web search off (the shipped default is on)
#   SIGNAL=NO        no Wi-Fi or mobile icons, for a frame about working offline. Cosmetic, like the 9:41: a
#                    simulator has no Airplane Mode, so pair it with WEB=NO and a brain on the device
#   BURST=12         that many shots, one a second, named <plate>-01.png… (for a line being spoken)
#   LOCALE=<code> | RTL=1 | PSEUDO=1   localised passes (l10n-args.zsh)
#
# simctl keeps the app's container across an install, so a file placed for a plate is still there at
# launch; the XCUITest lane (capture.sh) gets a new one each time. The arguments below are
# ScreengrabPlate.launchRecipe by hand; ScreengrabHarnessTests fails if one is missing.
#
# Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8, Prior: none (new file).
# Context: the 2.0 iPhone/iPad set, where every frame shows a real answer.
# Review: Kev + claude-opus-5-6, 2026-12-28 — `onboarding` launches with no brain chosen, so it shows the picker.
set -euo pipefail

source ${0:A:h}/l10n-args.zsh
udid=${1:?simulator udid}; app=${2:?path to a built M1K3.app}; out=${3:?output folder}; shift 3
(( $# )) || { echo "name at least one plate"; exit 2; }
[[ -d $app ]] || { echo "no app at $app"; exit 2; }
mkdir -p "$out"
# Without these the brain still answers, from nothing: refuse before a launch.
[[ " $* " != *" ask-pdf "* || -f ${DOCUMENT:-} ]] || { echo "ask-pdf needs DOCUMENT=<a PDF>"; exit 2; }
[[ " $* " != *" home-answer "* || -n ${LINK:-} ]] || { echo "home-answer needs LINK=<the serving Mac's link>"; exit 2; }

xcrun simctl boot "$udid" 2>/dev/null || true
xcrun simctl bootstatus "$udid" >/dev/null
xcrun simctl terminate "$udid" app.m1k3 2>/dev/null || true
xcrun simctl install "$udid" "$app"
container=$(xcrun simctl get_app_container "$udid" app.m1k3 data)
trap 'xcrun simctl terminate "$udid" app.m1k3 2>/dev/null || true; xcrun simctl status_bar "$udid" clear 2>/dev/null || true' EXIT
signal=(--wifiBars 3 --cellularBars 4)
[[ ${SIGNAL:-YES} == NO ]] && signal=(--dataNetwork hide --wifiMode failed --cellularMode notSupported)
xcrun simctl status_bar "$udid" clear 2>/dev/null || true
xcrun simctl status_bar "$udid" override --time "9:41" --batteryState discharging --batteryLevel 100 $signal 2>/dev/null || true

document=""
if [[ -n ${DOCUMENT:-} ]]; then
  mkdir -p "$container/tmp"
  document=$container/tmp/${DOCUMENT:t}
  cp "$DOCUMENT" "$document"
fi

typeset -A faces=(companion-gecko Gecko companion-inkfish Inkfish companion-colobus Colobus)
failed=0
for plate in "$@"; do
  started=$(date "+%Y-%m-%d %H:%M:%S")
  run="sim-$plate-$(date +%s)"        # an empty root per plate: one plate's keepings never reach the next
  xcrun simctl terminate "$udid" app.m1k3 2>/dev/null || true
  chosen=YES; [[ $plate == onboarding ]] && chosen=NO      # YES opens the chat, and the shot looks like a success
  SIMCTL_CHILD_M1K3_SCREENGRAB=1 SIMCTL_CHILD_M1K3_SCREENGRAB_PLATE=$plate SIMCTL_CHILD_M1K3_SCREENGRAB_RUN=$run \
  SIMCTL_CHILD_M1K3_SCREENGRAB_QUESTION=${QUESTION:-} SIMCTL_CHILD_M1K3_SCREENGRAB_DOCUMENT=$document \
  SIMCTL_CHILD_M1K3_SCREENGRAB_LINK=${LINK:-} \
    xcrun simctl launch "$udid" app.m1k3 \
      -hasChosenBrain $chosen -selectedBrain mini -voiceMode.companion ${faces[$plate]:-PhosphorFox} \
      -companion.shadingStyle off -brainServe.enabled NO -notchHUD.enabled NO -chat.avatarDisplay background \
      -mcpServer.enabled NO -chatEgressAllowed NO -webSearchEnabled ${WEB:-YES} \
      -contextTools.battery NO -contextTools.calendar NO -contextTools.location NO -contextTools.locationPrecise NO \
      -spotlight.indexingEnabled NO -showGenerationStats NO -introduction.dismissed YES -chat.autoSpeak NO \
      -memoryAutoCapture NO -readingMode serif -avatar.seasonalLooks NO -ApplePersistenceIgnoreState YES \
      -UIPreferredContentSizeCategoryName UICTContentSizeCategory${TEXT:-L} "${l10n_args[@]}" >/dev/null

  # A plate with a typed question logs one line when its turn ends, answered or failed; the others settle.
  case $plate in
    answer|web-answer|ask-pdf|ask-documents|home-answer)
      line=""
      for _ in {1..60}; do
        line=$(xcrun simctl spawn "$udid" log show --start "$started" --style compact \
          --predicate 'subsystem == "app.m1k3" AND category == "screengrab"' 2>/dev/null \
          | grep -E "plate: (answered|failed)" | tail -1 || true)
        [[ -n $line ]] && break
        sleep 3
      done
      if [[ $line != *"plate: answered"* ]]; then
        echo "✗ $plate: no answer (${line:-nothing logged in three minutes}), no frame taken"; failed=1; continue
      fi
      sleep 3 ;;
    memories|documents|brain-at-home|privacy-label|onboarding) sleep 25 ;;
    *) sleep 9 ;;
  esac
  if [[ -n ${BURST:-} ]]; then
    for i in {1..$BURST}; do
      xcrun simctl io "$udid" screenshot "$out/$plate-${(l:2::0:)i}.png" >/dev/null 2>&1
      sleep 1
    done
    echo "✓ $plate: $BURST shots"
  else
    xcrun simctl io "$udid" screenshot "$out/$plate.png" >/dev/null 2>&1
    echo "✓ $plate"
  fi
done
exit $failed
