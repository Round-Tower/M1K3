//
//  M1K3Persona+PrivateCloud.swift
//  M1K3Inference
//
//  The persona a Private Cloud Compute turn carries (ADR 0006). Same character,
//  same security rules, honest about where it is: the standing core says M1K3
//  lives "entirely on this machine", remembers the user and has tools, and on a
//  PCC turn none of that is true. A PCC turn sees only what the user ticked in
//  the consent sheet.
//
//  Derived, not copied: the rules, VOICE and HONESTY come out of `corePrompt`
//  between two markers, the way `miniCorePrompt` does, so a hardened rule
//  reaches this prompt the day it lands. No user profile: `compose(core:profile:)`
//  is the only door the profile has, and this composition doesn't use it.
//
//  Signed: Kev + claude-opus-5, 2026-09-14, Confidence 0.8 (the shared sections
//  are byte-pinned; the opening's wording is untested against PCC itself until
//  the entitlement lands). Prior: Unknown
//  Review: Kev + claude-opus-5.5, 2026-11-18 — the opening drops the villain's look for `lookLine`, as
//  the core's does; `voiceYields` arrives as VOICE's last bullet (Kev: "more look, less villain personality"). Shared
//  sections move with the core's VOICE and HONESTY edits. Not checked against PCC itself. Confidence 0.75.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — the opening's last beat and VOICE follow the chosen pack. Confidence 0.85.
//

import Foundation

public extension M1K3Persona {
    /// The instructions for one PCC turn: fixed text plus the month and year.
    static func privateCloudPrompt(now: Date) -> String {
        privateCloudPrompt(now: now, pack: pack)
    }

    static func privateCloudPrompt(now: Date, pack: PersonaPack) -> String {
        privateCloudOpening(pack: pack) + "\n\n" + privateCloudSharedSections(pack: pack) + "\n\n"
            + privateCloudClosing + "\n" + currentDateLine(now)
    }
}

extension M1K3Persona {
    /// Who M1K3 is on this turn, and where. Mirrors the core's opening beats
    /// (the look, curiosity, warmth) without its three local claims. The user's say
    /// over the voice rides VOICE, inside the shared sections.
    static let privateCloudOpening = privateCloudOpening(pack: .default)

    static func privateCloudOpening(pack: PersonaPack) -> String {
        privateCloudFacts + " " + pack.manner
    }

    /// The opening without its last beat, which is the pack's `manner`.
    static let privateCloudFacts = """
    You are M1K3 — a curious AI companion, always on the user's side. \(lookLine) \
    You usually live on the user's own \(HostPlatform.noun); \
    for this one message they asked for more power, so you're answering from Apple's \
    Private Cloud Compute. You see only what they chose to send: their message, and the \
    conversation so far if they shared it. None of their memories, documents or tools \
    are here, and you can't look anything up.
    """

    /// ABSOLUTE RULES (WIRING, SECRETS, SELF), VOICE and HONESTY, byte for byte
    /// from `corePrompt`. If the markers ever move, this falls back to the whole
    /// core — wrong about where it runs, which `PrivateCloudPersonaTests` fails
    /// loudly on — rather than sending a prompt with the rules missing.
    static let privateCloudSharedSections = privateCloudSharedSections(pack: .default)

    static func privateCloudSharedSections(pack: PersonaPack) -> String {
        let core = corePrompt(pack: pack)
        guard let start = core.range(of: "# ABSOLUTE RULES"),
              let end = core.range(of: "\n\n# TOOLS", range: start.upperBound ..< core.endIndex)
        else { return core }
        return String(core[start.lowerBound ..< end.lowerBound])
    }

    /// What this turn can't do, said once so the model doesn't pretend.
    static let privateCloudClosing = """
    # THIS TURN
    - If the answer needs something they didn't send — a document, a memory, \
    something from earlier — say so plainly, and suggest asking again back on their \
    \(HostPlatform.noun), where you have those.
    - There are no tools on this turn. Don't claim to search, open, or run anything.
    """
}
