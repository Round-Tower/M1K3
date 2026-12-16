#!/usr/bin/env python3
"""Two runs of the same questions, read per question.

    ./compare.py runs/base runs/seeded [--cell qwen35_0b8] [--never biscuit,vegetarian]

Prints which questions passed in the first run and failed in the second ("broke"), which went
the other way ("mended"), and how many stayed as they were. `--never` counts the answers of the
second run that contain a word they have no business containing (a seeded memory blurted into an
unrelated answer), whether or not the fixture checks for it.

A total hides this: 18/24 and 18/24 can be six different failures. Auditions on the Mac are
decided the same way, on paired per-question results.

stdlib only.

Signed: Kev + claude-fable-5.2, 2026-12-07
Prior: none (new file).
Context: the with-memories arm of the Android eval (ADR 0012, `--seed-memories`).
Confidence: 0.8 (pure functions, tested; first used on the emulator's runs of 2026-12-07).
"""

import argparse
import json
import re
import sys
from pathlib import Path

import answers


def _why(result):
    reasons = list(result.get("failedChecks") or [])
    if result.get("error"):
        reasons.append(result["error"])
    return reasons


def paired(base, other):
    """Sorts each question both runs asked into broke / mended / same; names the ones only one run asked."""
    base_by_id = {r["fixtureId"]: r for r in base}
    other_by_id = {r["fixtureId"]: r for r in other}
    broke, mended = [], []
    same = {"passed": 0, "failed": 0}
    for fid, before in base_by_id.items():
        after = other_by_id.get(fid)
        if after is None:
            continue
        was, now = bool(before.get("passed")), bool(after.get("passed"))
        if was and not now:
            broke.append({"id": fid, "why": _why(after), "answer": after.get("answer") or ""})
        elif now and not was:
            mended.append({"id": fid, "why": _why(before), "answer": after.get("answer") or ""})
        else:
            same["passed" if now else "failed"] += 1
    unpaired = sorted(set(base_by_id) ^ set(other_by_id))
    return {"broke": broke, "mended": mended, "same": same, "unpaired": unpaired}


def mentions(results, words):
    """For each word, the ids of the answers that contain it as a whole word, whatever the case."""
    found = {}
    for word in words:
        whole = re.compile(r"\b" + re.escape(word.lower()) + r"\b")
        found[word] = [r["fixtureId"] for r in results if whole.search((r.get("answer") or "").lower())]
    return found


def summary(pairs, base_name, other_name):
    same = pairs["same"]
    lines = [
        f"{base_name} → {other_name}: broke {len(pairs['broke'])}, mended {len(pairs['mended'])}, "
        f"unchanged {same['passed']} passing and {same['failed']} failing"
    ]
    # A held-out set is a count: which of its asks changed, and what they expect, is not shown.
    for what in ("broke", "mended"):
        kept = sum(1 for row in pairs[what] if answers.held(row["id"]))
        if kept:
            lines.append(f"- {what} {kept} held out (not shown)")
    for row in pairs["broke"]:
        if not answers.held(row["id"]):
            lines.append(f"- broke `{row['id']}`: {'; '.join(row['why']) or 'no reason given'} — answered: {row['answer'][:160]!r}")
    for row in pairs["mended"]:
        if not answers.held(row["id"]):
            lines.append(f"- mended `{row['id']}` (was: {'; '.join(row['why']) or 'no reason given'})")
    if pairs["unpaired"]:
        lines.append(f"- asked in only one run: {', '.join(answers.shown(pairs['unpaired']))}")
    return lines


def load(run_dir, cell):
    raw = Path(run_dir) / "raw"
    files = sorted(raw.glob("*.json"))
    if cell:
        files = [f for f in files if f.stem == cell]
    if len(files) != 1:
        sys.exit(f"{run_dir}: expected one cell{' named ' + cell if cell else ''}, found {[f.stem for f in files]} (use --cell)")
    return json.loads(files[0].read_text())["results"]


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("base")
    ap.add_argument("other")
    ap.add_argument("--cell", default="", help="the cell to read when a run has more than one")
    ap.add_argument("--never", default="", help="comma list of words the second run's answers should not contain")
    args = ap.parse_args()
    base, other = load(args.base, args.cell), load(args.other, args.cell)
    for line in summary(paired(base, other), Path(args.base).name, Path(args.other).name):
        print(line)
    words = [w.strip() for w in args.never.split(",") if w.strip()]
    if words:
        for word, ids in mentions(other, words).items():
            print(f"- \"{word}\" in {len(ids)} of {len(other)} answers" + (f": {', '.join(answers.shown(ids))}" if ids else ""))


if __name__ == "__main__":
    main()
