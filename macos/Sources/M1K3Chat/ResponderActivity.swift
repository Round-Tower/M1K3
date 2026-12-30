//
//  ResponderActivity.swift
//  M1K3Chat
//
//  What the responder is doing while no tokens are streaming — the cover for
//  the agent loop's silence. The labeler doubles as the privacy surface: a
//  web search always shows its query, so nothing leaves the device invisibly.
//
//  Signed: Kev + claude-fable-5, 2026-06-09, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-4-6, 2026-09-22 — live tool labels for 6 tools that
//  fell through to the raw default; default fallback humanises via displayName.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — `.note(String)` (#697): a line about the turn itself (Cool Head's
//  eased effort), shown as a caption on the answer, never as the in-flight label. Confidence 0.85.
//  Review: Kev + claude-fable-5.2, 2026-11-09 — the look's tag (#768) reads "the camera" in the trace row.
//  Review: claude-opus-5-5, 2026-11-20 — `.deliberating` ("The Tell"): the turn is about to think, so the shell
//  can say one `ThinkAside` line before the quiet. Its label is the plain "Thinking…". Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `.wentToTheWeb`: a web read that came back, for the rule that keeps
//  what the user said before on this device. Shows nothing. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-30 — `traceLabel` says when the web search brought nothing back.
//  Confidence 0.85.

import Foundation

/// A progress signal from the responder, shown on the in-flight message.
public enum ResponderActivity: Sendable, Equatable {
    case retrieving
    case thinking(iteration: Int)
    case usingTool(name: String, argument: String)
    /// A web read came back, with the query or address it was sent. After the fact, unlike `usingTool`, so a search that
    /// failed never says it left (`ToolDispatch.keepingPrivate`). ChatSession keeps it; nothing is shown.
    case wentToTheWeb(query: String)
    /// A line about the turn itself, in M1K3's voice: today only Cool Head's, on the send whose
    /// pressure eased the effort (#697). ChatSession keeps it on the answer (`ChatMessage.turnNote`),
    /// not in the transient label, and never in the text the brain, the replay or speech reads.
    case note(String)
    /// The turn will think before it answers (a speed-tier brain that really thinks, `ThinkingPolicy.shouldThink`
    /// chose to): ChatSession puts one `ThinkAside` line on the answer as a transient caption, said before the quiet.
    case deliberating
}

/// Pure activity → user-facing copy.
public enum ActivityLabeler {
    private static let queryCap = 40

    public static func label(for activity: ResponderActivity) -> String {
        switch activity {
        case .retrieving:
            // Deliberately NOT "…your knowledge": the every-turn RAG phase used
            // to read like the search_knowledge tool, so tool calls looked like
            // they fired on every turn when they hadn't (Kev, 2026-08-16). A
            // self-action verb keeps the phase and the tool distinguishable.
            "Recalling what I know…"
        case .thinking, .deliberating, .wentToTheWeb:
            "Thinking…"
        case let .usingTool(name, argument):
            toolLabel(name: name, argument: argument)
        case let .note(line):
            line
        }
    }

    /// The transcript's persisted provenance line ("Used web search · date &
    /// time") — pinned here rather than composed in the View so the product
    /// string is testable.
    /// `searchMissed`: the web search brought nothing back, so "Used web search" would claim what didn't happen.
    public static func traceLabel(for tools: [String], searchMissed: Bool = false) -> String {
        func used(_ names: [String]) -> String {
            names.map { displayName(forTool: $0) }.joined(separator: " · ")
        }
        guard searchMissed, tools.contains("web_search") else { return "Used " + used(tools) }
        let others = tools.filter { $0 != "web_search" }
        return "Web search brought nothing back" + (others.isEmpty ? "" : " · used " + used(others))
    }

    /// Short noun for a tool in the transcript's persisted trace
    /// ("Used web search · date & time"). Unknown tools humanize
    /// (underscores → spaces) rather than leak snake_case into the UI.
    public static func displayName(forTool name: String) -> String {
        switch name {
        case "web_search": "web search"
        case "search_knowledge": "knowledge search"
        case "fetch_page": "web page"
        case "lookup_fact": "fact lookup"
        case "datetime": "date & time"
        case "system_status": "system status"
        case "delegate_deep": "deep dive"
        case "list_documents": "documents"
        case "get_document": "document"
        case "open_link": "link"
        case "look": "the camera"
        default: name.replacingOccurrences(of: "_", with: " ")
        }
    }

    private static func toolLabel(name: String, argument: String) -> String {
        switch name {
        case "web_search":
            "Searching the web for “\(truncate(argument))”…"
        case "fetch_page":
            "Reading \(URL(string: argument)?.host() ?? "a web page")…"
        case "search_knowledge":
            "Searching your knowledge…"
        case "datetime":
            "Checking the date & time…"
        case "system_status":
            "Checking system status…"
        case "delegate_deep":
            "Starting a deep dive…"
        case "list_documents":
            "Scanning your documents…"
        case "get_document":
            "Opening a document…"
        case "open_link":
            "Opening a link…"
        case "lookup_fact":
            "Looking that up…"
        case "recent_activity":
            "Looking back over the week…"
        default:
            "Using \(displayName(forTool: name))…"
        }
    }

    private static func truncate(_ query: String) -> String {
        guard query.count > queryCap else { return query }
        return query.prefix(queryCap).trimmingCharacters(in: .whitespaces) + "…"
    }
}
