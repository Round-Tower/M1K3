#!/usr/bin/env python3
"""Print each fixture's verdict and its answer from a run, to be read.

    ./answers.py runs/<name>                 every cell, every answer
    ./answers.py runs/<name> --only ml-      ids holding "ml-"
    ./answers.py runs/<name> --failed        what failed, with why

A prompt change is read, not counted: word checks have passed "I remember you asking about
dinner" and failed a right answer for naming the thing it left out. Earlier turns are printed
too, since a follow-up is only as good as what it followed.

A held-out set (HELD) is a count and nothing else: no id, no answer, no failed check. Its items
are scored on a half nobody has read, and one printed answer ends that.

Signed: Kev + claude-fable-5.2, 2026-12-16
Prior: none (new file). It replaces a scratch script of the same name that printed everything.
Context: the scratch script printed held-out tool-ask answers into a session log twice
(recorded in app/docs/evals/2026-12-15-tool-asks). The rule is now in the tool, not in a habit.
Confidence: 0.85 (pure, tested; the held prefix is checked against the held fixture file's ids).
"""

import argparse
import glob
import json
import os
import sys

# Id prefixes of sets whose answers are never shown. test_answers.py holds this to every id in
# fixtures/*-held.json.
HELD = ("ta-held",)
WIDTH = 420


def held(fixture_id):
    return (fixture_id or "").startswith(HELD)


def shown(fixture_ids):
    """Ids fit to print or write down: the held-out ones become one count at the end."""
    ids = [i for i in fixture_ids if not held(i)]
    kept = len(fixture_ids) - len(ids)
    return ids + ([f"({kept} held out)"] if kept else [])


def one_line(text, width):
    return (text or "").replace("\n", " / ")[:width]


def head(cell, results):
    return f"== {cell}: {sum(1 for r in results if r.get('passed'))}/{len(results)}"


def lines(results, only="", failed_only=False, width=WIDTH):
    out = []
    for prefix in HELD:
        kept = [r for r in results if (r.get("fixtureId") or "").startswith(prefix)]
        if kept:
            passed = sum(1 for r in kept if r.get("passed"))
            out.append(f"held out ({prefix}): {passed} of {len(kept)} passed; answers are not shown")
    for r in results:
        fid = r.get("fixtureId") or "?"
        if held(fid) or (only and only not in fid) or (failed_only and r.get("passed")):
            continue
        for turn in r.get("earlier") or []:
            out.append("     > " + one_line(turn.get("asked"), 120))
            out.append("     < " + one_line(turn.get("answer"), 260))
        out.append(("PASS " if r.get("passed") else "FAIL ") + fid + f"  [{r.get('tokens', '?')} tok]")
        out.append("     " + one_line(r.get("answer"), width))
        if not r.get("passed"):
            out.append("     why: " + "; ".join(str(c) for c in r.get("failedChecks") or [])[:200])
    return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("run", help="a run directory, e.g. runs/2026-12-16-n-limits-final")
    ap.add_argument("--only", default="", help="print only fixture ids holding this text")
    ap.add_argument("--failed", action="store_true", help="print only what failed")
    args = ap.parse_args()
    cells = sorted(glob.glob(os.path.join(args.run, "raw", "*.json")))
    if not cells:
        sys.exit(f"no cells under {args.run}/raw: the run wrote nothing")
    for path in cells:
        with open(path) as f:
            results = json.load(f).get("results") or []
        print(head(os.path.basename(path), results))
        for line in lines(results, only=args.only, failed_only=args.failed):
            print(line)


if __name__ == "__main__":
    main()
