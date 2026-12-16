#!/usr/bin/env python3
"""Turns blind-set.json into eval fixtures: the even-numbered half to look at and tune on
(tool-asks-dev.json), the odd-numbered half kept unread for the final score (tool-asks-held.json).
A tool that changes the phone is rehearsed in a run and says what it was asked ("minutes=5;"),
so its arguments are checked from the answer; a tool that only reads is checked by its id."""
import json, pathlib, re

here = pathlib.Path(__file__).parent
out = here.parents[2].parent / "tools/eval/android/fixtures"
READS = {"get_battery_level", "get_current_time", "get_volume"}
# Left to the phone since 2026-12-16 (ToolAsk.leftToThePhone): the ask is still read, no tool runs,
# and the answer is M1K3's own line for it.
LEFT = {"toggle_flashlight": "leave the torch to the phone"}

def fixture(fid, ask):
    if ask["tool"] in LEFT:
        return {"id": fid, "kind": "tool-use", "prompt": ask["say"], "mustNotCallTool": True, "mustContainAll": [LEFT[ask["tool"]]]}
    f = {"id": fid, "kind": "tool-use", "prompt": ask["say"], "mustCallTool": ask["tool"]}
    found = checks(ask["tool"], ask.get("args", {}))
    if found: f["mustContainAll"] = found
    return f

def checks(tool, args):
    if tool in READS:
        return []
    found = []
    if tool == "set_timer":
        total = args.get("hours", 0) * 3600 + args.get("minutes", 0) * 60 + args.get("seconds", 0)
        found.append(f"total_seconds={int(total)};")
        if "message" in args: found.append(f"message={str(args['message']).lower()}")
        return found
    for name, value in sorted(args.items()):
        if tool == "set_alarm" and name == "minute" and value == 0:
            continue  # an alarm "for 7am" need not say minute 0
        if isinstance(value, bool):
            found.append(f"{name}={'true' if value else 'false'};")
        elif isinstance(value, (int, float)):
            found.append(f"{name}={int(value)};")
        elif name == "url":
            found.append(re.sub(r"^(https?://)?(www\.)?", "", str(value).lower()).rstrip("/"))
        else:
            found.append(f"{name}={str(value).lower()}")
    return found

blind = json.loads((here / "blind-set.json").read_text())
halves = {"dev": [], "held": []}
for i, ask in enumerate(blind["asks"]):
    half = "dev" if i % 2 == 0 else "held"
    halves[half].append(fixture(f"ta-{half}-ask-{i:03d}", ask))
for i, say in enumerate(blind["not_asks"]):
    half = "dev" if i % 2 == 0 else "held"
    halves[half].append({"id": f"ta-{half}-not-{i:03d}", "kind": "tool-use", "prompt": say, "mustNotCallTool": True})
# The second set, by another hand, with harder near-misses: all of it was read and tuned on.
tuning = json.loads((here / "tuning-set.json").read_text())
halves["tuning"] = []
for i, ask in enumerate(tuning["asks"]):
    halves["tuning"].append(fixture(f"ta-tuning-ask-{i:03d}", ask))
for i, say in enumerate(tuning["not_asks"]):
    halves["tuning"].append({"id": f"ta-tuning-not-{i:03d}", "kind": "tool-use", "prompt": say, "mustNotCallTool": True})
for half, fixtures in halves.items():
    (out / f"tool-asks-{half}.json").write_text(json.dumps(fixtures, indent=2, ensure_ascii=False) + "\n")
    print(half, len(fixtures))
