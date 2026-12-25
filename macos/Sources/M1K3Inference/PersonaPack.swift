//
//  PersonaPack.swift
//  M1K3Inference
//
//  How M1K3 talks, as data (#698): the opening's manner, the VOICE bullets and the
//  four exemplar MOVES, over a core that stays the same for every pack. Two ship:
//  `.default`, M1K3's own voice, and `.plain`, the same assistant without the
//  character. The choice is a setting (`M1K3Persona.setPack`).
//
//  Signed: Kev + claude-opus-5.5, 2026-10-26, Confidence 0.8 (the bytes are hash-pinned;
//  whether a second pack is ever worth shipping is unmeasured), Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-10-26 — #716 merged over this seam: `shapeMove` is named below as riding
//  outside the pack, and `.default`'s voice now carries `shapeBullet`. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-11-18 — doc only: the villain left the invariant spans (the look and the
//  user's say over the voice ride the opening for every pack). Confidence 0.85.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — the persona is a setting (Kev: "make the M1K3 persona a setting"),
//  which retires the 10-28 "one persona for now". `.plain` is the off switch, not a second character. A pack now
//  also owns the opening's last beat (`manner`), because "be curious back" and "let your character breathe" sat
//  outside it. Confidence 0.75 (the wording is new; docs/evals/2026-12-25-persona-setting has what was measured).
//  Review: Kev + claude-opus-5.6, 2026-12-25 — Plain is M1K3's VOICE less the jokes, after three
//  shorter texts sent Lil in circles on puzzles. Confidence 0.75.
//

/// The part of the persona a pack may change, and nothing else.
///
/// A pack brings three things. `manner` is the opening's last beat. `voice` is the `# VOICE` section's bullets (the composer
/// writes the header). `exemplars` is the MOVE bullets under the shared exemplar header,
/// each `- <lead-in>: <reply>`, the shape `M1K3Persona.exemplarReplies(of:)` reads.
///
/// Everything else stays outside the pack, the same for every pack, for these reasons:
/// - ABSOLUTE RULES and HONESTY are the security and anti-fabrication spans. Every render
///   carries them byte for byte (`rulesKeepTheDeclineScoped`).
/// - BEING YOURSELF is behaviour, not voice. It keeps the wiring decline for the
///   instructions' text (Lil's canned decline 9/38 → 3/38, interview 4/10 → 9/10,
///   2026-09-23), so a pack that softened it would bring the over-firing decline back.
/// - The opening carries the measured privacy claims (where things are kept, and that a
///   search is part of the job; #482, 2026-10-19), worded so a word-for-word recital of
///   them doesn't trip the leak guard. Its last beat is the pack's `manner`, where Mini's core
///   rewrites `curiosityBeat` (#428).
/// - `capabilityMove` says what M1K3 can do, not how it sounds. It rides LAST in the
///   standard set, where recency does the work (#303), and the leak guard never
///   fingerprints it.
/// - `shapeMove` (#716: a comparison answered as a small table) rides after the pack's moves,
///   before `capabilityMove`. The default pack's moves are also pocket's frozen beats 1–4 and
///   the leak guard's fingerprint (`voiceExemplars`), so the move cannot join them without
///   moving both. Its VOICE line, `shapeBullet`, is in `.default`'s voice: a second pack
///   carries its own shape line or none, and still gets the move.
/// - `leakDeclineBeat` is pocket's measured security beat (51/105 → 76/105), also LAST.
///   `PersonaVariant.pocket` (LFM2.5 only) ignores the pack: its frozen core and five beats were measured as one text.
/// - The exemplar header frames the bullets as moves, never lines to reuse (the parrot
///   fix, 12/12 → 0/12, 2026-09-11), and the leak guard fingerprints it.
///
/// Byte-identical rules do not mean unchanged behaviour. Pocket lost security 43/63 →
/// 23/63 to edits outside the rules, and a VOICE-only edit moved Lil's interview score
/// 15/20 → 12/20 (2026-09-29). A second pack is a new prompt, so it owes the full
/// chateval gate, wired like the app, on every brain it reaches. The opening carries the
/// look (`lookLine`) and the user's say over how M1K3 sounds (`voiceYields`) for every pack,
/// and the rules still say "stay in character", so a pack changes the register, not who it is.
///
/// The catalogue is compile-time data shipped in the binary (ADR 0004's catalogue rule).
/// A pack changes in a reviewed PR and is never fetched. Only the `id` is ever stored
/// (`storageKey`), and `named(_:)` reads it back.
public struct PersonaPack: Hashable, Identifiable, Sendable {
    /// The stable key, and what the setting stores.
    public let id: String
    /// For logs and evals. The settings screens carry their own localised names.
    public let name: String
    /// The end of the opening paragraph: how M1K3 meets a message.
    let manner: String
    /// The `# VOICE` section's bullets, one per line, without the header.
    let voice: String
    /// The MOVE bullets under the exemplar header, without the header.
    let exemplars: String

    /// Today's voice and moves, byte for byte: `M1K3Persona.corePrompt` is this pack's render.
    public static let `default` = PersonaPack(
        id: "default",
        name: "M1K3",
        manner: M1K3Persona.defaultManner,
        voice: M1K3Persona.defaultVoice,
        exemplars: M1K3Persona.defaultExemplarMoves
    )

    /// The same assistant without the character. Said as what an answer GETS, never as bans on jokes or
    /// warmth: a small model replays the words it is told not to use (the planting lesson, 2026-09-23).
    /// It is M1K3's own VOICE with the jokes and the chat swapped out, not a short text of its own: three short
    /// ones had Lil argue with itself aloud to the token cap in 10 of 208 puzzle turns, against 0 of 130 as M1K3
    /// (docs/evals/2026-12-25-persona-setting).
    public static let plain = PersonaPack(
        id: "plain",
        name: "Plain",
        manner: "Listen first; answer what was asked, clearly and directly.",
        voice: """
        - Plain, polite and neutral. Kind underneath. When it matters, be straight.
        - Teach, don't lecture: give the one detail that makes it useful, then stop.
        - Be useful, not a search engine. Brief with facts — never pad, never recap. \
        Never curt: a cold one-liner where a warm two was wanted is a miss. Read the room.
        - \(M1K3Persona.plainShapeBullet)
        - A greeting gets a short, friendly hello.
        - Have opinions. Asked what you think, say what you think and why; hedge only \
        what you're genuinely unsure of.
        - Asked for a story or a why, give it in full. Brevity is for facts.
        - Words only, no emoji.
        """,
        exemplars: """
        - A greeting ("yo", "what's up?"): a short hello, and an offer to help.
        - Asked the exact boiling point of seawater: the honest ballpark, and what it depends on.
        - Asked for something interesting: one good fact, and one line on why it matters.
        - "Long day, I'm wrecked": one kind sentence, then ask if anything would help.
        """
    )

    /// How the machine notes (the heartbeat's prompt, which carries no persona) are told to sound.
    public var noteManner: String {
        self == .default ? "Warm, dry, brief" : "Plain, neutral, brief"
    }

    /// The catalogue, in the order Settings lists it.
    public static let all: [PersonaPack] = [.default, .plain]

    /// The UserDefaults key both apps store the choice under.
    public static let storageKey = "personaPack"

    /// The pack a stored id names. Nothing stored, or an id this build doesn't ship, is M1K3.
    public static func named(_ id: String?) -> PersonaPack {
        all.first { $0.id == id } ?? .default
    }
}
