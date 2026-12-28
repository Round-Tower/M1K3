#!/usr/bin/env -S uv run --quiet --script
# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt>=2.8", "cryptography>=42", "requests>=2.31"]
# ///
"""Custom product pages for the app.m1k3 record (iPhone and iPad only; the Mac App Store has none).

  ./cpp.py check                               # the spec against Apple's limits; no network
  ./cpp.py status                              # the pages App Store Connect holds
  ./cpp.py create  <page…|--all> [--confirm]   # page, promo line, screenshots, per locale
  ./cpp.py keywords <page…|--all> [--confirm]  # the search words that bring someone to the page

Each page in fastlane/custom_product_pages.json is the approved 2.0 screenshot set with its own frames
first, a promo line and its own search words. A search for one of those words opens that page instead of
the default one, so no word belongs to two pages. The words can only be ones in the LIVE version's keyword
field, and the frames show what `needsVersion` does, so nothing is written before that version is live.

Without --confirm every write is a dry run. Every page is read and checked before any is written. A run that stopped half way is finished by running it again.
Neither command submits: a page goes to review from App Store Connect, by hand.

Signed: Kev + claude-opus-5.6, 2026-12-28, Confidence 0.65 (request shapes from Apple's docs, logic pinned
against a fake store, reads run live; no write has been run). Prior: Unknown (new file; the upload is
screenshots.py's).
Format: MurphySig v0.4 (https://murphysig.dev/spec)
"""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from asc import APP_ID, call, paginate
from screenshots import (
    EDITABLE,
    OUT,
    REPO,
    SETS,
    Shot,
    failures,
    live_shots,
    ok,
    replace,
    same_files,
    settle,
    shots,
)

SPEC = REPO / "macos/fastlane/custom_product_pages.json"
NAME_CAP, PROMO_CAP = 64, 170
LOCALIZATION = "appCustomProductPageLocalization"
LIVE = {"READY_FOR_SALE", "READY_FOR_DISTRIBUTION"}


def load(path: Path = SPEC) -> dict[str, Any]:
    return json.loads(path.read_text())


def problems(spec: dict[str, Any], frames: list[str] | None = None) -> list[str]:
    """What is wrong with the spec, as text. `frames` (the rendered set's names) is checked when given."""
    found = []
    pages = spec["pages"]
    for name, n in Counter(p["name"] for p in pages).items():
        if n > 1:
            found.append(f"{name}: {n} pages have the same name")
    for word, n in Counter(w.lower() for p in pages for w in p["keywords"]).items():
        if n > 1:
            found.append(f"'{word}' belongs to {n} pages: Apple can only open one of them")
    for p in pages:
        if len(p["name"]) > NAME_CAP:
            found.append(f"{p['name']}: name is {len(p['name'])}, over {NAME_CAP}")
        if len(p["promotionalText"]) > PROMO_CAP:
            found.append(f"{p['name']}: promo is {len(p['promotionalText'])}, over {PROMO_CAP}")
        if frames is not None and (gone := [f for f in p["lead"] if f not in frames]):
            found.append(f"{p['name']}: no such frame {', '.join(gone)}")
    return found


def ordered(local: list[Shot], lead: list[str]) -> list[Shot]:
    """The page's own frames first, then the rest of the set in store order."""
    by_name = {s.path.stem: s for s in local}
    return [by_name[n] for n in lead] + [s for s in local if s.path.stem not in lead]


def pick(spec: dict[str, Any], names: list[str]) -> list[dict[str, Any]]:
    by_name = {p["name"]: p for p in spec["pages"]}
    if unknown := [n for n in names if n not in by_name]:
        raise SystemExit(f"no page called {', '.join(unknown)} (have {', '.join(by_name)})")
    return [by_name[n] for n in names]


def as_tuple(version: str) -> tuple[int, ...]:
    parts = [int(x) for x in version.split(".")]
    while parts and parts[-1] == 0:      # 2.0 and 2.0.0 are one version
        parts.pop()
    return tuple(parts)


def is_live(needs: str) -> bool:
    return any(as_tuple(v["attributes"]["versionString"]) >= as_tuple(needs)
               for v in paginate(f"/v1/apps/{APP_ID}/appStoreVersions?filter[platform]=IOS&limit=50")
               if (v["attributes"].get("appVersionState") or v["attributes"].get("appStoreState")) in LIVE)


def current(versions: list[tuple[str, str]]) -> tuple[str, str] | None:
    """The version to work on: the editable one, else the one in review, else the approved one. ASC promises no
    order, and a replaced version is never it."""
    rank = [*sorted(EDITABLE), "READY_FOR_REVIEW", "WAITING_FOR_REVIEW", "IN_REVIEW", "ACCEPTED", "APPROVED"]
    usable = [v for v in versions if v[1] in rank]
    return min(usable, key=lambda v: rank.index(v[1])) if usable else None


def all_pages() -> dict[str, str]:
    return {p["attributes"]["name"]: p["id"] for p in paginate(f"/v1/apps/{APP_ID}/appCustomProductPages?limit=70")}


def find_page(name: str) -> tuple[str, str] | None:
    """The version of this page to work on and its state, or None when there is no such page."""
    page_id = all_pages().get(name)
    if page_id is None:
        return None
    found = current([(v["id"], v["attributes"]["state"])
                     for v in paginate(f"/v1/appCustomProductPages/{page_id}/appCustomProductPageVersions?limit=50")])
    if found is None:
        raise SystemExit(f"{name}: the page has no version to work on; look at it in App Store Connect")
    return found


def localizations(version_id: str) -> dict[str, dict[str, Any]]:
    return {x["attributes"]["locale"]: x
            for x in paginate(f"/v1/appCustomProductPageVersions/{version_id}/appCustomProductPageLocalizations?limit=50")}


def new_page(page: dict[str, Any], locales: list[str]) -> dict[str, Any]:
    """Apple makes a page, its first version and its localizations in one request, tied by ${…} names."""
    version = "${new-version}"
    ids = {loc: f"${{new-{loc}}}" for loc in locales}
    return {
        "data": {"type": "appCustomProductPages", "attributes": {"name": page["name"]}, "relationships": {
            "app": {"data": {"type": "apps", "id": APP_ID}},
            "appCustomProductPageVersions": {"data": [{"type": "appCustomProductPageVersions", "id": version}]}}},
        "included": [
            {"type": "appCustomProductPageVersions", "id": version, "relationships": {
                "appCustomProductPageLocalizations": {"data": [{"type": f"{LOCALIZATION}s", "id": i} for i in ids.values()]}}},
            *({"type": f"{LOCALIZATION}s", "id": i, "attributes": {"locale": loc, "promotionalText": page["promotionalText"]}}
              for loc, i in ids.items())]}


@dataclass
class Plan:
    """What one page still needs. Built from reads alone, so every page is known before any is written."""
    page: dict[str, Any]
    found: tuple[str, str] | None
    have: dict[str, dict[str, Any]]
    promo: list[str]                                            # locales whose promo line is missing or old
    upload: list[tuple[str, str, dict[str, Any] | None, list[Shot]]]       # locale, target, its set, the files
    wait: list[tuple[str, str, list[Shot]]]                     # display, set id, files: right files, not processed yet

    def locked(self) -> str | None:
        if self.found and (self.promo or self.upload) and self.found[1] not in EDITABLE:
            return (f"{self.page['name']} is {self.found[1]}: to change it, start a new version of the page in "
                    "App Store Connect")
        return None


def plan(page: dict[str, Any], locales: list[str], local: dict[tuple[str, str], list[Shot]]) -> Plan:
    found = find_page(page["name"])
    have = localizations(found[0]) if found else {}
    promo = [loc for loc in locales if loc not in have or have[loc]["attributes"].get("promotionalText") != page["promotionalText"]]
    upload, wait = [], []
    for (target, loc), files in local.items():
        display, wanted = SETS[target][0], ordered(files, page["lead"])
        sets = {s["attributes"]["screenshotDisplayType"]: s
                for s in paginate(f"/v1/{LOCALIZATION}s/{have[loc]['id']}/appScreenshotSets?limit=50")} if loc in have else {}
        live = live_shots(sets[display]["id"]) if display in sets else []
        if display not in sets or not same_files(live, wanted) or failures(live):
            upload.append((loc, target, sets.get(display), wanted))
        else:
            wait.append((display, sets[display]["id"], wanted))
    return Plan(page, found, have, promo, upload, wait)


def show(p: Plan) -> None:
    print(p.page["name"] + ("" if p.found else " (new)"))
    if p.promo:
        print(f"  promo line, {', '.join(p.promo)}: {p.page['promotionalText']}")
    for loc, target, _, wanted in p.upload:
        print(f"  {loc} {SETS[target][0]}: {', '.join(s.path.stem for s in wanted)}")
    if not p.promo and not p.upload:
        print("  nothing to change")


def write_words(p: Plan, locales: list[str]) -> dict[str, dict[str, Any]]:
    """Make the page or bring its promo lines up to date; returns its localizations."""
    name, words = p.page["name"], {"promotionalText": p.page["promotionalText"]}
    if p.found is None:
        ok(call("POST", "/v1/appCustomProductPages", json=new_page(p.page, locales)), f"create {name}")
        found = find_page(name)
        have = localizations(found[0]) if found else {}
        if gone := [loc for loc in locales if loc not in have]:
            raise SystemExit(f"{name}: created, but {', '.join(gone)} does not read back yet. Run the same command again")
        return have
    if not p.promo:
        return p.have
    for loc in p.promo:
        if loc in p.have:
            loc_id = p.have[loc]["id"]
            ok(call("PATCH", f"/v1/{LOCALIZATION}s/{loc_id}", json={"data": {
                "type": f"{LOCALIZATION}s", "id": loc_id, "attributes": words}}), f"{name} {loc} promo")
        else:
            ok(call("POST", f"/v1/{LOCALIZATION}s", json={"data": {
                "type": f"{LOCALIZATION}s", "attributes": {"locale": loc} | words, "relationships": {
                    "appCustomProductPageVersion": {"data": {"type": "appCustomProductPageVersions", "id": p.found[0]}}}}}),
                f"{name} {loc}")
    return localizations(p.found[0])


def create(spec: dict[str, Any], names: list[str], confirm: bool) -> int:
    pages, locales = pick(spec, names), spec["locales"]
    local = {(t, loc): shots(OUT / t / loc, SETS[t][1]) for t in SETS for loc in locales}     # every local check first
    for files in local.values():
        if bad := problems(spec, [s.path.stem for s in files]):
            raise SystemExit("\n".join(bad))
    refusals = [] if is_live(spec["needsVersion"]) else [not_live(spec)]
    plans = [plan(page, locales, local) for page in pages]
    for p in plans:
        show(p)
    refusals += [why for p in plans if (why := p.locked())]
    if not confirm:
        for why in refusals:
            print(f"--confirm would refuse: {why}")
        print("dry run: nothing changed (--confirm to write)")
        return 0
    if refusals:
        raise SystemExit("\n".join(refusals))
    for p in plans:
        have = write_words(p, locales)
        for loc, target, existing, wanted in p.upload:
            print(f"{p.page['name']} {loc} {SETS[target][0]}")
            replace(have[loc]["id"], SETS[target][0], existing, wanted, parent=LOCALIZATION)
        for display, set_id, wanted in p.wait:
            settle(display, set_id, wanted)
    print("done. Submit each page from App Store Connect ▸ Custom Product Pages")
    return 0


def not_live(spec: dict[str, Any]) -> str:
    return f"iOS {spec['needsVersion']} is not live, and these pages show it"


def linked(loc_id: str) -> set[str]:
    return {w["id"] for w in paginate(f"/v1/{LOCALIZATION}s/{loc_id}/searchKeywords?limit=200")}


def keywords(spec: dict[str, Any], names: list[str], confirm: bool) -> int:
    """Link each page's words. Apple takes these at any time, on a page in review or approved too, so the page's
    state is not checked. Words are only ever added: taking one off is a click in App Store Connect."""
    wanted, locales = pick(spec, names), spec["locales"]
    if confirm and not is_live(spec["needsVersion"]):
        raise SystemExit(not_live(spec))
    held: dict[str, dict[str, set[str]]] = {loc: {} for loc in locales}      # locale → page → its words now
    ids: dict[tuple[str, str], str] = {}
    for name in all_pages():                              # every page there is, so a word is never on two
        found = find_page(name)
        for loc, x in (localizations(found[0]) if found else {}).items():
            if loc in held:
                held[loc][name], ids[(name, loc)] = linked(x["id"]), x["id"]
    todo = []
    for page in wanted:                                   # every page and word, before any write
        name = page["name"]
        for loc in locales:
            if (name, loc) not in ids:
                raise SystemExit(f"{name} {loc} is not on App Store Connect; `create` it first")
            allowed = {w["id"] for w in paginate(f"/v1/apps/{APP_ID}/searchKeywords?filter[platform]=IOS&filter[locale]={loc}&limit=200")}
            if gone := [w for w in page["keywords"] if w not in allowed]:
                raise SystemExit(f"{name} {loc}: {', '.join(gone)} not in the live version's keyword field")
            for other, words in held[loc].items():
                if other != name and (both := words & set(page["keywords"])):
                    raise SystemExit(f"{loc}: {', '.join(sorted(both))} is on the page {other} already; take it off there first")
            for extra in sorted(held[loc][name] - set(page["keywords"])):
                print(f"{name} {loc}: {extra} is not in the spec; take it off in App Store Connect if that is meant")
            missing = [w for w in page["keywords"] if w not in held[loc][name]]
            print(f"{name} {loc}: {'add ' + ', '.join(missing) if missing else 'already ' + ', '.join(page['keywords'])}")
            if missing:
                todo.append((ids[(name, loc)], missing))
    if not confirm:
        print("dry run: nothing changed (--confirm to write)")
        return 0
    for loc_id, missing in todo:
        ok(call("POST", f"/v1/{LOCALIZATION}s/{loc_id}/relationships/searchKeywords",
                json={"data": [{"type": "appKeywords", "id": w} for w in missing]}), f"link {', '.join(missing)}")
    return 0


def status() -> int:
    pages = list(paginate(f"/v1/apps/{APP_ID}/appCustomProductPages?limit=70"))
    print(f"{len(pages)} custom product pages")
    for p in pages:
        a = p["attributes"]
        for v in paginate(f"/v1/appCustomProductPages/{p['id']}/appCustomProductPageVersions?limit=50"):
            print(f"  {a['name']:20} {v['attributes']['state']:24} visible={a.get('visible')}  {a.get('url')}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("check")
    sub.add_parser("status")
    for name in ("create", "keywords"):
        p = sub.add_parser(name)
        p.add_argument("pages", nargs="*", help="page names from the spec")
        p.add_argument("--all", action="store_true")
        p.add_argument("--confirm", action="store_true")
    args = parser.parse_args()
    if args.cmd == "status":
        return status()
    spec = load()
    if bad := problems(spec):
        raise SystemExit("\n".join(bad))
    if args.cmd == "check":
        for p in spec["pages"]:
            print(f"{p['name']:12} promo {len(p['promotionalText'])}/{PROMO_CAP}  words {', '.join(p['keywords'])}")
        return 0
    if bool(args.pages) == args.all:
        parser.error("name the pages, or --all")
    names = [p["name"] for p in spec["pages"]] if args.all else args.pages
    return {"create": create, "keywords": keywords}[args.cmd](spec, names, args.confirm)


if __name__ == "__main__":
    sys.exit(main())
