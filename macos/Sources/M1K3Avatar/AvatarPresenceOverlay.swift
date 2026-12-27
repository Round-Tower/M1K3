//
//  AvatarPresenceOverlay.swift
//  M1K3Avatar
//
//  Lightweight visual overlays shared across Mac, iOS, and visionOS avatar
//  surfaces (#721): a low-CPU glyph swarm while a visitor (MCP / Brain at Home)
//  is active, and a transient caption pill when M1K3 pockets a fact from the
//  user's own conversation. Zero timers or work while neither is active (#720).
//
//  Signed: Kev + antigravity, 2026-12-27, Confidence 0.85 (pure composition
//  over tested models; on-screen visual layout verify-by-launch in QA_2_0.md).
//  Prior: Unknown
//

import SwiftUI

public struct AvatarPresenceOverlay: View {
    public let controller: AvatarController
    public var accent: Color = .accentColor
    public var paused: Bool = false
    public var showsPocketCaption: Bool = true

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        controller: AvatarController,
        accent: Color = .accentColor,
        paused: Bool = false,
        showsPocketCaption: Bool = true
    ) {
        self.controller = controller
        self.accent = accent
        self.paused = paused
        self.showsPocketCaption = showsPocketCaption
    }

    public var body: some View {
        ZStack {
            if controller.hasActiveVisitor {
                VisitorSwarmOverlay(
                    visit: controller.visitorPresence,
                    accent: accent,
                    paused: paused || reduceMotion
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .trailing)
                .padding(.trailing, 18)
                .transition(.opacity)
            }

            if showsPocketCaption, let caption = controller.pocketBeat?.visibleCaption {
                MemoryPocketPill(caption: caption, accent: accent)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                    .padding(.top, 14)
                    .padding(.horizontal, 18)
                    .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .allowsHitTesting(false)
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.28), value: controller.hasActiveVisitor)
        .animation(reduceMotion ? nil : .spring(response: 0.35, dampingFraction: 0.85), value: controller.pocketBeat)
    }
}

private struct VisitorSwarmOverlay: View {
    let visit: VisitorVisitState
    let accent: Color
    let paused: Bool

    @State private var clockStart = Date()

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 15.0, paused: paused)) { context in
            let elapsed = paused ? 0 : context.date.timeIntervalSince(clockStart)
            let motes = VisitorSwarm.motes(seed: visit.seed, time: elapsed, count: 8)
            VStack(spacing: 6) {
                ZStack {
                    Circle()
                        .strokeBorder(accent.opacity(0.24), lineWidth: 1)
                        .frame(width: 58, height: 58)
                    ForEach(motes, id: \.index) { mote in
                        Text(verbatim: String(mote.glyph))
                            .font(.system(size: 11, weight: .medium, design: .monospaced))
                            .foregroundStyle(accent.opacity(mote.opacity))
                            .scaleEffect(mote.scale)
                            .offset(x: mote.x * 24, y: mote.y * 24)
                    }
                }
                .frame(width: 68, height: 68)

                if let clientLabel = visit.clientLabel {
                    Text(verbatim: clientLabel)
                        .font(.caption2.monospaced())
                        .lineLimit(1)
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(.ultraThinMaterial, in: Capsule())
                }
            }
            .accessibilityHidden(true)
        }
    }
}

private struct MemoryPocketPill: View {
    let caption: String
    let accent: Color

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "bookmark.fill")
                .font(.caption2)
                .foregroundStyle(accent)
            Text("Remembered: \(caption)", bundle: .module)
                .font(.caption.weight(.medium))
                .lineLimit(1)
                .truncationMode(.tail)
                .foregroundStyle(.primary)
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 5)
        .background(.ultraThinMaterial, in: Capsule())
        .overlay(Capsule().strokeBorder(accent.opacity(0.28), lineWidth: 0.75))
        .accessibilityHidden(true)
    }
}
