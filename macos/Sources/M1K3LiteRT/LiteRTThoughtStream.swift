//
//  LiteRTThoughtStream.swift
//  M1K3LiteRT
//
//  LiteRT-LM lifts a Gemma 4 thought out of the token stream into a separate "thought"
//  channel. M1K3's MLX gemma-4 path streams the raw markers instead
//  (`<|channel>thought … <channel|>`), which ReasoningSplit and ThinkStreamGate already
//  read. This puts the markers back, in order, so nothing downstream can tell the two
//  engines apart.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.85. Prior: Unknown (new file).

import Foundation

public struct LiteRTThoughtStream: Sendable {
    public static let open = "<|channel>thought\n"
    public static let close = "<channel|>"

    private var inThought = false

    public init() {}

    /// One streamed chunk: its thought-channel delta (if any) and its text delta.
    /// Returns what to emit inline. A chunk's thought is emitted before its text.
    public mutating func feed(text: String, thought: String?) -> String {
        var out = ""
        if let thought, !thought.isEmpty {
            if !inThought {
                out += Self.open
                inThought = true
            }
            out += thought
        }
        if !text.isEmpty {
            if inThought {
                out += Self.close
                inThought = false
            }
            out += text
        }
        return out
    }

    /// The stream ended: a thought still open is closed, so the reply after it is never
    /// read as more thought.
    public mutating func finish() -> String {
        guard inThought else { return "" }
        inThought = false
        return Self.close
    }
}
