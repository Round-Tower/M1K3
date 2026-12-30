//
//  OwnBody.swift
//  M1K3App
//
//  A part of a big screen that changes often, given a body of its own. Shared by the Mac and the phone.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9. Prior: written inside the phone's ChatScreen.swift
//  (Kev + claude-opus-5-6, 2026-12-27) and moved here when the Mac needed it for the message box.
//

import SwiftUI

/// Runs `content` as a view's own body, so what it reads re-describes this view and not the one it was written in.
struct OwnBody<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        content()
    }
}
