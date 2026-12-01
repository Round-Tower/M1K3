#!/usr/bin/env -S uv run --script --managed-python
# /// script
# requires-python = ">=3.11"
# dependencies = ["pyjwt[crypto]", "requests"]
# ///
"""Reach without telemetry: what Apple and GitHub count on our behalf.

  metrics.py store [--days 14]              App Store units per day from the sales reports:
                                            downloads (first-time + redownloads), updates, by
                                            platform and country. Needs ASC_VENDOR_NUMBER.
  metrics.py analytics request              ask ASC for ONGOING analytics reports (once per app)
  metrics.py analytics list                 the reports the request produced (names + categories)
  metrics.py analytics fetch [--name "App Downloads Standard"] [--days 14] [--out DIR]
                                            download the daily instances of one report as CSV
  metrics.py retention [--days 35] [--dir DIR] [--by device|os|version|territory|source]
                                            first-time install cohorts (Installation and Deletion +
                                            Sessions reports): installs by source/device/territory,
                                            deletions by install age, day 0/1/3/7/14 retention, and a
                                            per-segment table with --by
  metrics.py repo                           GitHub stars, forks, DMG downloads per release, traffic
                                            and referrers; writes one dated line per day to
                                            marketing/metrics/repo.jsonl (gitignored) because
                                            GitHub keeps traffic for 14 days only

Why: the app sends nothing home (no telemetry, by design), so reach is read from the counters
that already exist on the other side of the door. The sales report is the only honest count of
users; GitHub traffic says who looks and from where; directory counters are impressions, not users.
Read-only everywhere except `analytics request`, which creates the standing report request Apple
needs before any analytics exist.

Sales report caveats (Apple's): a day lands around 05:00 Pacific for the previous Pacific day, so
the window ends at Pacific yesterday and a day Apple has no report for prints "n/a" (never a zero:
it is either not published yet, or every day is n/a and the vendor number or the key's role is
wrong). The report is vendor-wide, so rows are filtered to this app's Apple Identifier (the first
run counted Lexy's updates). Product types: 1/1T/1F/F1 first downloads, 3/3F/3T/F3 redownloads
(counted with downloads: that user has the app), 7/7T/7F/F7 updates; anything else is "other".
Units are opted-in, not sampled, so they are a floor.

Signed: Kev + claude-fable-5.1, 2026-10-20, Confidence 0.8, Prior: Unknown. The pure half is
pinned in test_metrics.py; the sales endpoint and product-type table are from Apple's docs, the
analytics flow (request → reports → instances → segments) from the 2024 Analytics Reports API.
`store` and `repo` ran live on 2026-10-20 (74 M1K3 downloads in 14 days; 109 DMGs); `analytics`
has not: its first live run is the review owed.
Review: Kev + claude-fable-5.1, 2026-10-20 (pre-push fold) — `gh --paginate` output is decoded
document by document, not by newline guesswork; product types are an explicit table; a 404 day is
None/"n/a", not zero; the snapshot keeps one line per date; segment files carry an index.
Review: Kev + claude-fable-5.1, 2026-10-21 — first live `analytics` run, the owed review: the
request → reports → instances → segments flow works as documented. Apple's catalogue names end
"Standard" / "Detailed" (there is no plain "App Downloads"), so the default is now
`App Downloads Standard`; on day one that report and Discovery had no instances yet while
"App Store Installation and Deletion Standard" and "App Sessions Standard" each had one, two days
deep. Review nits from #653 folded: Pacific date for the repo snapshot, instance id in segment
filenames, a tolerant date parse, a corrupt snapshot line is kept not fatal, segment transport
errors, a segment with no url yet and a truncated gzip all say FAILED. Confidence 0.85: everything has now run live; the ad-geo pattern (UZ/KZ/MA/DZ
installs with ~30 s sessions and next-day deletes) is a reading, not a measurement of intent.
Review: Kev + claude-fable-5.1, 2026-10-21 (pre-push fold) — the FAILED wrap also covers a segment
with no url yet and a truncated gzip body, so no segment path ends in a raw traceback.
Review: Kev + claude-opus-5.5, 2026-11-29 — `retention` (#919): first-time install cohorts from the
Installation and Deletion + Sessions reports, day 0/1/3/7/14 over cohorts old enough for day k only,
deletions by install age, `--by` segments; the fetch loop is now `fetch_report`, shared with
`analytics fetch`. The first live run found every DAILY instance restates the trailing ~6 days, so a
Date is read from its newest instance (`latest_restatement`): summed, the 35 days gave 1,611 opted-in
first-time installs against 1,004 downloads of ALL users in the sales report; deduped, 301. No
`--json`: no other subcommand has one. Confidence 0.8: the ratios (day 1 ~13%, day 7 ~1%) held
through the fix and the totals now sit under the sales count; the restatement rule is read off one
report pair on one day, not from Apple's docs. Pre-push fold: cohorts age against the report that
ends first; `--by os|version` prints that an updated device moves segment; a sibling report's files
and inf/NaN counts are ignored; two instances on one processing date print a WARNING; an empty fetch
fails by name. Open: a cohort k+1 days old is still inside Apple's ~6-day restatement window, so the
newest cohorts' day k can still move; a settle margin is Kev's call.
Review: Kev + claude-opus-5.5, 2026-11-30 — closes the Open above. Kev: show and flag, don't wait. Every
cohort still counts; `settling_at` counts the installs whose day k falls inside the last SETTLE_DAYS (6)
of data, and the report marks those rows ("N settling", "*" on a segment's day 1) with a one-line note.
Confidence 0.8: 6 is read off the first live run's instances, not Apple's docs.
"""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import gzip
import io
import json
import math
import os
import re
import subprocess
import sys
import tempfile
from collections.abc import Iterable
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

import asc

REPO = "Round-Tower/M1K3"
SNAPSHOT = Path(__file__).resolve().parents[3] / "marketing" / "metrics" / "repo.jsonl"
PACIFIC = ZoneInfo("America/Los_Angeles")
GZIP_MAGIC = b"\x1f\x8b"
DEFAULT_REPORT = "App Downloads Standard"  # the catalogue names end Standard / Detailed

# Apple's Product Type Identifiers (Sales and Trends guide). Explicit, so a new code is "other"
# until someone reads what it means, never a download by accident.
DOWNLOAD_TYPES = frozenset({"1", "1F", "1T", "F1", "3", "3F", "3T", "F3"})
UPDATE_TYPES = frozenset({"7", "7F", "7T", "F7"})


# ── sales reports (pure) ─────────────────────────────────────────────────────

def parse_sales(gz: bytes | None) -> list[dict[str, str]]:
    """Rows of the tab-separated report Apple gzips; b'' or None (a 404 day) is no rows."""
    if not gz:
        return []
    if gz[:2] != GZIP_MAGIC:
        raise SystemExit(f"sales report is not gzip (Apple answered with): {gz[:200]!r}")
    text = gzip.decompress(gz).decode("utf-8-sig")
    rows = list(csv.DictReader(io.StringIO(text), delimiter="\t"))
    if rows and "Apple Identifier" not in rows[0]:
        raise SystemExit(f"sales report has no 'Apple Identifier' column; columns: {list(rows[0])[:12]}")
    return rows


def product_class(ptype: str | None) -> str:
    """download | update | other, from Apple's Product Type Identifier."""
    code = (ptype or "").strip().upper()
    if code in DOWNLOAD_TYPES:
        return "download"
    if code in UPDATE_TYPES:
        return "update"
    return "other"


def summarise(rows: list[dict[str, str]], app_id: str = asc.APP_ID) -> dict[str, Any]:
    """Units by class, platform and country for ONE app: the report is vendor-wide, so every
    Round Tower app shares it and rows for the others are dropped here."""
    day: dict[str, Any] = {"download": 0, "update": 0, "other": 0, "by_platform": {}, "by_country": {}}
    for r in rows:
        if (r.get("Apple Identifier") or "").strip() != app_id:
            continue
        units = int(float(r.get("Units") or 0))
        cls = product_class(r.get("Product Type Identifier"))
        day[cls] += units
        if cls == "other":
            continue
        plat = day["by_platform"].setdefault(r.get("Device") or "?", {"download": 0, "update": 0})
        plat[cls] += units
        if cls == "download":
            cc = r.get("Country Code") or "?"
            day["by_country"][cc] = day["by_country"].get(cc, 0) + units
    return day


def report_days(today: dt.date, days: int) -> list[dt.date]:
    """The last `days` full days ending yesterday; `today` is Apple's (Pacific) today."""
    return [today - dt.timedelta(days=i) for i in range(days, 0, -1)]


def pacific_today(now: dt.datetime | None = None) -> dt.date:
    return (now or dt.datetime.now(dt.timezone.utc)).astimezone(PACIFIC).date()


# ── analytics (pure) ─────────────────────────────────────────────────────────

def pick_report(reports: list[dict[str, Any]], name: str) -> dict[str, Any] | None:
    want = name.strip().lower()
    for r in reports:
        if (r.get("attributes") or {}).get("name", "").strip().lower() == want:
            return r
    return None


def segment_filename(report_name: str, date: str, index: int, instance: str = "") -> str:
    """Report, processing date, instance id (two instances can share a date) and segment index."""
    safe = re.sub(r"[^A-Za-z0-9.-]+", "-", report_name).strip("-")
    inst = re.sub(r"[^A-Za-z0-9.-]+", "-", instance).strip("-")
    return f"{safe}-{date or 'undated'}-{inst + '-' if inst else ''}{index:02d}.csv"


def instance_date(processing_date: str) -> dt.date | None:
    """`processingDate` is a plain date today; a time component, if Apple ever adds one, is dropped."""
    try:
        return dt.date.fromisoformat((processing_date or "")[:10])
    except ValueError:
        return None


# ── retention (pure) ─────────────────────────────────────────────────────────
# Cohorts from two Analytics Reports (#919): who installed for the first time on a day, and how many
# of those devices opened the app k days later. Rows are the reports' tab-separated lines as dicts.

INSTALLS_REPORT = "App Store Installation and Deletion Standard"
SESSIONS_REPORT = "App Sessions Standard"
RETENTION_DAYS = (0, 1, 3, 7, 14)
DELETION_BUCKETS = ("same day", "1-6 days", "7+ days")
SEGMENTS = {"device": "Device", "os": "Platform Version", "version": "App Version", "territory": "Territory",
            "source": "Source Type"}
TOP_SEGMENTS = 8
DRIFTING_SEGMENTS = frozenset({"os", "version"})
DRIFT_NOTE = ("note: a device that updated between install and day 1 counts its return toward the new {by}, "
              "so one {by} segment's day 1 can read high or low by a few devices")
SETTLE_DAYS = 6   # each DAILY instance restates the trailing ~6 days (see latest_restatement)
SETTLING_NOTE = ("settling: that many installs' day k falls in Apple's last {n} days of data, which later "
                 "instances still revise, so the row can move (Kev, 2026-11-30: show it, flag it)")
RETENTION_CAVEAT = ("caveat: Apple's analytics count opted-in users only, and unique devices summed across rows "
                    "are approximate (one device can sit in several rows), so read the ratios, not the totals")


def _date(s: str | None) -> dt.date | None:
    try:
        return dt.date.fromisoformat((s or "").strip()[:10])
    except ValueError:
        return None


def _count(s: str | None) -> int:
    try:
        n = float(s or 0)
        return 0 if math.isnan(n) else int(n)
    except (ValueError, OverflowError):
        return 0


def os_major(platform_version: str | None) -> str:
    """"iOS 27.2" → "iOS 27": the OS name and its major version, the grain a release targets."""
    m = re.match(r"\s*(.*?)\s*(\d+)", platform_version or "")
    if not m:
        return (platform_version or "").strip() or "?"
    return f"{m.group(1)} {m.group(2)}".strip()


def segment_key(row: dict[str, str], by: str | None) -> str:
    if by is None:
        return "all"
    value = row.get(SEGMENTS[by]) or ""
    return os_major(value) if by == "os" else (value.strip() or "?")


def day_offset(row: dict[str, str]) -> int | None:
    """Date − App Download Date in days, or None when either is blank."""
    day, downloaded = _date(row.get("Date")), _date(row.get("App Download Date"))
    return None if day is None or downloaded is None else (day - downloaded).days


def is_first_install(row: dict[str, str]) -> bool:
    return (row.get("Event") == "Install" and (row.get("Download Type") or "").startswith("First-time")
            and _date(row.get("App Download Date")) is not None)


def cohorts(install_rows: Iterable[dict[str, str]], by: str | None = None) -> dict[str, dict[dt.date, int]]:
    """First-time installs per segment per App Download Date; a row with no download date is no cohort."""
    out: dict[str, dict[dt.date, int]] = {}
    for r in install_rows:
        if is_first_install(r):
            day = _date(r["App Download Date"])
            seg = out.setdefault(segment_key(r, by), {})
            seg[day] = seg.get(day, 0) + _count(r.get("Unique Devices"))
    return out


def activity(session_rows: Iterable[dict[str, str]], by: str | None = None) -> dict[str, dict[dt.date, dict[int, int]]]:
    """Unique devices with a session k days after their download date, per segment and cohort."""
    out: dict[str, dict[dt.date, dict[int, int]]] = {}
    for r in session_rows:
        k = day_offset(r)
        if k is None or k < 0:
            continue
        per_k = out.setdefault(segment_key(r, by), {}).setdefault(_date(r["App Download Date"]), {})
        per_k[k] = per_k.get(k, 0) + _count(r.get("Unique Devices"))
    return out


def day0_sessions(session_rows: Iterable[dict[str, str]], by: str | None = None) -> dict[str, tuple[int, int]]:
    """(total seconds, sessions) on the download day itself, per segment."""
    out: dict[str, tuple[int, int]] = {}
    for r in session_rows:
        if day_offset(r) == 0:
            secs, n = out.get(segment_key(r, by), (0, 0))
            out[segment_key(r, by)] = (secs + _count(r.get("Total Session Duration")), n + _count(r.get("Sessions")))
    return out


def deletions_by_age(install_rows: Iterable[dict[str, str]]) -> dict[str, int]:
    """Deletes bucketed by how old the install was; only buckets with a count, in bucket order."""
    counts = dict.fromkeys(DELETION_BUCKETS, 0)
    for r in install_rows:
        age = day_offset(r) if r.get("Event") == "Delete" else None
        if age is None or age < 0:
            continue
        counts["same day" if age == 0 else "1-6 days" if age < 7 else "7+ days"] += _count(r.get("Unique Devices"))
    return {k: v for k, v in counts.items() if v}


def newest_date(*row_sets: Iterable[dict[str, str]]) -> dt.date | None:
    days = [d for rows in row_sets for r in rows if (d := _date(r.get("Date"))) is not None]
    return max(days, default=None)


def retention_at(cohort: dict[dt.date, int], act: dict[dt.date, dict[int, int]], newest: dt.date | None,
                 k: int) -> tuple[int, int]:
    """(cohort size, devices back on day k) over cohorts at least k+1 days older than the newest data:
    a cohort too young to have a day k is left out, never counted as nobody coming back."""
    if newest is None:
        return 0, 0
    aged = [day for day, n in cohort.items() if n and (newest - day).days >= k + 1]
    return sum(cohort[d] for d in aged), sum(act.get(d, {}).get(k, 0) for d in aged)


def settling_at(cohort: dict[dt.date, int], newest: dt.date | None, k: int, window: int = SETTLE_DAYS) -> int:
    """Installs among retention_at's cohorts whose day k is under `window` days older than the newest
    data: Apple's later instances still revise those days, so that part of the day-k read can move."""
    if newest is None:
        return 0
    return sum(n for day, n in cohort.items()
               if n and (newest - day).days >= k + 1 and (newest - day).days - k < window)


def _pct(part: int, whole: int) -> float | None:
    return part / whole * 100 if whole else None


def _ranked(counts: dict[str, int], top: int | None = None) -> dict[str, int]:
    return dict(sorted(counts.items(), key=lambda kv: (-kv[1], kv[0]))[:top])


def retention_summary(install_rows: Iterable[dict[str, str]], session_rows: Iterable[dict[str, str]],
                      by: str | None = None) -> dict[str, Any]:
    installs, sessions = list(install_rows), list(session_rows)
    ends = [d for d in (newest_date(installs), newest_date(sessions)) if d is not None]
    newest = min(ends, default=None)  # the report that ends first: the other's last day has no partner yet
    first = [r for r in installs if is_first_install(r)]

    def tally(col: str) -> dict[str, int]:
        out: dict[str, int] = {}
        for r in first:
            key = (r.get(col) or "").strip() or "?"
            out[key] = out.get(key, 0) + _count(r.get("Unique Devices"))
        return out

    everyone, act, day0 = cohorts(first).get("all", {}), activity(sessions).get("all", {}), day0_sessions(sessions)
    retention = []
    for k in RETENTION_DAYS:
        base, back = retention_at(everyone, act, newest, k)
        retention.append({"k": k, "cohort": base, "returned": back, "pct": _pct(back, base),
                          "settling": settling_at(everyone, newest, k)})
    secs, n = day0.get("all", (0, 0))
    segments = []
    if by is not None:
        seg_cohorts, seg_act, seg_day0 = cohorts(first, by), activity(sessions, by), day0_sessions(sessions, by)
        sizes = _ranked({seg: sum(c.values()) for seg, c in seg_cohorts.items()}, TOP_SEGMENTS)
        for seg, size in sizes.items():
            base, back = retention_at(seg_cohorts[seg], seg_act.get(seg, {}), newest, 1)
            s_secs, s_n = seg_day0.get(seg, (0, 0))
            segments.append({"segment": seg, "installs": size, "day1_pct": _pct(back, base),
                             "day1_settling": settling_at(seg_cohorts[seg], newest, 1),
                             "day0_avg_session_s": s_secs / s_n if s_n else None})
    return {"newest": newest.isoformat() if newest else None, "by": by, "installs": sum(everyone.values()),
            "by_source": _ranked(tally("Source Type")), "by_device": _ranked(tally("Device")),
            "by_territory": _ranked(tally("Territory"), 10), "deletions": deletions_by_age(installs),
            "retention": retention, "day0_avg_session_s": secs / n if n else None, "day0_sessions": n,
            "segments": segments}


def format_retention(s: dict[str, Any]) -> list[str]:
    def pct(p: float | None) -> str:
        return "n/a" if p is None else f"{p:.0f}%"

    def share(counts: dict[str, int]) -> str:
        total = s["installs"]  # of every first-time install, so a top-10 list never inflates its shares
        return ", ".join(f"{k} {v:,} ({pct(_pct(v, total))})" for k, v in counts.items()) or "none"

    avg = s["day0_avg_session_s"]
    lines = [f"first-time installs: {s['installs']:,} (cohorts by App Download Date, data through {s['newest']})",
             f"  by source:    {share(s['by_source'])}",
             f"  by device:    {share(s['by_device'])}",
             f"  territories:  {share(s['by_territory'])}",
             "deletions by install age: " + (", ".join(f"{k} {v:,}" for k, v in s["deletions"].items()) or "none"),
             "retention (cohorts old enough for day k only):"]
    for r in s["retention"]:
        flag = f"  ({r['settling']:,} settling)" if r.get("settling") else ""
        lines.append(f"  day {r['k']:>2}: {r['returned']:>5,} / {r['cohort']:<6,} {pct(r['pct']):>5}{flag}")
    lines.append("day-0 average session: " + ("n/a" if avg is None else f"{avg:.0f} s over {s['day0_sessions']:,} sessions"))
    if s["by"]:
        lines.append(f"by {s['by']} (top {TOP_SEGMENTS} by installs):")
        lines.append(f"  {'segment':<24}{'installs':>9}{'day 1':>8}{'day-0 avg':>11}")
        for r in s["segments"]:
            a = r["day0_avg_session_s"]
            mark = "*" if r.get("day1_settling") else " "
            lines.append(f"  {r['segment'][:23]:<24}{r['installs']:>9,}{pct(r['day1_pct']):>8}{mark}"
                         f"{'n/a' if a is None else f'{a:.0f} s':>10}")
        if s["by"] in DRIFTING_SEGMENTS:
            lines.append(DRIFT_NOTE.format(by=s["by"]))
    if any(r.get("settling") for r in s["retention"]) or any(r.get("day1_settling") for r in s["segments"]):
        lines.append(SETTLING_NOTE.format(n=SETTLE_DAYS) + ("; * = a segment's day 1 has settling installs"
                                                          if s["segments"] else ""))
    lines.append(RETENTION_CAVEAT)
    return lines


def latest_restatement(tagged: Iterable[tuple[str, dict[str, str]]]) -> list[dict[str, str]]:
    """Each DAILY instance restates the trailing ~6 days and later ones revise them (first live run,
    2026-11-29), so a Date is read from the newest instance that carries it, never summed across all.
    `tagged` pairs a sortable instance key (processing date first) with each row."""
    pairs = list(tagged)
    newest: dict[str, str] = {}
    for key, r in pairs:
        day = r.get("Date") or ""
        if key > newest.get(day, ""):
            newest[day] = key
    return [r for key, r in pairs if key == newest[r.get("Date") or ""]]


def read_report_rows(directory: Path, report_name: str) -> list[dict[str, str]]:
    """One report's rows from the segment files in `directory` (as `analytics fetch` names them),
    each Date taken from its newest instance. The key is the filename between the report prefix and
    the segment index: processing date, then instance id, so an instance's segments stay together."""
    prefix = segment_filename(report_name, "", 0).split("-undated-")[0] + "-"
    ours = re.compile(re.escape(prefix) + r"(\d{4}-\d\d-\d\d)")  # never "<this report> Detailed-…"
    tagged: list[tuple[str, dict[str, str]]] = []
    instances: dict[str, set[str]] = {}
    for f in sorted(Path(directory).glob(prefix + "*.csv")):
        m = ours.match(f.name)
        if not m:
            continue
        key = re.sub(r"-\d+$", "", f.stem[len(prefix):])
        instances.setdefault(m.group(1), set()).add(key)
        with f.open(encoding="utf-8-sig", newline="") as fh:
            tagged += [(key, r) for r in csv.DictReader(fh, delimiter="\t")]
    for day, keys in sorted(instances.items()):
        if len(keys) > 1:
            print(f"WARNING: {len(keys)} instances of {report_name!r} share processing date {day}; the one "
                  "whose id sorts last wins for the dates they share", file=sys.stderr)
    return latest_restatement(tagged)


# ── repo (pure) ──────────────────────────────────────────────────────────────

def parse_paginated(text: str) -> Any:
    """`gh api --paginate` concatenates one JSON document per page, with or without a newline
    between them. A single object comes back as is; list pages are flattened into one list."""
    decoder = json.JSONDecoder()
    docs: list[Any] = []
    i, n = 0, len(text)
    while i < n:
        while i < n and text[i].isspace():
            i += 1
        if i >= n:
            break
        doc, i = decoder.raw_decode(text, i)
        docs.append(doc)
    if not docs:
        raise SystemExit("gh api returned nothing")
    if len(docs) == 1 and not isinstance(docs[0], list):
        return docs[0]
    return [item for d in docs for item in (d if isinstance(d, list) else [d])]


def dmg_downloads(releases: list[dict[str, Any]]) -> tuple[int, dict[str, int]]:
    per: dict[str, int] = {}
    for rel in releases:
        if rel.get("draft"):
            continue
        n = sum(a.get("download_count") or 0 for a in rel.get("assets", []) if (a.get("name") or "").endswith(".dmg"))
        if n:
            per[rel.get("tag_name", "?")] = n
    return sum(per.values()), per


def clone_note(clones: int, views: int) -> str:
    if views and clones > 5 * views:
        return f"clones are mostly CI and bots ({clones:,} clones vs {views:,} views)"
    return ""


def snapshot_line(date: dt.date, fields: dict[str, Any]) -> str:
    return json.dumps({"date": date.isoformat(), **fields}) + "\n"


def merge_snapshot(existing: str, line: str) -> str:
    """One line per date: a rerun on the same day replaces that day's line."""
    date = json.loads(line)["date"]
    kept = []
    for ln in existing.splitlines():
        if not ln.strip():
            continue
        try:
            if json.loads(ln).get("date") == date:
                continue
        except (ValueError, AttributeError):
            pass  # a hand-edited line is kept as found, never a reason to drop today's snapshot
        kept.append(ln)
    return "".join(ln + "\n" for ln in kept) + line


# ── live: sales ──────────────────────────────────────────────────────────────

def fetch_sales_day(vendor: str, day: dt.date) -> bytes | None:
    """The gzipped daily SALES/SUMMARY report, or None when Apple has no report for that day."""
    import requests  # lazy, like asc.call

    params = {"filter[frequency]": "DAILY", "filter[reportDate]": day.isoformat(), "filter[reportSubType]": "SUMMARY",
              "filter[reportType]": "SALES", "filter[vendorNumber]": vendor}
    try:
        r = requests.get(asc.BASE + "/v1/salesReports", params=params, timeout=120,
                         headers={"Authorization": f"Bearer {asc.token()}", "Accept": "application/a-gzip"})
    except requests.RequestException as exc:
        asc.bail(f"salesReports {day}", {"_error": "transport", "_body": str(exc)[:600]})
    if r.status_code == 404:
        return None
    if r.status_code >= 400:
        asc.bail(f"salesReports {day}", {"_error": r.status_code, "_body": r.text[:600]})
    return r.content


def cmd_store(args: argparse.Namespace) -> int:
    vendor = args.vendor or os.environ.get("ASC_VENDOR_NUMBER", "")
    if not vendor:
        raise SystemExit("ASC_VENDOR_NUMBER is unset (App Store Connect ▸ Payments and Financial Reports shows it)")
    totals = {"download": 0, "update": 0}
    countries: dict[str, int] = {}
    platforms: dict[str, dict[str, int]] = {}
    missing = 0
    days = report_days(pacific_today(), args.days)
    print(f"{'day':<12}{'downloads':>10}{'updates':>9}  platforms")
    for day in days:
        raw = fetch_sales_day(vendor, day)
        if raw is None:
            missing += 1
            print(f"{day.isoformat():<12}{'n/a':>10}{'n/a':>9}  (no report published for this day)")
            continue
        s = summarise(parse_sales(raw))
        totals["download"] += s["download"]
        totals["update"] += s["update"]
        for cc, n in s["by_country"].items():
            countries[cc] = countries.get(cc, 0) + n
        for plat, v in s["by_platform"].items():
            p = platforms.setdefault(plat, {"download": 0, "update": 0})
            p["download"] += v["download"]
            p["update"] += v["update"]
        plats = ", ".join(f"{k} {v['download']}/{v['update']}" for k, v in sorted(s["by_platform"].items()))
        print(f"{day.isoformat():<12}{s['download']:>10}{s['update']:>9}  {plats}")
    counted = len(days) - missing
    print(f"\n{counted} of {len(days)} days: {totals['download']} downloads, {totals['update']} updates")
    if platforms:
        print("by platform (downloads/updates): " + ", ".join(
            f"{k} {v['download']}/{v['update']}" for k, v in sorted(platforms.items())))
    if countries:
        top = sorted(countries.items(), key=lambda kv: -kv[1])[:10]
        print("downloads by country: " + ", ".join(f"{cc} {n}" for cc, n in top))
    if days and missing == len(days):
        print("WARNING: no report on any day — check ASC_VENDOR_NUMBER and that the key's role has Sales access")
        return 2
    return 0


# ── live: analytics ──────────────────────────────────────────────────────────

def analytics_requests() -> list[dict[str, Any]]:
    return list(asc.paginate(f"/v1/apps/{asc.APP_ID}/analyticsReportRequests"))


def cmd_analytics(args: argparse.Namespace) -> int:
    try:
        return _analytics(args)
    except RuntimeError as exc:  # asc.paginate's error page
        raise SystemExit(f"FAILED: {exc}") from None


def _analytics(args: argparse.Namespace) -> int:
    if args.action == "request":
        existing = [r for r in analytics_requests() if r["attributes"].get("accessType") == "ONGOING"]
        if existing:
            print(f"already requested: {existing[0]['id']} (ONGOING)")
            return 0
        resp = asc.call("POST", "/v1/analyticsReportRequests", json={"data": {
            "type": "analyticsReportRequests", "attributes": {"accessType": "ONGOING"},
            "relationships": {"app": {"data": {"type": "apps", "id": asc.APP_ID}}}}})
        if "_error" in resp:
            asc.bail("analyticsReportRequests", resp)
        print(f"requested: {resp['data']['id']} — reports appear within a day or two; then `analytics list`")
        return 0
    reports = analytics_reports()
    if args.action == "list":
        for r in sorted(reports, key=lambda r: (r["attributes"].get("category", ""), r["attributes"].get("name", ""))):
            print(f"{r['attributes'].get('category', ''):<28}{r['attributes'].get('name', '')}")
        return 0
    out = Path(args.out).expanduser()
    n = fetch_report(reports, args.name, out, args.days)
    print(f"{n} segment(s) written under {out}")
    return 0


def analytics_reports() -> list[dict[str, Any]]:
    """Every report the standing request(s) produced."""
    reqs = analytics_requests()
    if not reqs:
        raise SystemExit("no analytics report request yet: run `metrics.py analytics request` first")
    reports: list[dict[str, Any]] = []
    for req in reqs:
        reports += list(asc.paginate(f"/v1/analyticsReportRequests/{req['id']}/reports"))
    return reports


def fetch_report(reports: list[dict[str, Any]], name: str, out: Path, days: int) -> int:
    """Download the daily instances of one report processed in the last `days` days into `out`;
    returns the number of segment files written."""
    report = pick_report(reports, name)
    if report is None:
        raise SystemExit(f"no report named {name!r}; `analytics list` shows them")
    out.mkdir(parents=True, exist_ok=True)
    since = pacific_today() - dt.timedelta(days=days)
    import requests  # lazy

    n = 0
    for inst in asc.paginate(f"/v1/analyticsReports/{report['id']}/instances?filter[granularity]=DAILY"):
        day = instance_date(inst["attributes"].get("processingDate") or "")
        if day is None or day < since:
            continue
        for i, seg in enumerate(asc.paginate(f"/v1/analyticsReportInstances/{inst['id']}/segments")):
            try:
                r = requests.get(seg["attributes"]["url"], timeout=120)  # pre-signed: no bearer token
                r.raise_for_status()
                raw = r.content
                data = gzip.decompress(raw) if raw[:2] == GZIP_MAGIC else raw
            except (requests.RequestException, KeyError, OSError, EOFError) as exc:  # no url yet, truncated gzip
                raise SystemExit(f"FAILED: segment {i} of {report['attributes']['name']} {day}: {exc!r}") from None
            (out / segment_filename(report["attributes"]["name"], day.isoformat(), i, inst["id"])).write_bytes(data)
            n += 1
    return n


# ── live: retention ──────────────────────────────────────────────────────────

def cmd_retention(args: argparse.Namespace) -> int:
    if args.dir:
        return _retention(Path(args.dir).expanduser(), args.by)
    with tempfile.TemporaryDirectory(prefix="m1k3-retention-") as tmp:
        try:
            reports = analytics_reports()
            for name in (INSTALLS_REPORT, SESSIONS_REPORT):
                n = fetch_report(reports, name, Path(tmp), args.days)
                if n == 0:
                    raise SystemExit(f"FAILED: Apple has no {name!r} instance processed in the last {args.days} days")
                print(f"fetched {n} segment(s) of {name!r} ({args.days} days)", file=sys.stderr)
        except RuntimeError as exc:  # asc.paginate's error page
            raise SystemExit(f"FAILED: {exc}") from None
        return _retention(Path(tmp), args.by)


def _retention(directory: Path, by: str | None) -> int:
    installs = read_report_rows(directory, INSTALLS_REPORT)
    sessions = read_report_rows(directory, SESSIONS_REPORT)
    if not installs or not sessions:
        raise SystemExit(f"no {INSTALLS_REPORT!r} or {SESSIONS_REPORT!r} segments under {directory} "
                         "(`metrics.py analytics fetch --name …` writes them)")
    print("\n".join(format_retention(retention_summary(installs, sessions, by))))
    return 0


# ── live: repo ───────────────────────────────────────────────────────────────

def gh(path: str) -> Any:
    try:
        proc = subprocess.run(["gh", "api", path, "--paginate"], capture_output=True, text=True, check=True)
    except FileNotFoundError:
        raise SystemExit("gh is not installed (brew install gh)") from None
    except subprocess.CalledProcessError as exc:
        raise SystemExit(f"gh api {path} failed: {(exc.stderr or exc.stdout).strip()[:400]}") from None
    return parse_paginated(proc.stdout)


def cmd_repo(args: argparse.Namespace) -> int:
    repo = gh(f"repos/{REPO}")
    views = gh(f"repos/{REPO}/traffic/views")
    clones = gh(f"repos/{REPO}/traffic/clones")
    referrers = gh(f"repos/{REPO}/traffic/popular/referrers")
    total_dmg, per_release = dmg_downloads(gh(f"repos/{REPO}/releases"))
    fields = {"stars": repo["stargazers_count"], "forks": repo["forks_count"], "watchers": repo["subscribers_count"],
              "dmg_downloads": total_dmg, "views": views["count"], "views_uniques": views["uniques"],
              "clones": clones["count"], "clones_uniques": clones["uniques"],
              "referrers": {r["referrer"]: r["count"] for r in referrers[:10]}}
    print(f"stars {fields['stars']} · forks {fields['forks']} · watchers {fields['watchers']}")
    print(f"DMG downloads {total_dmg} across {len(per_release)} releases"
          + (f" (newest: {', '.join(f'{t} {n}' for t, n in list(per_release.items())[:3])})" if per_release else ""))
    print(f"14-day views {fields['views']} ({fields['views_uniques']} unique) · clones {fields['clones']} "
          f"({fields['clones_uniques']} unique)")
    note = clone_note(fields["clones"], fields["views"])
    if note:
        print("  " + note)
    if fields["referrers"]:
        print("referrers: " + ", ".join(f"{k} {v}" for k, v in fields["referrers"].items()))
    if not args.no_snapshot:
        SNAPSHOT.parent.mkdir(parents=True, exist_ok=True)
        existing = SNAPSHOT.read_text() if SNAPSHOT.exists() else ""
        SNAPSHOT.write_text(merge_snapshot(existing, snapshot_line(pacific_today(), fields)))
        print(f"snapshot for today written to {SNAPSHOT}")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("store")
    s.add_argument("--days", type=int, default=14)
    s.add_argument("--vendor", default="")
    s.set_defaults(fn=cmd_store)
    a = sub.add_parser("analytics")
    a.add_argument("action", choices=["request", "list", "fetch"])
    a.add_argument("--name", default=DEFAULT_REPORT)
    a.add_argument("--days", type=int, default=14)
    a.add_argument("--out", default=str(SNAPSHOT.parent / "analytics"))
    a.set_defaults(fn=cmd_analytics)
    t = sub.add_parser("retention", help="day-k retention of first-time install cohorts (#919)")
    t.add_argument("--days", type=int, default=35, help="days of report instances to fetch")
    t.add_argument("--dir", default="", help="read already-downloaded segment CSVs here instead of fetching")
    t.add_argument("--by", choices=sorted(SEGMENTS), default=None, help="a per-segment table, top 8 by installs")
    t.set_defaults(fn=cmd_retention)
    r = sub.add_parser("repo")
    r.add_argument("--no-snapshot", action="store_true")
    r.set_defaults(fn=cmd_repo)
    args = ap.parse_args()
    return args.fn(args)


if __name__ == "__main__":
    raise SystemExit(main())
