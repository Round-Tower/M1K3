#!/usr/bin/env python3
"""Turn a `run.py` output directory into a publishable markdown scorecard.

    ./scorecard.py runs/2026-08-22 [--markdown out.md] [--json out.json]

Mirrors `macos/tools/eval/scorecard.py`'s stance: this reshapes the raw
per-cell JSON `run.py` already wrote — it never re-derives a verdict, and it
fails loudly on a directory shape it doesn't recognise rather than silently
producing an empty table.

The first two tripwires exist because the Android 9a day found bugs that don't show up
as ordinary pass/fail — a model can "pass" fixtures at 6 tokens of garbage if
nothing checks the token count, and a model can burn its whole budget
thinking and still technically not fail any single substring check:

  * BROKEN — median output tokens across a cell < 8. A cell where every
    answer is `<think></think>` + end-of-generation at ~6 tokens, regardless
    of what was asked. First blamed on the android_armv9.0_1 (SVE2) CPU
    variant; the 2026-08-22 re-baseline showed the real cause was the
    thinking/parse/dirty-KV bugs (F1/F2/KV-clear), not the kernel — which is
    exactly why this stays an instrument, not a log guess.
  * THINKING RUNAWAY — median thinking-block length across a cell > 2000
    chars. The Qwen3.5-0.8B-spent-2048-tokens-reasoning-and-answered-nothing
    bug.

Review: Kev + claude-fable-5.2, 2026-12-07 — a "Speed and memory" table (load, first word,
tokens a second, memory after the run, heat before and after) beside the pass table: Kev wants
LiteRT "testable", and choosing an engine on a pass count and one latency was not that.
Tested in test_scorecard.py. Confidence 0.8.

Review: Kev + claude-fable-5.2, 2026-12-07 (afternoon) — a tripwire and an "in front" column for
a cell that ran behind another app. One run on the Pixel 9a sat in the background cpuset and
answered five times slower (first word 6.1 s against 1.1 s) with the same pass count, and the
scorecard printed its speed as a result. One look that finds the app not in front flags the
cell: that bar is not measured, it is the cautious end, and the column prints the count so it
can be judged. Tested in test_scorecard.py. Confidence 0.7.

Signed: Kev + claude-fable-5, 2026-08-22, Confidence 0.7 (the reshaping logic
is straightforward and covered by the fixture JSON's own Kotlin-side tests
for shape; the tripwire FLOORS themselves are judgement calls carried over
from the bug reports, not independently re-derived, and this script has not
yet been run against a real device's output). Prior: Unknown.
"""

import argparse
import json
import statistics
import sys
from collections import OrderedDict, defaultdict
from pathlib import Path

import answers

BROKEN_LOGITS_TOKEN_FLOOR = 8
THINKING_RUNAWAY_CHAR_FLOOR = 2000


def load_run(run_dir):
    manifest_path = run_dir / "manifest.json"
    if not manifest_path.exists():
        sys.exit(f"{run_dir}: no manifest.json — wrong directory, or run.py never completed")
    manifest = json.loads(manifest_path.read_text())

    cells = []
    for cell in manifest["cells"]:
        if not cell.get("raw") or not Path(cell["raw"]).exists():
            cells.append({**cell, "results": []})
            continue
        report = json.loads(Path(cell["raw"]).read_text())
        cells.append({**cell, "results": report.get("results", []), "run": report.get("run", {})})
    return manifest["header"], cells


def _kind_of(r):
    # A hung or errored fixture can carry a null kind; label it so it stays
    # visible in the table instead of crashing len(None) downstream.
    return r.get("kind") or "(unscored)"


def summarise(cells):
    # A relaunch after a native hang leaves an earlier attempt for the same
    # fixtureId in the report; keep only the last result per fixture (the
    # authoritative final state, matching the on-device report), so a
    # hung-then-resumed fixture is counted once, not twice.
    for c in cells:
        deduped = OrderedDict()
        for r in c["results"]:
            deduped[r.get("fixtureId")] = r
        c["results"] = list(deduped.values())

    kinds = list(OrderedDict.fromkeys(_kind_of(r) for c in cells for r in c["results"]))
    table = {c["id"]: defaultdict(lambda: [0, 0]) for c in cells}
    latencies = defaultdict(list)
    tokens = defaultdict(list)
    thinking_chars = defaultdict(list)

    for c in cells:
        for r in c["results"]:
            entry = table[c["id"]][_kind_of(r)]
            entry[1] += 1
            entry[0] += int(bool(r.get("passed")))
            # A native hang produced no tokens/latency — exclude it from the
            # medians so it can't masquerade as a broken-logits signal.
            if (r.get("error") or "").startswith("native hang"):
                continue
            latencies[c["id"]].append(r.get("generateMs", 0))
            tokens[c["id"]].append(r.get("tokens", 0))
            if r.get("thinking"):
                thinking_chars[c["id"]].append(len(r["thinking"]))

    return kinds, table, latencies, tokens, thinking_chars


def _median(values):
    return statistics.median(values) if values else None


def speed_rows(cells):
    """One row per cell: how fast it started, how fast it wrote, and what it cost the phone.

    Tokens a second is counted after the first word, on answers long enough to time (more than
    eight tokens), so a two-word reply cannot set the pace. Memory is the app's total PSS when the
    last question had been answered, the brain still loaded.
    """
    rows = []
    for c in cells:
        timed = [r for r in c["results"] if not (r.get("error") or "").startswith("native hang")]
        first = [r["firstTokenMs"] for r in timed if r.get("firstTokenMs")]
        pace = [
            r["tokens"] * 1000 / (r["generateMs"] - r["firstTokenMs"])
            for r in timed
            if r.get("firstTokenMs") and r.get("tokens", 0) > 8 and r.get("generateMs", 0) > r["firstTokenMs"]
        ]
        rows.append(
            {
                "id": c["id"],
                "loadMs": (c.get("run") or {}).get("loadMs"),
                "firstWordMs": _median(first),
                "tokensPerSecond": _median(pace),
                "memoryMb": round(c["memoryKb"] / 1024) if c.get("memoryKb") else None,
                "thermal": (c.get("thermalBefore"), c.get("thermalAfter")),
                "inFront": (
                    f"{c['placeChecks'] - (c.get('behindChecks') or 0)} of {c['placeChecks']}"
                    if c.get("placeChecks") else None
                ),
            }
        )
    return rows


def speed_table(rows):
    def cell(value, text):
        return text(value) if value is not None else "—"

    out = [
        "\n### Speed and memory\n",
        "| cell | load | first word (median) | tokens a second (median) | memory after the run | heat (before → after) | in front |",
        "|---|---|---|---|---|---|---|",
    ]
    for r in rows:
        before, after = r["thermal"]
        heat = f"{before} → {after}" if before is not None and after is not None else "—"
        out.append(
            f"| {r['id']} | {cell(r['loadMs'], lambda v: f'{v / 1000:.1f} s')} | "
            f"{cell(r['firstWordMs'], lambda v: f'{v / 1000:.1f} s')} | "
            f"{cell(r['tokensPerSecond'], lambda v: f'{v:.1f}')} | "
            f"{cell(r['memoryMb'], lambda v: f'{v:,} MB')} | {heat} | {cell(r.get('inFront'), str)} |"
        )
    out.append("\nHeat is Android's thermal status: 0 none, 1 light, 2 moderate, 3 severe.")
    out.append(
        "In front counts the driver's looks, while a question was being answered, that found the app "
        "in front; a dash means the phone gave no reading, not that it stayed in front."
    )
    return out


def tripwires(cells, tokens, thinking_chars):
    flags = {}
    for c in cells:
        cell_flags = []

        if c["status"] == "crashed":
            cell_flags.append("CELL CRASHED — no results captured")
        hung = c.get("hung") or [r["fixtureId"] for r in c["results"] if (r.get("error") or "").startswith("native hang")]
        if hung:
            cell_flags.append(f"HUNG (native, {len(hung)}): {', '.join(answers.shown(hung))}")

        # A native hang is a crash, not garbage output — keep it out of the
        # broken-logits median so the CPU-variant signal stays clean.
        cell_tokens = [
            r["tokens"] for r in c["results"]
            if not (r.get("error") or "").startswith("native hang")
        ]
        if cell_tokens:
            med = statistics.median(cell_tokens)
            if med < BROKEN_LOGITS_TOKEN_FLOOR:
                cell_flags.append(
                    f"BROKEN — median output {med:.0f} tokens (< {BROKEN_LOGITS_TOKEN_FLOOR}); "
                    "likely a broken CPU-variant/logits issue, not a genuinely bad model"
                )

        # Behind another app the process is held to the small cores: one such run on the Pixel
        # (2026-12-07) answered five times slower. Its pass count stands; its speed does not.
        behind = c.get("behindChecks") or 0
        if behind:
            cell_flags.append(
                f"RAN BEHIND ANOTHER APP — {behind} of {c.get('placeChecks')} checks found the app not in front; "
                "its speed numbers are not comparable"
            )

        cell_thinking = thinking_chars.get(c["id"], [])
        if cell_thinking:
            med = statistics.median(cell_thinking)
            if med > THINKING_RUNAWAY_CHAR_FLOOR:
                cell_flags.append(f"THINKING RUNAWAY — median thinking {med:.0f} chars (> {THINKING_RUNAWAY_CHAR_FLOOR})")

        if cell_flags:
            flags[c["id"]] = cell_flags
    return flags


def failure_lines(fails, whole_cell=None):
    """One line a failure, with why. A held-out set (answers.HELD) is a count: its failed checks
    name the words and tools its items expect, and those items are scored on a half nobody reads."""
    out = []
    for prefix in answers.HELD:
        kept = [r for r in fails if (r.get("fixtureId") or "").startswith(prefix)]
        if kept:
            out.append(f"- held out ({prefix}): {len(kept)} failed; which, and why, are not shown")
    # A run that held a held-out set says less about a crash too: an error can quote what was asked.
    quiet = any(answers.held(r.get("fixtureId")) for r in (whole_cell if whole_cell is not None else fails))
    for r in fails:
        if answers.held(r.get("fixtureId")):
            continue
        error = r.get("error") or ""
        if error and quiet:
            error = error.split(":", 1)[0].split()[0] + " (detail not shown: this run held a held-out set)"
        why = "; ".join(r.get("failedChecks", [])) or error or "no detail captured"
        out.append(f"- `{r['fixtureId']}` [{_kind_of(r)}] — {why}")
    return out


def markdown(header, cells, kinds, table, latencies, flags, source):
    out = [
        "# Android model-eval scorecard\n",
        f"Device: **{header.get('device', '?')}** · battery {header.get('batteryLevel', '?')}% · "
        f"{header.get('fixtureCount', '?')} fixtures · {header.get('timestamp', '?')}\n",
    ]

    cell_ids = [c["id"] for c in cells]
    width = max([len("task-kind")] + [len(k) for k in kinds])
    out.append("| " + "kind".ljust(width) + " | " + " | ".join(cell_ids) + " |")
    out.append("|" + "---|" * (len(cell_ids) + 1))
    for kind in kinds:
        row = []
        for cid in cell_ids:
            passed, total = table[cid][kind]
            row.append(f"{passed}/{total}" if total else "—")
        out.append("| " + kind.ljust(width) + " | " + " | ".join(row) + " |")

    totals, meds = [], []
    for cid in cell_ids:
        p = sum(table[cid][k][0] for k in kinds)
        t = sum(table[cid][k][1] for k in kinds)
        totals.append(f"**{p}/{t}**")
        meds.append(f"{int(statistics.median(latencies[cid]))}ms" if latencies.get(cid) else "—")
    out.append("| " + "**TOTAL**".ljust(width) + " | " + " | ".join(totals) + " |")
    out.append("| " + "median latency".ljust(width) + " | " + " | ".join(meds) + " |")

    out.extend(speed_table(speed_rows(cells)))

    out.append("\n### Tripwires\n")
    if flags:
        for cid, cell_flags in flags.items():
            for flag in cell_flags:
                out.append(f"- **{cid}**: {flag}")
    else:
        out.append("_None fired._")

    out.append("\n### Failures\n")
    any_fail = False
    for c in cells:
        fails = [r for r in c["results"] if not r.get("passed")]
        if not fails:
            continue
        any_fail = True
        out.append(f"**{c['id']}** ({len(fails)}):\n")
        out.extend(failure_lines(fails, c["results"]))
        out.append("")
    if not any_fail:
        out.append("_No failures recorded._")

    out.append(f"\n<sub>Generated by `tools/eval/android/scorecard.py` from `{source}`.</sub>")
    return "\n".join(out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("run_dir")
    ap.add_argument("--markdown")
    ap.add_argument("--json", dest="json_out")
    args = ap.parse_args()

    run_dir = Path(args.run_dir)
    header, cells = load_run(run_dir)
    kinds, table, latencies, tokens, thinking_chars = summarise(cells)
    flags = tripwires(cells, tokens, thinking_chars)
    md = markdown(header, cells, kinds, table, latencies, flags, str(run_dir))

    if args.markdown:
        Path(args.markdown).write_text(md + "\n")
        print(f"wrote {args.markdown}")
    else:
        print(md)

    if args.json_out:
        payload = {
            "header": header,
            "kinds": kinds,
            "results": {
                cid: {k: {"passed": table[cid][k][0], "total": table[cid][k][1]} for k in kinds}
                for cid in table
            },
            "medianLatencyMs": {cid: int(statistics.median(v)) for cid, v in latencies.items() if v},
            "flags": flags,
        }
        Path(args.json_out).write_text(json.dumps(payload, indent=2) + "\n")
        print(f"wrote {args.json_out}")


if __name__ == "__main__":
    main()
