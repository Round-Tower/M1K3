#!/usr/bin/env -S uv run --quiet --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt>=2.8", "cryptography>=42", "requests>=2.31"]
# ///
"""Replace the iPhone and iPad screenshots of one iOS version, and nothing else.

  ./screenshots.py --version 2.0                      # dry run: what is live, what would go up
  ./screenshots.py --version 2.0 --confirm            # Kev's, via `!`
  ./screenshots.py --version 2.0 --only ios --confirm

Why not `fastlane ios screenshots`: with overwrite_screenshots, deliver deletes EVERY screenshot set of a
locale it uploads to (upload_screenshots.rb, delete_screenshots), and it does not know the iPhone Duo's
sizes. It would take the Duo set down with the iPhone's and never put it back.

Reads marketing/app-store/out/<ios|ipad>/<locale>/*.png in name order, and only a finished, approved set:
every frame in the render's manifest, every plate at the look last approved by eye (verify.py --approve),
no alpha, and never fewer shots than are live unless --allow-fewer says so. A set holds ten at most, so the old
shots go first; the previous version keeps its own copies. A set that already holds exactly these files, in
this order, is left alone, so a run that stopped half way is finished by running it again.

Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.7 (unit-pinned against a fake store; run read-only
against the live record, where it refused a missing 2.0 and a released 1.6.2; an upload has not been run). Prior: Unknown (new file; the reserve, PUT and commit
steps are marketing/app-store/tools/asc_upload.py's, 2026-09-09).
Review: Kev + claude-opus-5.6, 2026-12-28 — `replace` takes the set's parent, so cpp.py uploads through it; a
version's own path is unchanged. Confidence unchanged.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import struct
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from asc import APP_ID, call, paginate
from creative import parts, put_part

REPO = Path(__file__).resolve().parents[3]
OUT = REPO / "marketing/app-store/out"
LOCK = REPO / "marketing/app-store/plates.lock.json"
# target folder → (ASC display type, the pixel size it takes). The 6.9" iPhone frames (1320×2868) go in
# APP_IPHONE_67: the API has no 6.9" type, and App Store Connect shows that set as the 6.9" one.
SETS = {"ios": ("APP_IPHONE_67", (1320, 2868)), "ipad": ("APP_IPAD_PRO_3GEN_129", (2064, 2752))}
EDITABLE = {"PREPARE_FOR_SUBMISSION", "DEVELOPER_REJECTED", "REJECTED", "METADATA_REJECTED"}
MAX_PER_SET = 10
POLLS, POLL_SECONDS = 60, 5


@dataclass(frozen=True)
class Shot:
    path: Path
    md5: str
    size: int


def png_size(path: Path) -> tuple[int, int]:
    head = path.read_bytes()[:26]
    if head[:8] != b"\x89PNG\r\n\x1a\n" or len(head) < 26:
        raise SystemExit(f"{path}: not a PNG")
    if head[25] != 2:            # IHDR colour type: 2 is RGB; Apple rejects alpha, and only after the upload
        raise SystemExit(f"{path}: not plain RGB (alpha or a palette): render the set again")
    return struct.unpack(">II", head[16:24])


def unfinished(folder: Path, stems: list[str]) -> str | None:
    """Why this folder is not a finished, approved render, or None. render.js writes the manifest last, so a
    render that died, or one run for a single frame, does not match its PNGs."""
    path = folder / ".plates.json"
    if not path.exists():
        return "the render did not finish (no .plates.json)"
    manifest = json.loads(path.read_text())
    if sorted(manifest) != sorted(stems):
        return f"the render's manifest lists {len(manifest)} frames, the folder has {len(stems)}"
    lock = json.loads(LOCK.read_text())
    stale = sorted({plate for plates in manifest.values() for plate, h in plates.items() if lock.get(plate) != h["look"]})
    return f"not approved by eye yet (verify.py --approve): {', '.join(stale)}" if stale else None


def shots(folder: Path, size: tuple[int, int]) -> list[Shot]:
    """The rendered set, in store order. Refuses a missing, oversized or wrong-sized set before anything is deleted."""
    files = sorted(folder.glob("*.png"))
    if not files:
        raise SystemExit(f"no PNGs in {folder}: render the set first (marketing/app-store, npm run ios / ipad)")
    if len(files) > MAX_PER_SET:
        raise SystemExit(f"{folder}: {len(files)} screenshots, Apple takes {MAX_PER_SET}")
    if why := unfinished(folder, [f.stem for f in files]):
        raise SystemExit(f"{folder}: {why}")
    for f in files:
        if png_size(f) != size:
            raise SystemExit(f"{f}: {png_size(f)}, expected {size}")
    return [Shot(f, hashlib.md5(f.read_bytes()).hexdigest(), f.stat().st_size) for f in files]


def same_files(live: list[dict[str, Any]], local: list[Shot]) -> bool:
    """The live set is exactly these files, in this order, whatever stage Apple is at with them."""
    return [s["attributes"].get("sourceFileChecksum") for s in live] == [s.md5 for s in local]


def states(live: list[dict[str, Any]]) -> list[str]:
    return [(s["attributes"].get("assetDeliveryState") or {}).get("state") or "UNKNOWN" for s in live]


def failures(live: list[dict[str, Any]]) -> list[str]:
    return [f"{s['attributes'].get('fileName')}: {(s['attributes']['assetDeliveryState'].get('errors')) or 'no reason given'}"
            for s, state in zip(live, states(live)) if state == "FAILED"]


def ok(resp: dict[str, Any], what: str) -> dict[str, Any]:
    if "_error" in resp:
        raise SystemExit(f"{what}: {resp['_error']} {resp['_body']}")
    return resp


def editable_version(app: str, version: str) -> str:
    found = [v for v in paginate(f"/v1/apps/{app}/appStoreVersions?filter[platform]=IOS&limit=50")
             if v["attributes"]["versionString"] == version]
    if not found:
        raise SystemExit(f"no iOS version {version} on App Store Connect: create it there first")
    state = found[0]["attributes"].get("appVersionState") or found[0]["attributes"].get("appStoreState")
    if state not in EDITABLE:
        raise SystemExit(f"iOS {version} is {state}: screenshots only go on an editable version")
    return found[0]["id"]


def live_shots(set_id: str) -> list[dict[str, Any]]:
    return list(paginate(f"/v1/appScreenshotSets/{set_id}/appScreenshots?limit=50"))


def replace(loc_id: str, display: str, screenshot_set: dict[str, Any] | None, local: list[Shot],
            parent: str = "appStoreVersionLocalization") -> None:
    """`parent` is what the set hangs off: a version's localization, or a custom product page's (cpp.py)."""
    if screenshot_set is None:
        screenshot_set = ok(call("POST", "/v1/appScreenshotSets", json={"data": {
            "type": "appScreenshotSets", "attributes": {"screenshotDisplayType": display}, "relationships": {
                parent: {"data": {"type": f"{parent}s", "id": loc_id}}}}}),
            f"create {display}")["data"]
    set_id = screenshot_set["id"]
    for old in live_shots(set_id):
        ok(call("DELETE", f"/v1/appScreenshots/{old['id']}"), f"delete {old['attributes'].get('fileName')}")
    ids = []
    for shot in local:
        made = ok(call("POST", "/v1/appScreenshots", json={"data": {
            "type": "appScreenshots", "attributes": {"fileName": shot.path.name, "fileSize": shot.size},
            "relationships": {"appScreenshotSet": {"data": {"type": "appScreenshotSets", "id": set_id}}}}}),
            f"reserve {shot.path.name}")["data"]
        for op, chunk in parts(shot.path.read_bytes(), made["attributes"]["uploadOperations"]):
            put_part(op, chunk)
        ok(call("PATCH", f"/v1/appScreenshots/{made['id']}", json={"data": {
            "type": "appScreenshots", "id": made["id"],
            "attributes": {"uploaded": True, "sourceFileChecksum": shot.md5}}}), f"commit {shot.path.name}")
        ids.append(made["id"])
        print(f"    uploaded {shot.path.name}")
    ok(call("PATCH", f"/v1/appScreenshotSets/{set_id}/relationships/appScreenshots",
            json={"data": [{"type": "appScreenshots", "id": i} for i in ids]}), "order the set")
    settle(display, set_id, local)


def settle(display: str, set_id: str, local: list[Shot]) -> None:
    """Wait for Apple to process a set that already holds these files. Only reads."""
    seen = "never read back"
    for _ in range(POLLS):
        try:
            live = live_shots(set_id)
        except RuntimeError as exc:      # asc.paginate on an error page: the upload stands, so keep reading
            seen = str(exc)[:120]
        else:
            if bad := failures(live):
                raise SystemExit(f"{display}: Apple refused {'; '.join(bad)}")
            if same_files(live, local) and set(states(live)) == {"COMPLETE"}:
                print(f"    ✓ read back: {len(local)} in order, processed")
                return
            seen = f"{states(live).count('COMPLETE')} of {len(local)} processed"
        time.sleep(POLL_SECONDS)
    raise SystemExit(f"{display}: UNVERIFIED ({seen}). Run the same command again: it only waits, it uploads nothing twice")


def run(version: str, locale: str, targets: list[str], confirm: bool, allow_fewer: bool = False) -> int:
    local = {t: shots(OUT / t / locale, SETS[t][1]) for t in targets}      # every local check before any API write
    version_id = editable_version(APP_ID, version)
    loc = next((x for x in paginate(f"/v1/appStoreVersions/{version_id}/appStoreVersionLocalizations?limit=50")
                if x["attributes"]["locale"] == locale), None)
    if not loc:
        raise SystemExit(f"iOS {version} has no {locale} localization")
    sets = {s["attributes"]["screenshotDisplayType"]: s
            for s in paginate(f"/v1/appStoreVersionLocalizations/{loc['id']}/appScreenshotSets?limit=50")}
    kept = sorted(set(sets) - {SETS[t][0] for t in targets})
    print(f"iOS {version} · {locale} · left alone: {', '.join(kept) or 'nothing else there'}")
    held = {t: live_shots(sets[SETS[t][0]]["id"]) if SETS[t][0] in sets else [] for t in targets}
    for t in targets:                    # both sets, before either is touched
        if len(local[t]) < len(held[t]) and not allow_fewer:
            raise SystemExit(f"{SETS[t][0]}: {len(held[t])} live, only {len(local[t])} to put up. --allow-fewer if that is meant")
    for t in targets:
        display, live = SETS[t][0], held[t]
        if same_files(live, local[t]) and not failures(live):
            print(f"  {display}: already these {len(live)}, nothing to upload")
            if confirm:
                settle(display, sets[display]["id"], local[t])
            continue
        print(f"  {display}: {len(live)} live → {len(local[t])}: {', '.join(s.path.stem for s in local[t])}")
        if confirm:
            replace(loc["id"], display, sets.get(display), local[t])
    if not confirm:
        print("dry run: nothing changed (--confirm to replace)")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--version", required=True, help="the editable iOS version, e.g. 2.0")
    parser.add_argument("--locale", default="en-US")
    parser.add_argument("--only", choices=sorted(SETS), help="just the iPhone (ios) or iPad set")
    parser.add_argument("--allow-fewer", action="store_true", help="replace a set with a smaller one")
    parser.add_argument("--confirm", action="store_true")
    args = parser.parse_args()
    return run(args.version, args.locale, [args.only] if args.only else list(SETS), args.confirm, args.allow_fewer)


if __name__ == "__main__":
    sys.exit(main())
