//
//  CompanionSettings.swift
//  M1K3App
//
//  The avatar customization section of Settings — the face IS the product's
//  identity, so choosing it should show it. A LIVE preview (the real
//  AvatarSurface, honest to every knob below it) sits above glass face-cards;
//  the shading picker appears only when a 3D creature is chosen (it means
//  nothing for the pixel face / constellation). Replaces the old trio of plain
//  text Pickers + wall-of-text footer.
//
//  Own file: SettingsView's Form is at the type-checker budget, and the card
//  views are shared vocabulary with the onboarding cards (SelectionRadio).
//
//  Signed: Kev + claude-fable-5, 2026-07-02, Confidence 0.8 (structure compiles
//  + reuses proven pieces; the preview height, card row density and the
//  "Say hi" beat are verify-by-eye at ⌘R). Prior: SettingsView.companionSection
//  (Kev + claude-opus-4-8 lineage).
//  Review: Kev + claude-opus-5-5, 2026-09-23 — the Settings-screen pass: section headers are
//  SettingsHeader (icon + readable title) and caption text is callout, for readability. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the Display picker has two choices (Background, Off) and reads the stored value through AvatarDisplay(persisted:) so a legacy panel shows as Background. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — adds the "Seasonal looks" opt-out toggle. Confidence 0.85.
//  Review: Kev + claude-fable-5.2, 2026-11-12 — adds the "Glow when speaking" opt-out toggle, shown when a creature is chosen. Confidence 0.8.
//  Review: Kev + claude-sonnet-5.5, 2026-10-22 — the toggle's help names Flight Club (copy only; the string is
//  English-only like the rest of this help). Confidence 0.85.
//
//  Review: Kev + claude-fable-5.2, 2026-11-14 — quiet text moves from `.secondary` (measured 3.2–3.7:1 in light mode)
//  to `.readableSecondary` (ReadableSecondary.swift): 5:1 or better in both appearances on the audit's screenshots.
//  Not yet seen by Kev's eye.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — the Skin caption names Tube (the picker lists it from
//  allCases). Copy only.
//  Review: Kev + antigravity, 2026-12-27 — #721 adds `#if DEBUG` "Pocket" and "Visitor" live-preview
//  buttons beside "Say hi" in the Companion preview pane. Confidence 0.85.

import M1K3Avatar
import SwiftUI

struct CompanionSettingsSection: View {
    let env: AppEnvironment

    @AppStorage(AppEnvironment.voiceCompanionKey) private var voiceCompanion = CompanionDefaults.houseCompanion.id
    @AppStorage(AppEnvironment.avatarDisplayKey) private var avatarDisplayRaw = AvatarDisplay.defaultValue.rawValue
    @AppStorage(CompanionDefaults.seasonalLooksKey) private var seasonalLooks = true
    @AppStorage(CompanionDefaults.speakingGlowKey) private var speakingGlow = true
    @AppStorage(AppEnvironment.companionShadingKey) private var companionShading =
        CompanionDefaults.houseShading.rawValue

    /// One selectable face. The creature list self-extends: a new CompanionSpec
    /// with bundled assets appears here with no picker wiring (same isInstalled
    /// filter as ever).
    fileprivate struct FaceChoice: Identifiable {
        let id: String
        let name: String
    }

    private var choices: [FaceChoice] {
        [
            FaceChoice(id: "", name: "Pixel face"),
            FaceChoice(
                id: AppEnvironment.voiceCompanionConstellation,
                name: "Constellation"
            ),
        ] + CompanionSpec.all.filter(CompanionAssets.isInstalled).map {
            FaceChoice(id: $0.id, name: $0.displayName)
        }
    }

    private var creatureChosen: Bool {
        CompanionSpec.named(voiceCompanion) != nil
    }

    var body: some View {
        Section {
            preview
            facePicker

            // Read through `persisted:` so a stored legacy "panel" shows as Background.
            Picker("Display", selection: Binding(
                get: { AvatarDisplay(persisted: avatarDisplayRaw) },
                set: { avatarDisplayRaw = $0.rawValue }
            )) {
                ForEach(AvatarDisplay.allCases) { mode in
                    Text(mode.label).tag(mode)
                }
            }
            caption("A full-window backdrop that recedes while you read or type, or off.")

            // Shading is a property OF a creature's surface — meaningless for
            // the pixel face / constellation, so it only appears when it applies.
            if creatureChosen {
                Picker("Skin", selection: $companionShading) {
                    ForEach(CompanionShadingStyle.allCases) {
                        Text($0.displayName).tag($0.rawValue)
                    }
                }
                caption("Phosphor is a glowing rim that shifts with M1K3's state; "
                    + "Cel toon-bands the creature's own texture; "
                    + "Tube glows like an old television, scanlines and all.")
            }
            Toggle("Seasonal looks", isOn: $seasonalLooks)
                .help("Dress M1K3 up for the occasional holiday — Halloween, and flight colours while you are offline.")
            // The glow is a creature's halo; the pixel face and the constellation have none.
            if creatureChosen {
                Toggle("Glow when speaking", isOn: $speakingGlow)
                    .help("A soft halo around the creature while M1K3's voice is speaking. It holds still when Reduce Motion is on.")
            }
        } header: {
            SettingsHeader("Companion", systemImage: "pawprint")
        } footer: {
            caption("M1K3's face behind the chat and in voice mode. "
                + "The menu-bar mark stays the pixel M either way.")
        }
    }

    /// The live face — the real AvatarSurface, so every choice below updates it
    /// immediately (face, skin, even a mid-conversation emotion). "Say hi" pokes
    /// a beat so the face demonstrably lives; the controller is shared, so the
    /// main window waves along — a feature, not a leak.
    private var preview: some View {
        AvatarSurface(env: env)
            .frame(height: 190)
            .frame(maxWidth: .infinity)
            .clipShape(.rect(cornerRadius: 14))
            .overlay(alignment: .bottomTrailing) {
                HStack(spacing: 8) {
                    #if DEBUG
                        Button("Pocket") { demoPocket() }
                            .buttonStyle(.glass)
                        Button("Visitor") { demoVisitor() }
                            .buttonStyle(.glass)
                    #endif
                    Button("Say hi") { sayHi() }
                        .buttonStyle(.glass)
                }
                .padding(10)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Live preview of the chosen companion face")
    }

    /// A dropdown, not a card row (Kev, 2026-08-06): the creature roster
    /// outgrew the cards and their glyphs were noise — the live preview
    /// above is the picture; the menu only needs names.
    private var facePicker: some View {
        Picker("Face", selection: $voiceCompanion) {
            ForEach(choices) { choice in
                Text(choice.name).tag(choice.id)
            }
        }
        .accessibilityLabel("Companion face")
    }

    private func caption(_ text: String) -> some View {
        Text(text).font(.callout).foregroundStyle(.readableSecondary)
    }

    /// A quick greeting beat on the shared controller, then back to idle —
    /// unless a real activity took over in the meantime (don't stomp a live
    /// thinking/speaking state when the sleep resumes).
    private func sayHi() {
        env.avatar.setEmotion(.excited)
        Task {
            try? await Task.sleep(for: .seconds(1.8))
            if env.avatar.state.activity == .idle {
                env.avatar.resetToIdle()
            }
        }
    }

    #if DEBUG
        private func demoPocket() {
            env.avatar.noteOwnMemoryPocketed(title: "Prefers metric units")
        }

        private func demoVisitor() {
            let token = env.avatar.beginVisit(
                seed: VisitorSwarm.seed(from: "Claude Code"),
                clientLabel: "Claude Code"
            )
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(3.2))
                env.avatar.endVisit(token)
            }
        }
    #endif
}
