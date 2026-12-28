//
//  SharedReading.swift
//  M1K3Inference
//
//  A brain that can read a prompt's long opening once, answer a yes-or-no question about it, and go on to the real
//  answer from the same place. The web check (`LookupCheck`) and the answer after it read the same page text, one after
//  the other: 1.8 s each on Lil (Kev's Mac, 2026-12-28).
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8. Prior: none (new file).

import Foundation

public protocol SharedReading: InferenceProvider {
    /// Reads `shared` and then `question`, in the brain's own persona, and says how much likelier "yes" is than "no" as
    /// the next word (log-odds: above 0 it would say yes). The reading of `shared` is kept for the next generation whose
    /// prompt is `shared`, a blank line and text that opens like `next`.
    ///
    /// Nil when this brain can't, or wasn't measured doing it: ask the slow way.
    func yesOverNo(after shared: String, asking question: String, next: String) async -> Double?

    /// The turn is over: let go of a reading nothing used (a stop, or an answer written some other way).
    func forgetReading()
}
