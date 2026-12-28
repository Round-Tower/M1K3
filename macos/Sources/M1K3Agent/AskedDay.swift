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
}
