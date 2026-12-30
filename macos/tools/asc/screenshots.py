#!/usr/bin/env -S uv run --quiet --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt>=2.8", "cryptography>=42", "requests>=2.31"]
# ///
"""Replace the 2.0 pictures of one version, in every language they were rendered in, and nothing else.

  ./screenshots.py --version 2.0.0                              # dry run: what is live, what would go up
  ./screenshots.py --version 2.0.0 --confirm                    # Kev's, via `!`
  ./screenshots.py --version 2.0.0 --only mac --locale ja       # both flags repeat

Why not `fastlane ios screenshots`: with overwrite_screenshots, deliver deletes EVERY screenshot set of a
locale it uploads to (upload_screenshots.rb, delete_screenshots), and it does not know the iPhone Duo's
sizes. It would take the Duo set down with the iPhone's and never put it back.

Reads marketing/app-store/out/<ios|ipad|mac|duo-outer>/<locale>/*.png in name order. Which locales have a 2.0 set,
and which frames each holds, come from strings.js itself (needs node), so an older render left in out/ is
refused. Only a finished, approved set goes up: every frame in the render's manifest, every plate at the
look last approved by eye (verify.py --approve), no alpha, and never fewer shots than are live unless
--allow-fewer says so. Every set asked for is checked, here and on App Store Connect, before the first
write. A set holds ten at most, so the old shots go first; the previous version keeps its own copies. A set
that already holds exactly these files, in this order, is left alone, so a run that stopped half way is
finished by running it again. The Duo set is the outer screen's (out/duo-outer, 1398x2034, one of the sizes
Apple lists for iPhone Duo); the inner screen's (out/duo) is not uploaded.

Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.7 (unit-pinned against a fake store; run read-only
against the live record, where it refused a missing 2.0 and a released 1.6.2; an upload has not been run). Prior: Unknown (new file; the reserve, PUT and commit
steps are marketing/app-store/tools/asc_upload.py's, 2026-09-09).
Review: Kev + claude-opus-5.6, 2026-12-28 — `replace` takes the set's parent, so cpp.py uploads through it; a
version's own path is unchanged. Confidence unchanged.
Review: Kev + claude-sonnet-5-6, 2026-12-30 — every 2.0 locale, the Mac's APP_DESKTOP (on the MAC_OS version) and
the Duo's APP_IPHONE_DUO. `--locale` now defaults to all of them, not en-US. SETS stays the iPhone and iPad
pair cpp.py walks; ALL_SETS is this script's. Confidence 0.7: pinned against the fake store and dry-run
against the live record; no upload has been run by this version.
Review: Kev + claude-sonnet-5-6, 2026-12-30 — `--only duo` reads out/duo-outer now. Confidence 0.65: Apple's size
table lists 1398x2034 for iPhone Duo, but App Store Connect has not been given one from here. `replace` deletes
before it uploads, so upload one locale first and read the result.
Review: Kev + claude-sonnet-5-6, 2026-12-30 — a flag given twice no longer replaces a set twice. Confidence 0.9.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import struct
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from asc import APP_ID, call, paginate
from creative import parts, put_part

REPO = Path(__file__).resolve().parents[3]
STORE = REPO / "marketing/app-store"
OUT = REPO / "marketing/app-store/out"
LOCK = REPO / "marketing/app-store/plates.lock.json"
# target folder → (ASC display type, the pixel size it takes). The 6.9" iPhone frames (1320×2868) go in
# APP_IPHONE_67: the API has no 6.9" type, and App Store Connect shows that set as the 6.9" one.
SETS = {"ios": ("APP_IPHONE_67", (1320, 2868)), "ipad": ("APP_IPAD_PRO_3GEN_129", (2064, 2752))}
# What this script replaces. SETS above is also cpp.py's (custom product pages are iPhone and iPad only).
ALL_SETS = {**SETS, "mac": ("APP_DESKTOP", (2880, 1800)), "duo": ("APP_IPHONE_DUO", (1398, 2034))}
FOLDER = {"duo": "duo-outer"}    # the render target behind a set, where it isn't the set's own name
PLATFORM = {"mac": "MAC_OS"}     # every other target hangs off the iOS version
ANSWER_SET_JS = """const { ANSWER_COPY } = require('./strings.js');
process.stdout.write(JSON.stringify(Object.fromEntries(Object.entries(ANSWER_COPY).map(([locale, sets]) =>
  [locale, Object.fromEntries(Object.entries(sets).map(([target, frames]) => [target, Object.keys(frames).sort()]))]))));"""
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


def answer_set() -> dict[str, dict[str, list[str]]]:
    """{locale: {target: frame ids}} of the 2.0 set, as the renderer reads it."""
    return json.loads(subprocess.check_output(["node", "-e", ANSWER_SET_JS], cwd=STORE))


def shots(folder: Path, size: tuple[int, int], frames: list[str] | None = None) -> list[Shot]:
    """The rendered set, in store order. Refuses a missing, oversized or wrong-sized set before anything is deleted."""
    files = sorted(folder.glob("*.png"))
    if not files:
        raise SystemExit(f"no PNGs in {folder}: render the set first (marketing/app-store, node render.js <target>)")
    if len(files) > MAX_PER_SET:
        raise SystemExit(f"{folder}: {len(files)} screenshots, Apple takes {MAX_PER_SET}")
    if frames is not None and [f.stem for f in files] != frames:
        raise SystemExit(f"{folder}: not the 2.0 set (an older render?): render it again")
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


def editable_version(app: str, version: str, platform: str = "IOS") -> str:
    found = [v for v in paginate(f"/v1/apps/{app}/appStoreVersions?filter[platform]={platform}&limit=50")
             if v["attributes"]["versionString"] == version]
    if not found:
        raise SystemExit(f"no {platform} version {version} on App Store Connect: create it there first")
    state = found[0]["attributes"].get("appVersionState") or found[0]["attributes"].get("appStoreState")
    if state not in EDITABLE:
        raise SystemExit(f"{platform} {version} is {state}: screenshots only go on an editable version")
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


def run(version: str, locales: list[str] | None, targets: list[str], confirm: bool, allow_fewer: bool = False) -> int:
    rendered = answer_set()
    # Once each: the plan reads every set before the first write, so a repeat would replace it twice (#1057).
    locales, targets = list(dict.fromkeys(locales or rendered)), list(dict.fromkeys(targets))
    if unknown := [x for x in locales if x not in rendered]:
        raise SystemExit(f"no 2.0 pictures for {', '.join(unknown)} (strings.js ANSWER_COPY)")
    wanted = [(t, loc) for loc in locales for t in targets]
    local = {(t, loc): shots(OUT / FOLDER.get(t, t) / loc, ALL_SETS[t][1], rendered[loc][FOLDER.get(t, t)])
             for t, loc in wanted}                                                       # every local check first

    loc_ids: dict[str, dict[str, str]] = {}
    for platform in dict.fromkeys(PLATFORM.get(t, "IOS") for t in targets):
        version_id = editable_version(APP_ID, version, platform)
        loc_ids[platform] = {x["attributes"]["locale"]: x["id"] for x in
                             paginate(f"/v1/appStoreVersions/{version_id}/appStoreVersionLocalizations?limit=50")}
        if missing := [x for x in locales if x not in loc_ids[platform]]:
            raise SystemExit(f"{platform} {version} has no {', '.join(missing)} localization")

    sets: dict[str, dict[str, Any]] = {}          # localization id → display type → set
    for platform, ids in loc_ids.items():
        for locale in locales:
            loc_id = ids[locale]
            sets[loc_id] = {s["attributes"]["screenshotDisplayType"]: s for s in
                            paginate(f"/v1/appStoreVersionLocalizations/{loc_id}/appScreenshotSets?limit=50")}
            kept = sorted(set(sets[loc_id]) - {ALL_SETS[t][0] for t in targets if PLATFORM.get(t, "IOS") == platform})
            print(f"{platform} {version} · {locale} · left alone: {', '.join(kept) or 'nothing else there'}")

    plan = []
    for t, locale in wanted:
        display, loc_id = ALL_SETS[t][0], loc_ids[PLATFORM.get(t, "IOS")][locale]
        live = live_shots(sets[loc_id][display]["id"]) if display in sets[loc_id] else []
        if len(local[t, locale]) < len(live) and not allow_fewer:          # all of them, before any is touched
            raise SystemExit(f"{locale} {display}: {len(live)} live, only {len(local[t, locale])} to put up. --allow-fewer if that is meant")
        plan.append((t, locale, display, loc_id, live))

    changed = 0
    for t, locale, display, loc_id, live in plan:
        mine = local[t, locale]
        if same_files(live, mine) and not failures(live):
            print(f"  {locale} {display}: already these {len(live)}, nothing to upload")
            if confirm:
                settle(display, sets[loc_id][display]["id"], mine)
            continue
        changed += 1
        print(f"  {locale} {display}: {len(live)} live → {len(mine)}: {', '.join(s.path.stem for s in mine)}")
        if confirm:
            replace(loc_id, display, sets[loc_id].get(display), mine)
    print(f"{changed} of {len(plan)} sets {'replaced' if confirm else 'would be replaced'}")
    if not confirm:
        print("dry run: nothing changed (--confirm to replace)")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--version", required=True, help="the editable version, e.g. 2.0.0")
    parser.add_argument("--locale", action="append", help="repeatable; every 2.0 locale without it")
    parser.add_argument("--only", action="append", choices=list(ALL_SETS), help="repeatable; all four sets without it")
    parser.add_argument("--allow-fewer", action="store_true", help="replace a set with a smaller one")
    parser.add_argument("--confirm", action="store_true")
    args = parser.parse_args()
    return run(args.version, args.locale, args.only or list(ALL_SETS), args.confirm, args.allow_fewer)


if __name__ == "__main__":
    sys.exit(main())
