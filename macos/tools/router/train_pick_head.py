# /// script
# requires-python = ">=3.11"
# dependencies = ["numpy>=1.26", "scikit-learn>=1.5"]
# ///
"""Train M1K3's quick pick (QuickPick.swift) and write its Swift weights.

    uv run tools/router/train_pick_head.py --app <Release M1K3.app>            # from macos/: train, blind-score, write
    uv run tools/router/train_pick_head.py --app <…> --out /tmp/look.swift     # a look: the shipped weights stay

A softmax over the vector the app embeds every chat turn to (EmbeddingGemma 2, `embedQuery`, 512 wide), read out of the
app itself (M1K3_SELFTEST_QVEC, QueryVectorStage.swift), so the head trains on the bytes it will read. Its own entry
point: train_tool_router.py rewrites the gate and the group head on every run (#631).

Two floors, one for `none` and one for a tool, are the lowest at which the cross-validated picks that would speak are
PRECISION right; `none` must also take no more than WEB_LEAK of the turns that need the web, on the folds and again on the blind rounds
already read (SPENT_ROUNDS) (challenger, 2026-12-25). The folds are grouped by kind and language, so a fold never trains on its own paraphrases. The blind sets
(data/pick_head_blind.json) were written by models that wrote none of the training set, and are scored after the
floors are fixed: once one has been read it is spent (it joins SPENT_ROUNDS), so write a new round to judge by. Through round 5 the labeller was the
model that wrote the training set, and items the two disagreed on were dropped (web ones kept from round 2 on, round 4
aside), so those rounds read high. Round 6 shares no model with the training set. Chateval fixtures and near-copies of them or of the blind set may not train.

Signed: Kev + claude-opus-5-6, 2026-12-25, Confidence 0.8 (the group head's recipe on a better vector; synthetic data).
Prior: none (new file).
Review: Kev + claude-opus-5-6, 2026-12-26 — WEB_LEAK 1% → 0.5%, chosen after blind rounds 1-4 had been read. A
review found round 5 held no second messages, so round 6 was written before the last training. Confidence 0.85.
"""
from __future__ import annotations

import argparse
import base64
import json
import os
import re
import subprocess
import sys
import textwrap
import warnings
from collections import Counter
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
MACOS = HERE.parents[1]
DATA = HERE / "data" / "pick_head_train.json"
BLIND = HERE / "data" / "pick_head_blind.json"
# One real vector per label that spoke right, for the Swift test that pins the label order (QuickPickTests).
CHECK = HERE / "data" / "pick_head_check.json"
OUT = MACOS / "Sources" / "M1K3Chat" / "QuickPickWeights.swift"
PRECISION = 0.98
# The most `none` may take of the turns that need the web: that answer loses its web tools, so the user hears stale news.
WEB_LEAK = 0.005
C = 30.0
WIDTH = 512
# Labels that never speak (QuickPick.tools leaves them out): a web read, anything that acts, a turn it can't settle.
QUIET = ("web", "script", "unsure")
NEAR_COPY = 0.5
# Rounds that have been read can't judge a head any more, so they set the web floor beside the practice folds: the folds
# hold easier web questions than people ask (7 of round 5's 355 got past them, 2026-12-26). The last round judges.
SPENT_ROUNDS = (1, 2, 3, 4, 5)
BLIND_ROUNDS = {
    1: "by a second model",
    2: "by a third, aimed at the web, two asks in one and indirect writes",
    3: "by the third, puzzles that name times, privacy, greetings, writing and web questions that look timeless",
    4: "by the third, the second message of a chat, read without the first",
    5: "by the third, single messages, prices and transport added, written after the web rule was set",
    6: "by a fourth model and labelled by a fifth, second messages, where, calendar, system and two asks in one",
}


def grams(text: str) -> set[str]:
    """Character trigrams with the spaces gone: a near-copy bar that works for languages without word breaks."""
    text = re.sub(r"\s+", "", text.casefold())
    return {text[i : i + 3] for i in range(len(text) - 2)}


def words(text: str) -> set[str]:
    return set(re.findall(r"\w+", text.casefold()))


def near_copies(prompts: list[str], held_out: list[str]) -> list[str]:
    """The prompts too close to a held-out line, by words or by trigrams."""

    def index(read) -> tuple[list[int], dict[str, list[int]]]:
        """Each held-out line's size and, per piece, the lines that hold it: only lines sharing one are compared."""
        sizes, holders = [], {}
        for number, line in enumerate(held_out):
            pieces = read(line)
            sizes.append(len(pieces))
            for piece in pieces:
                holders.setdefault(piece, []).append(number)
        return sizes, holders

    def close(pieces: set[str], sizes: list[int], holders: dict[str, list[int]]) -> bool:
        shared = Counter(number for piece in pieces for number in holders.get(piece, ()))
        return any(n / (len(pieces) + sizes[number] - n) >= NEAR_COPY for number, n in shared.items())

    indexes = [(read, *index(read)) for read in (words, grams)]
    return [p for p in prompts if any(close(read(p), sizes, holders) for read, sizes, holders in indexes)]


def floor_for(probability: np.ndarray, right: np.ndarray, precision: float = PRECISION) -> float:
    """The lowest probability at which the picks at or above it are `precision` right; 2 (unreachable) when none is."""
    for floor in np.unique(probability):
        if right[probability >= floor].mean() >= precision:
            return float(floor)
    return 2.0


def leak_floor(probability: np.ndarray, is_none: np.ndarray, is_web: np.ndarray, leak: float = WEB_LEAK) -> float:
    """The lowest probability at which `none` takes at most `leak` of ALL the web turns, whatever share they are of the
    data: precision alone would let a set with few web turns hide them."""
    lost = np.sort(probability[is_none & is_web])[::-1]
    allowed = int(leak * is_web.sum())
    return 0.0 if len(lost) <= allowed else float(np.nextafter(lost[allowed], 2, dtype=float))


def spoken(top: np.ndarray, confidence: np.ndarray, none_floor: float, tool_floor: float) -> np.ndarray:
    return ~np.isin(top, QUIET) & (confidence >= np.where(top == "none", none_floor, tool_floor))


def render_swift(
    fingerprint: str, labels: list[str], weights: np.ndarray, biases: np.ndarray,
    none_floor: float, tool_floor: float, notes: list[str],
) -> str:
    def row(values: np.ndarray) -> str:
        chunks = [", ".join(f"{v:.6g}" for v in values[i : i + 10]) for i in range(0, len(values), 10)]
        return "[\n            " + ",\n            ".join(chunks) + ",\n        ]"

    header = "\n".join(line for note in notes for line in textwrap.wrap(note, 112, initial_indent="//  ", subsequent_indent="//    "))
    return f"""//
//  QuickPickWeights.swift
//  M1K3Chat
//
//  GENERATED by tools/router/train_pick_head.py; do not edit by hand.
{header}
//

enum QuickPickWeights {{
    /// The vector space the weights were trained in; any other embedder keeps the head quiet.
    static let fingerprint = "{fingerprint}"
    /// Row order of `weights` and `biases`.
    static let labels: [String] = [{", ".join(f'"{label}"' for label in labels)}]
    /// Each the lowest floor at which cross-validated picks were {PRECISION:.0%} right; `none` also has the web rule's.
    static let noneFloor: Float = {none_floor:.6g}
    static let toolFloor: Float = {tool_floor:.6g}
    static let biases: [Float] = [{", ".join(f"{b:.6g}" for b in biases)}]
    static let weights: [[Float]] = [
        {(","+chr(10)+"        ").join(row(w) for w in weights)},
    ]
}}
"""


def parse_vectors(report: str, count: int) -> tuple[str, np.ndarray]:
    """The app's `qvec` lines: the embedder's fingerprint and one L2-normalised row per prompt."""
    fingerprint = re.search(r"qvec: \d+ prompts, (\S+)", report)
    rows = {int(i): np.frombuffer(base64.b64decode(b), "<f4") for i, b in re.findall(r"^qvec (\d+) (\S+)$", report, re.M)}
    if not fingerprint or sorted(rows) != list(range(count)):
        raise ValueError(f"wanted {count} vectors, got {len(rows)}: {report[-300:]}")
    vectors = np.stack([rows[i] for i in range(count)])
    if vectors.shape[1] != WIDTH or not np.isfinite(vectors).all():
        raise ValueError(f"vectors are {vectors.shape}, or not finite")
    return fingerprint[1], vectors / np.linalg.norm(vectors, axis=1, keepdims=True)


def embed(app: Path, prompts: list[str]) -> tuple[str, np.ndarray]:
    env = {**os.environ, "M1K3_SELFTEST": "1", "M1K3_SELFTEST_QVEC": "1", "M1K3_SELFTEST_OUT": "-"}
    run = subprocess.run(
        [app / "Contents" / "MacOS" / "M1K3", "-ApplePersistenceIgnoreState", "YES"],
        input=json.dumps(prompts).encode(), capture_output=True, timeout=600, env=env, check=False,
    )
    return parse_vectors(run.stdout.decode(), len(prompts))


def main(argv: list[str]) -> int:
    from sklearn.linear_model import LogisticRegression
    from sklearn.model_selection import StratifiedGroupKFold, cross_val_predict

    from train_search_head import fixture_prompts, held_out_lines

    warnings.filterwarnings("ignore", category=FutureWarning)
    parser = argparse.ArgumentParser(description="Train the quick pick.")
    parser.add_argument("--app", type=Path, required=True, help="a build with QueryVectorStage")
    parser.add_argument("--out", type=Path, default=OUT)
    args = parser.parse_args(argv)
    items, blind = (json.loads(path.read_text())["items"] for path in (DATA, BLIND))
    copies = near_copies([i["prompt"] for i in items], fixture_prompts() + held_out_lines() + [i["prompt"] for i in blind])
    if copies:
        print(f"✗ {len(copies)} training prompts are near-copies of a held-out line: {copies[:5]}", file=sys.stderr)
        return 1
    fingerprint, vectors = embed(args.app.expanduser(), [i["prompt"] for i in items + blind])
    x, held = vectors[: len(items)], vectors[len(items) :]
    truth, want = (np.array([i["label"] for i in rows]) for rows in (items, blind))
    labels = np.unique(truth)
    model = LogisticRegression(C=C, max_iter=5000, class_weight="balanced")
    groups = [f"{i['family']}/{i['lang']}" for i in items]
    cv = np.mean([
        cross_val_predict(model, x, truth, groups=groups, method="predict_proba", n_jobs=5,
                          cv=StratifiedGroupKFold(5, shuffle=True, random_state=seed))
        for seed in range(3)
    ], axis=0)
    top, confidence = labels[cv.argmax(1)], cv.max(1)
    none, tool = top == "none", ~np.isin(top, ("none", *QUIET))
    floors = [floor_for(confidence[mask], (top == truth)[mask]) for mask in (none, tool)]
    floors[0] = max(floors[0], leak_floor(confidence, none, truth == "web"))
    model.fit(x, truth)
    read = model.predict_proba(held)
    blind_top, blind_confidence = labels[read.argmax(1)], read.max(1)
    spent = np.array([i["round"] in SPENT_ROUNDS for i in blind])
    floors[0] = max(floors[0], leak_floor(blind_confidence[spent], (blind_top == "none")[spent], (want == "web")[spent]))
    says = spoken(top, confidence, *floors)
    blind_says = spoken(blind_top, blind_confidence, *floors)
    notes = [
        f"Trained on {len(items)} synthetic prompts in ten languages (tools/router/data/pick_head_train.json).",
        f"Cross-validated: speaks on {says.sum()} of {len(items)}, {(top == truth)[says].sum()} right.",
    ]
    notes.append("The head alone, before QuickPick.swift's word guards. Rounds "
                 f"{SPENT_ROUNDS[0]}-{SPENT_ROUNDS[-1]} have been read and set the web floor; the last is the judge:")
    rounds = np.array([i["round"] for i in blind])
    disputed = np.array([i.get("disputed", False) for i in blind])
    for number, what in BLIND_ROUNDS.items():
        side = blind_says & (rounds == number)
        web = (rounds == number) & (want == "web")
        lost = side & web & (blind_top == "none")
        notes.append(f"Blind {number}, {what}: speaks on {side.sum()} of {(rounds == number).sum()}, "
                     f"{(blind_top == want)[side].sum()} right; of {web.sum()} web questions, {lost.sum()} read as none "
                     f"({(lost & disputed).sum()} disputed) and {(side & web & ~lost).sum()} as a tool.")
    args.out.write_text(render_swift(fingerprint, list(labels), model.coef_, model.intercept_, *floors, notes))
    if args.out == OUT:
        checks = []
        for label in labels:
            hits = np.flatnonzero(blind_says & (blind_top == label) & (want == label))
            if len(hits):
                best = hits[blind_confidence[hits].argmax()]
                checks.append({"prompt": blind[best]["prompt"], "label": str(label),
                               "vector": [round(float(v), 4) for v in held[best]]})
        CHECK.write_text(json.dumps(checks, ensure_ascii=False, separators=(",", ":")).replace('{"prompt"', '\n{"prompt"') + "\n")
    print("\n".join(notes), f"\nfloors: none {floors[0]:.3f}, tool {floors[1]:.3f} → {args.out}")
    english = np.array([i["lang"] == "English" for i in blind])
    print("  blind, wanted     asked  spoke  wrong   (English, then the other nine languages)")
    for label in labels:
        cells = [
            f"{(rows := (want == label) & side).sum():6} {(rows & blind_says).sum():6} {(rows & blind_says & (blind_top != label)).sum():6}"
            for side in (english, ~english)
        ]
        print(f"  {label:12}{'   |'.join(cells)}")
    for i in np.flatnonzero(blind_says & (blind_top != want)):
        print(f"  WRONG {want[i]} → {blind_top[i]} {blind_confidence[i]:.3f}  {blind[i]['prompt'][:110]}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
