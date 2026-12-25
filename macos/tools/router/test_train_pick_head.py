"""The quick pick's trainer: the floors, who may speak, the near-copy bar, the app's vector lines, the Swift it writes,
and that the committed data keeps the test sets out.

Signed: Kev + claude-opus-5-6, 2026-12-25, Confidence 0.85. Prior: none (new file).
"""
import base64
import json

import numpy as np
import pytest

import train_pick_head as pick
from train_search_head import fixture_prompts, held_out_lines


def test_floor_is_the_lowest_that_holds_the_precision():
    p = np.array([0.5, 0.6, 0.7, 0.8])
    assert pick.floor_for(p, np.array([False, True, True, True])) == 0.6
    assert pick.floor_for(p, np.array([True, True, True, False])) == 2.0
    assert pick.floor_for(np.array([]), np.array([], dtype=bool)) == 2.0


def test_none_may_take_only_its_share_of_the_web_turns():
    p = np.array([0.99, 0.95, 0.9, 0.85, 0.99])
    none = np.array([True, True, True, True, False])
    web = np.array([True, True, True, False, True])
    assert pick.leak_floor(p, none, web, leak=0) > 0.99
    assert 0.95 < pick.leak_floor(p, none, web, leak=0.25) < 0.951
    assert pick.leak_floor(p, none, web, leak=1) == 0


def test_quiet_labels_never_speak_and_each_kind_has_its_floor():
    top = np.array(["none", "none", "datetime", "datetime", "web", "script", "unsure"])
    confidence = np.array([0.85, 0.7, 0.85, 0.95, 1, 1, 1])
    assert pick.spoken(top, confidence, 0.8, 0.9).tolist() == [True, False, False, True, False, False, False]


def test_near_copies_are_caught_by_words_and_without_word_breaks():
    held = ["What time is it right now?", "今何時ですか"]
    assert pick.near_copies(["what time is it now", "今何時ですか？", "Tell me a joke"], held) == ["what time is it now", "今何時ですか？"]


def line(index, values):
    return f"qvec {index} {base64.b64encode(np.array(values, '<f4').tobytes()).decode()}"


def test_vectors_come_back_in_order_and_normalised(monkeypatch):
    monkeypatch.setattr(pick, "WIDTH", 2)
    report = "\n".join(["• qvec: 2 prompts, mlx/x/d2", line(1, [0, 2]), line(0, [3, 4]), "qvec done: 2"])
    fingerprint, vectors = pick.parse_vectors(report, 2)
    assert fingerprint == "mlx/x/d2"
    assert np.allclose(vectors, [[0.6, 0.8], [0, 1]])
    with pytest.raises(ValueError):
        pick.parse_vectors(report, 3)


def test_the_swift_names_its_space_and_carries_every_row():
    swift = pick.render_swift("mlx/x", ["none", "web"], np.eye(2), np.array([0.5, -1]), 0.8, 0.9, ["note"])
    assert 'static let fingerprint = "mlx/x"' in swift
    assert 'static let labels: [String] = ["none", "web"]' in swift
    assert "noneFloor: Float = 0.8\n" in swift and "toolFloor: Float = 0.9\n" in swift
    assert "biases: [Float] = [0.5, -1]" in swift
    assert "1, 0" in swift and "0, 1" in swift


def test_the_committed_data_is_labelled_and_keeps_every_test_set_out():
    # Chateval fixtures and rig lines added later count too: a fixture that lands on a training line fails here.
    train, blind = (json.loads(path.read_text())["items"] for path in (pick.DATA, pick.BLIND))
    assert {i["label"] for i in train} == {i["label"] for i in blind}
    assert set(pick.QUIET) < {i["label"] for i in train}
    held_out = fixture_prompts() + held_out_lines() + [i["prompt"] for i in blind]
    assert pick.near_copies([i["prompt"] for i in train], held_out) == []
