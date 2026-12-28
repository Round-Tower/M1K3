#!/bin/zsh
# The answer plate on a real iPhone, for the one thing a simulator can't show: Airplane Mode.
#
#   tools/screengrab/capture-phone.sh <device-udid> <out-dir> <question> [question ...]
#
#   BRAIN=mini   the brain that answers (default lil: its weights must be on the phone already)
#   TEXT=XXXL    the text size, a UIContentSizeCategory suffix (default XL)
#
# By hand first: a Debug M1K3iOS build installed (`devicectl device install app`, which keeps the app's
# data), the phone on a cable and unlocked, Airplane Mode on and Wi-Fi off. The status bar is the phone's own.
#
# Every launch opens the harness's own empty store, so no chat or memory of the phone's owner is read,
# shown or written. Each shot is a REAL turn: repeat the question, and read every answer before one ships.
# The arguments are ScreengrabPlate.launchRecipe by hand; ScreengrabHarnessTests fails if one is missing.
#
# Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8, Prior: none (new file).
# Context: frame 01 of the 2.0 iPhone set, "Local AI that works offline."
set -uo pipefail

udid=${1:?device udid}; out=${2:?output folder}; shift 2
(( $# )) || { echo "ask at least one question"; exit 2; }
mkdir -p "$out"

# JSON for devicectl; the question goes in as an argument, so quotes in it are safe.
launch_env() {
  python3 -c 'import json, sys
print(json.dumps({"M1K3_SCREENGRAB": "1", "M1K3_SCREENGRAB_PLATE": "answer", "M1K3_SCREENGRAB_RUN": sys.argv[1],
                  "M1K3_SCREENGRAB_QUESTION": sys.argv[2], "OS_ACTIVITY_DT_MODE": "YES"}))' "$1" "$2"
}

failed=0; i=0
for question in "$@"; do
  i=$((i + 1)); log=$out/$i.log; : > "$log"
  xcrun devicectl device process launch --device "$udid" --terminate-existing --console \
    --environment-variables "$(launch_env "phone-$i-$(date +%s)" "$question")" app.m1k3 -- \
    -hasChosenBrain YES -selectedBrain ${BRAIN:-lil} -voiceMode.companion PhosphorFox \
    -companion.shadingStyle off -brainServe.enabled NO -notchHUD.enabled NO -chat.avatarDisplay background \
    -mcpServer.enabled NO -chatEgressAllowed NO -webSearchEnabled NO \
    -contextTools.battery NO -contextTools.calendar NO -contextTools.location NO -contextTools.locationPrecise NO \
    -spotlight.indexingEnabled NO -showGenerationStats NO -introduction.dismissed YES -chat.autoSpeak NO \
    -memoryAutoCapture NO -readingMode serif -avatar.seasonalLooks NO -ApplePersistenceIgnoreState YES \
    -UIPreferredContentSizeCategoryName UICTContentSizeCategory${TEXT:-XL} > "$log" 2>&1 &
  console=$!
  for _ in {1..45}; do
    grep -qE "plate: (answered|failed)" "$log" && break
    kill -0 $console 2>/dev/null || break
    sleep 2
  done
  if ! grep -q "plate: answered" "$log"; then
    echo "✗ $i: no answer, no frame taken ($log)"; failed=1
  elif sleep 3; xcrun devicectl device capture screenshot --device "$udid" --timeout 20 \
      --destination "$out/$i.png" >/dev/null 2>&1; then
    echo "✓ $i"
  else
    echo "✗ $i: answered, but the screenshot failed (is the phone unlocked?)"; failed=1
  fi
  kill $console 2>/dev/null; wait $console 2>/dev/null
done
exit $failed
