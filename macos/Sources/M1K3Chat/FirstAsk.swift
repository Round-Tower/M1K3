//
//  FirstAsk.swift
//  M1K3Chat
//
//  The one question a blank first chat offers. Activation is the measured problem (#919: about one install in
//  five comes back the next day, and the first session is about a minute and a half), and the blank chat after
//  onboarding gave a newcomer nothing to try: a face and an empty box.
//
//  Why one, and why this one. The starter chips were removed on 2026-11-18 (#866) because a chip built from a
//  memory title was sent as the person's own words and M1K3 answered it back oddly. So this is not a row of chips
//  and nothing here is generated: it is one fixed question, the likeliest first question there is, and the one
//  the app has measured longest (`ChatEvalFixtures`' chat-capabilities, `ChatCurve`, and `SelfQueryGate`'s
//  capability probe, which keeps the answer on the persona). It is offered once, to someone who has just
//  finished first run, and it is gone the moment the chat has a message.
//
//  All of that measuring is of the ENGLISH question. In German, French, Spanish and Brazilian Portuguese the
//  button shows and sends the translated question, which the capability probe (an English matcher) does not
//  see: it takes the ordinary chat path, like any typed question. On a first run there are no documents for
//  retrieval to answer from, which is the case the probe exists for; the translated forms are unmeasured.
//
//  The shell owns the flag (`pendingKey`, set when onboarding ends) and the localised title; the question that
//  is sent is the title the person saw, so they are never shown one thing and quoted another.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.7 (the rules are pinned by FirstAskTests; whether one
//  offered question moves day-one retention is unmeasured, and is the reason it exists). Prior: none (new file).
//  Open: the Mac's first chat does not offer it yet (its greeting card has the file drop instead).
//  Open: the translated question is unmeasured on every brain (a QA_2_0.md check asks for a look in German).
//

import Foundation

public enum FirstAsk {
    /// The question, in English. The shell shows and sends its localised form.
    public static let english = "What can you do?"

    /// UserDefaults: true from the end of first-run onboarding until the chat has a message.
    public static let pendingKey = "firstAskPending"

    /// Whether the blank chat shows the question.
    /// - Parameters:
    ///   - pending: first run just ended and nothing has been sent since.
    ///   - hasMessages: the chat on screen already has a message.
    ///   - draftIsEmpty: the person has typed nothing of their own.
    ///   - canAnswer: a brain on this device is ready and none is answering, so a tap sends at once. The shell
    ///     passes false when the send would go to Private Cloud (that first message needs its own yes) and where
    ///     the screen has no room for the button.
    public static func isOffered(pending: Bool, hasMessages: Bool, draftIsEmpty: Bool, canAnswer: Bool) -> Bool {
        pending && !hasMessages && draftIsEmpty && canAnswer
    }
}
