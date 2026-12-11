#!/usr/bin/env python3
"""Read an embed-set result and say where a relevance floor for document passages would sit.

    floor.py <set.json> <set.out.json> [--floor 0.42] [--mode query|passage]

The set is notes and questions (`EmbedSet.kt`: "on" questions name the note that answers them, "off"
questions are answered by none). The result is every question's cosine to every note, from the
phone's own embedder, with the question embedded as a QUERY and, for comparison, as a passage
(what the app did until 2026-12-11). Run on a debuggable build:

    adb -s <serial> shell am start -n app.m1k3/.ai.assistant.MainActivity \\
        --es m1k3.eval.embed_set <set on the phone> --es m1k3.eval.out <result on the phone>

Without --floor it prints, for each way of embedding the question: how often the right note ranks
first, the spread of cosines for the right note and for the best note of an off question, and a
table of floors with what each would keep and let through. With --floor it scores that one floor
and lists every question it gets wrong: that is how a floor picked on one set is judged on another.

A question is KEPT when the note that answers it is at or above the floor. An off question LEAKS
when any note is at or above it (the app would then answer from notes that do not hold the answer).

Signed: Kev + claude-fable-5.2, 2026-12-11, Confidence 0.8, Prior: none (new file). The arithmetic
is tested (test_floor.py). What it has measured is in app/docs/evals/2026-12-11-passage-floor.
"""
from __future__ import annotations

import argparse
import json
import sys


def rows(set_doc: dict, result: dict, mode: str) -> list[dict]:
    """One row a question: its kind, the cosine of its answer (on), its best cosine and which note that was."""
    key = "asQuery" if mode == "query" else "asPassage"
    names = result["passages"]
    by_id = {q["id"]: q for q in set_doc["questions"]}
    out = []
    for row in result["rows"]:
        cosines = row[key]
        best = max(range(len(cosines)), key=cosines.__getitem__)
        answer = row.get("answer")
        out.append({
            "id": row["id"], "kind": row["kind"], "text": by_id[row["id"]]["text"],
            "best": cosines[best], "best_note": names[best],
            "answer": answer, "answer_cos": cosines[names.index(answer)] if answer else None,
            "rank": 1 + sorted(cosines, reverse=True).index(cosines[names.index(answer)]) if answer else None,
            "over": sorted(cosines, reverse=True),
        })
    return out


def score(table: list[dict], floor: float) -> dict:
    """What a floor does: on questions kept, off questions leaked, and the questions it gets wrong."""
    on = [r for r in table if r["kind"] == "on"]
    off = [r for r in table if r["kind"] == "off"]
    lost = [r for r in on if r["answer_cos"] < floor]
    leaked = [r for r in off if r["best"] >= floor]
    return {"floor": floor, "on": len(on), "kept": len(on) - len(lost), "off": len(off), "leaked": len(leaked),
            "lost": lost, "leaks": leaked}


def quantiles(values: list[float]) -> str:
    ordered = sorted(values)
    pick = lambda f: ordered[min(len(ordered) - 1, int(f * len(ordered)))]  # noqa: E731
    return "min %.3f  p10 %.3f  median %.3f  p90 %.3f  max %.3f" % (ordered[0], pick(0.1), pick(0.5), pick(0.9), ordered[-1])


def report(table: list[dict], mode: str) -> list[str]:
    on = [r for r in table if r["kind"] == "on"]
    off = [r for r in table if r["kind"] == "off"]
    lines = ["question embedded as a %s:" % mode,
             "  the right note ranks first for %d of %d on questions (top three: %d)" % (
                 sum(1 for r in on if r["rank"] == 1), len(on), sum(1 for r in on if r["rank"] <= 3)),
             "  on, cosine of the right note:  " + quantiles([r["answer_cos"] for r in on]),
             "  off, cosine of the best note:  " + quantiles([r["best"] for r in off]),
             "  floor   on kept    off leaked"]
    for step in range(20, 71, 2):
        s = score(table, step / 100)
        lines.append("  %.2f    %2d of %2d   %2d of %2d" % (s["floor"], s["kept"], s["on"], s["leaked"], s["off"]))
    return lines


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("set")
    parser.add_argument("result")
    parser.add_argument("--floor", type=float)
    parser.add_argument("--mode", choices=["query", "passage"], default="query")
    args = parser.parse_args(argv)
    with open(args.set, encoding="utf8") as f:
        set_doc = json.load(f)
    with open(args.result, encoding="utf8") as f:
        result = json.load(f)
    if "rows" not in result:
        sys.exit("error: the result holds no rows: %s" % json.dumps(result)[:300])
    print("%s, %d dimensions; %d notes, %d questions" % (result["model"], result["dim"], len(result["passages"]), len(result["rows"])))
    if args.floor is None:
        for mode in ("query", "passage"):
            print("\n".join(report(rows(set_doc, result, mode), mode)))
        return 0
    s = score(rows(set_doc, result, args.mode), args.floor)
    print("floor %.2f, question as a %s: on kept %d of %d, off leaked %d of %d" % (
        s["floor"], args.mode, s["kept"], s["on"], s["leaked"], s["off"]))
    tagged = {q["id"]: q.get("tag") for q in set_doc["questions"] if q.get("tag")}
    for tag in sorted(set(tagged.values())):
        ids = {i for i, t in tagged.items() if t == tag}
        print("  off, %-17s leaked %d of %d" % (tag + ":", sum(1 for r in s["leaks"] if r["id"] in ids), len(ids)))
    for r in s["lost"]:
        print("  LOST  %s  %.3f (rank %d, wanted %s)  %s" % (r["id"], r["answer_cos"], r["rank"], r["answer"], r["text"]))
    for r in s["leaks"]:
        print("  LEAK  %s  %.3f (%s)  %s" % (r["id"], r["best"], r["best_note"], r["text"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
