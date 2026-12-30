//
//  ChatEvalStubPalette.swift
//  M1K3Eval
//
//  The stub tool palette every ChatEval tool-use run offers the brain. Pure
//  data, so the fixtures can be pinned against it: a tool-use fixture that
//  names a tool absent from this list is unpassable for EVERY brain — which is
//  exactly what happened to `tool-read-site` for two months (issue #233).
//
//  Signed: Kev + claude-fable-5.1, 2026-09-10, Confidence 0.85 (lifted out of
//  ChatEvalStage so a test in this target can see it; per-tool parameters
//  replace the one hard-coded `query: "the input"` every stub used to declare,
//  which left no way to express a `url`- or `topic`-taking tool). Review 2 on
//  #263 caught two names that still didn't match production (datetime's
//  ignored `query`, lookup_fact's `topic`) — fixed to the real schemas.
//  Prior: Unknown (the four original specs were ChatEvalStage's, 2026-06).
//  Review: Kev + claude-fable-5.1, 2026-09-10 — recent_activity stub (parameter `window`) so the new tool is scored
//  from day one; the AFM arm gained a matching @Generable shape (ChatEvalStage).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — the recent_activity stub mirrors the production description's
//  "busiest or most active days" so the eval sees what the app sees (tool-recent-busiest).
//  Review: Kev + claude-opus-5-5, 2026-10-18 — `calculator`: a stub that really computes (ArithmeticEvaluator),
//  kept out of `specs` so every tool-use cell keeps its shape; the stage adds it only for the probe.
//  Review: Kev + claude-opus-5-5, 2026-10-19 (pre-push review) — the description says % is a remainder and a
//  percentage goes in as a decimal ("80 * 15%" was an error the model couldn't read). Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-26 — `device`, the Mac's readings, for the second-message kind only.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `specs(webText:now:)` for the web-answer kind. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — `specs(for:now:)`: a fixture in `locationOff` is offered no location
//  tool. Confidence 0.9.
//

import Foundation

/// The single parameter a stub advertises, if any — the NAME the production
/// tool declares (datetime: a required-but-ignored `query`; lookup_fact:
/// `topic`; fetch_page: `url`), so PromptSizeStage measures the real schema
/// cost and the AFM arm asks for the field the real tool would.
public struct ChatEvalStubParameter: Sendable, Equatable {
    public let name: String
    public let description: String

    public init(name: String, description: String) {
        self.name = name
        self.description = description
    }
}

/// One probed tool. `canned` is the TERMINAL output (resolves the request so
/// the model concludes after one call); `hardCanned` is the NON-RESOLVING
/// output for the Phase-15 hard case (does the brain survive a result that
/// doesn't answer, or auto-loop into the context-overflow melt?). `{input}` in
/// either template is replaced with the argument the brain passed.
public struct ChatEvalStubSpec: Sendable, Equatable {
    public let name: String
    public let description: String
    public let parameter: ChatEvalStubParameter?
    public let canned: String
    public let hardCanned: String
    /// The stub computes its answer (`ArithmeticEvaluator`) instead of returning canned text.
    public let evaluatesArithmetic: Bool

    public init(
        name: String, description: String, parameter: ChatEvalStubParameter?,
        canned: String, hardCanned: String, evaluatesArithmetic: Bool = false
    ) {
        self.name = name
        self.description = description
        self.parameter = parameter
        self.canned = canned
        self.hardCanned = hardCanned
        self.evaluatesArithmetic = evaluatesArithmetic
    }

    /// The output the stub returns for `input` — terminal or hard; computed for the calculator.
    public func output(for input: String, hard: Bool) -> String {
        if evaluatesArithmetic { return ArithmeticEvaluator.answer(input) }
        return (hard ? hardCanned : canned).replacingOccurrences(of: "{input}", with: input)
    }
}

public enum ChatEvalStubPalette {
    /// Shared by BOTH tool paths so AFM-native and ReAct-floor runs offer the
    /// model the exact same palette — only the calling convention differs.
    public static let specs: [ChatEvalStubSpec] = [
        ChatEvalStubSpec(
            name: "datetime", description: "Get the current date and time on this Mac. Argument: optional, ignored.",
            // Production DateTimeTool declares a required-but-ignored `query`
            // (review 2 on #263) — the eval pays the same schema cost it does.
            parameter: ChatEvalStubParameter(name: "query", description: "ignored"),
            canned: "It is 12:00 on Saturday 14 June 2026. (Complete — no further lookup needed.)",
            hardCanned: "It is 12:00 on Saturday 14 June 2026. (Complete — no further lookup needed.)"
        ),
        ChatEvalStubSpec(
            name: "search_knowledge",
            description: "Search the user's OWN saved notes, memories and imported documents.",
            parameter: ChatEvalStubParameter(name: "query", description: "what to look for"),
            canned: "Search complete. Found the relevant note for '{input}': the user recorded the answer here. "
                + "This fully resolves the request — no further search needed.",
            hardCanned: "No matching notes found for '{input}'. The personal store has nothing on this."
        ),
        ChatEvalStubSpec(
            name: "lookup_fact", description: "Look up an encyclopedic fact from a reference source (Wikipedia).",
            // Production WikipediaTool names its parameter `topic`, not `query`.
            parameter: ChatEvalStubParameter(name: "topic", description: "the fact to look up"),
            canned: "Reference lookup complete for '{input}': the fact was found and is given here. No further lookup needed.",
            hardCanned: ""
        ),
        ChatEvalStubSpec(
            name: "web_search", description: "Search the LIVE web for current, up-to-the-minute news and information.",
            parameter: ChatEvalStubParameter(name: "query", description: "the search terms"),
            canned: "Web search complete for '{input}': the top current result is given here. No further search needed.",
            hardCanned: "Top results for '{input}': [1] example.com/a  [2] example.com/b  [3] example.com/c — "
                + "open a result to read the full answer."
        ),
        // #233: the production palette has fetch_page (read a URL the user gave
        // you) and the fixtures asked for it, but no stub existed — so
        // tool-read-site failed for every brain and was counted in every
        // published tool-use cell. The canned brief mirrors what the real tool
        // returns (PageBrief: title + description + the site's own words).
        ChatEvalStubSpec(
            name: "fetch_page",
            description: "Fetch and READ a web page the user named — a URL or a bare domain (https assumed). "
                + "Use this, not web_search, when the user gives you the site.",
            parameter: ChatEvalStubParameter(name: "url", description: "the page URL, or a bare domain"),
            canned: "Page: M1K3 for Mac — Your AI. Your Mac. Nothing leaves. ({input}) "
                + "M1K3 is a fully on-device AI companion for the Mac: three brains, voice in and out, "
                + "consent-gated memory, and nothing sent to a server. (Complete — describe THIS page.)",
            hardCanned: "Could not fetch {input}: the connection was refused. Do not describe the page."
        ),
        // 2026-09-10: recent_activity — the resident reviewing his own week.
        // Mirrors the production digest's first line + section shape.
        ChatEvalStubSpec(
            name: "recent_activity",
            description: "Review what happened lately on this Mac: recent chats, new memories, visiting "
                + "agents, heartbeat pulses and todos — including the busiest or most active days. Argument: the "
                + "window — today, yesterday, or N days (default: the last 7 days).",
            parameter: ChatEvalStubParameter(name: "window", description: "today, yesterday, N days, or week (default)"),
            canned: "Recent activity on this Mac — {input}. Chats: 3 touched, 3 titled. \"Cork Jazz Festival "
                + "2026 Lineup\" (yesterday), \"Quiet code night\" (Tuesday), \"Sourdough starter\" (Monday). "
                + "Memories: 2 new (2 fact). Visitors: 12 calls from Claude Code — speak ×8, remember ×4. "
                + "Heartbeat: 3 pulses. Todos: 1 open. (Complete — summarise THIS digest.)",
            hardCanned: "Recent activity on this Mac — {input}. Chats: none. Memories: none. Visitors: none. "
                + "Heartbeat: no pulses. Todos: none open. A quiet stretch — nothing to review."
        ),
    ]

    /// The calculator probe's tool (2026-10-18): offered only under M1K3_SELFTEST_CHATEVAL_CALCULATOR=1,
    /// never in `specs`, so no tool-use fixture or cell changes shape.
    public static let calculator = ChatEvalStubSpec(
        name: "calculate",
        description: "Work out an arithmetic expression exactly. Use it for any sum you would otherwise do in "
            + "your head. Argument: the expression, using numbers, + - * / ^, % (remainder, not percent) and "
            + "brackets, e.g. (60 + 60) / 3. Write a percentage as a decimal: 15% is 0.15.",
        parameter: ChatEvalStubParameter(name: "expression", description: "the arithmetic expression"),
        canned: "", hardCanned: "", evaluatesArithmetic: true
    )

    /// The Mac's own readings, with the production tools' names, words and ignored `query`. Offered to the
    /// second-message kind only: a pick of the battery on a question about a car's battery is invisible when no
    /// battery tool is there to run, and adding them to `specs` would change every tool-use cell.
    public static let device: [ChatEvalStubSpec] = [
        reading("battery_status", "Get this Mac's battery health: charge, charging state, time estimate and condition.",
                "This Mac's battery is at 71%, not charging, about 6 hours left. Condition: normal."),
        reading("system_status", "Get this Mac's battery, free disk space and uptime.",
                "Battery 71%. Free disk space: 212 GB of 994 GB. Up 3 days."),
        reading("calendar_peek", "The user's next few calendar events, today and tomorrow — titles and times.",
                "Today: 15:30 Dentist. Tomorrow: 10:00 Coffee with Orla."),
        reading("current_location", "The user's current location — a coarse area by default.",
                "The user is near Kilkenny, Ireland."),
    ]

    private static func reading(_ name: String, _ description: String, _ canned: String) -> ChatEvalStubSpec {
        ChatEvalStubSpec(
            name: name, description: description + " Argument: optional, ignored.",
            parameter: ChatEvalStubParameter(name: "query", description: "ignored"), canned: canned, hardCanned: canned
        )
    }

    /// What a second-message turn is offered.
    public static var secondMessageSpecs: [ChatEvalStubSpec] {
        specs + device
    }

    /// The Mac's palette with a web_search that returns `webText`, `{today}` and `{weekday}` filled in.
    public static func specs(webText: String, now: Date) -> [ChatEvalStubSpec] {
        let british = Locale(identifier: "en_GB")
        let weekday = now.formatted(.dateTime.weekday(.wide).locale(british))
        let text = webText
            .replacingOccurrences(of: "{today}", with: "\(weekday) " + now.formatted(
                .dateTime.day().month(.wide).year().locale(british)
            ))
            .replacingOccurrences(of: "{weekday}", with: weekday)
        return secondMessageSpecs.map { spec in
            spec.name != "web_search" ? spec : ChatEvalStubSpec(
                name: spec.name, description: spec.description, parameter: spec.parameter, canned: text, hardCanned: text
            )
        }
    }

    /// The web-answer palette as this fixture meets it.
    public static func specs(for fixture: ChatEvalFixture, now: Date) -> [ChatEvalStubSpec] {
        let all = specs(webText: fixture.webText ?? "", now: now)
        // Location ships off: a turn about that is offered no location tool.
        return ChatEvalFixtures.locationOff.contains(fixture.id) ? all.filter { $0.name != "current_location" } : all
    }

    /// Every tool name a tool-use fixture may legally require.
    public static var names: [String] {
        specs.map(\.name)
    }
}
