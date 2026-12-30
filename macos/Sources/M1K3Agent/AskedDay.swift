//
//  AskedDay.swift
//  M1K3Agent
//
//  Set around a tool's run when the question is about a day ("tonight", "last match", "on Thursday"): the date it is asked
//  on. A web search then says which day each piece of a page belongs to (`PageDays`). It rides the task, because the tool
//  is handed only the search words, and those often lose the day.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85. Prior: none (new file).

import Foundation

public enum AskedDay {
    @TaskLocal public static var today: Date?

    /// The days the question names, counted from `today` (tomorrow is 1), and what to call each on the page where its usual
    /// name won't do: told "(this Saturday)", Lil still said there was nothing on "this weekend". Empty for "next" and
    /// "last". A piece of a page with one of them in it is worth reading before one without.
    @TaskLocal public static var days: [Int: String?] = [:]

    /// The question asks for the next one (1) or the last one (-1) and names no day: the page's own dates say which that is.
    @TaskLocal public static var towards: Int?
}
