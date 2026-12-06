//
//  CompanionShadingStyleTests.swift
//  M1K3AvatarTests
//
//  Pins the style→shader-function map (the names must match Phosphor.metal's
//  [[visible]] entry points), the off→baked contract, and which style needs the
//  original texture (cel). The on-screen look is verify-at-⌘R; the routing is not.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-18, Confidence 0.95 (pure map). Prior: Unknown.
//  Review: claude-opus-5-5, 2026-11-19 — localisation: the catalogued display names' English bytes are pinned.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — Tube: no surface shader, a screen pass that rides the pick.
//

@testable import M1K3Avatar
import Testing

struct CompanionShadingStyleTests {
    @Test("off keeps the baked materials — no shader, no texture rebuild")
    func offUsesNoShader() {
        #expect(CompanionShadingStyle.off.shaderFunctionName == nil)
        #expect(CompanionShadingStyle.off.usesShader == false)
        #expect(CompanionShadingStyle.off.usesOriginalTexture == false)
    }

    @Test("each glow style maps to its metallib function name")
    func glowStyleFunctions() {
        #expect(CompanionShadingStyle.phosphor.shaderFunctionName == "phosphorSurface")
        #expect(CompanionShadingStyle.cel.shaderFunctionName == "celSurface")
    }

    @Test("cel adapts the original texture; phosphor does not")
    func textureUse() {
        #expect(CompanionShadingStyle.cel.usesOriginalTexture)
        #expect(CompanionShadingStyle.phosphor.usesOriginalTexture == false)
    }

    @Test("every glow style reports usesShader true")
    func glowStylesUseShader() {
        for style in CompanionShadingStyle.allCases where style != .off && style != .tube {
            #expect(style.usesShader, "\(style.rawValue) should use a shader")
        }
    }

    @Test("tube keeps the baked materials and runs the screen pass; no other style does")
    func tubeIsAScreenPass() {
        #expect(CompanionShadingStyle.tube.shaderFunctionName == nil)
        #expect(CompanionShadingStyle.tube.usesShader == false)
        #expect(CompanionShadingStyle.tube.usesOriginalTexture == false)
        #expect(CompanionShadingStyle.tube.usesTubePass)
        for style in CompanionShadingStyle.allCases where style != .tube {
            #expect(style.usesTubePass == false, "\(style.rawValue)")
        }
    }

    @Test("the tube pass rides the pick, so a season can colour the fox's lattice under it")
    func tubeSurvivesTheSeason() {
        // The costume repaints the fox's lattice (`wearing`); the screen pass is a separate layer and stays on.
        #expect(CompanionShadingStyle.tube.wearing(.halloween, on: .phosphorFox) == .phosphor)
        #expect(CompanionShadingStyle.tube.wearing(nil, on: .phosphorFox) == .tube)
        #expect(CompanionShadingStyle.tube.wearing(.halloween, on: .gecko) == .tube)
    }

    @Test("the view's skin: the paint follows the season, the tube follows the pick")
    func skinResolution() {
        let fox = CompanionShadingStyle.skin(pick: .tube, season: .halloween, on: .phosphorFox)
        #expect(fox.paint == .phosphor)
        #expect(fox.tube)
        let plain = CompanionShadingStyle.skin(pick: .tube, season: nil, on: .gecko)
        #expect(plain.paint == .tube)
        #expect(plain.tube)
        // A season on a non-tube pick never turns the tube on.
        let costumed = CompanionShadingStyle.skin(pick: .off, season: .halloween, on: .phosphorFox)
        #expect(costumed.paint == .phosphor)
        #expect(costumed.tube == false)
    }

    @Test("rawValue round-trips (the @AppStorage persistence contract)")
    func rawValueRoundTrips() {
        for style in CompanionShadingStyle.allCases {
            #expect(CompanionShadingStyle(rawValue: style.rawValue) == style)
        }
    }

    @Test("every style has a non-empty display name")
    func displayNames() {
        for style in CompanionShadingStyle.allCases {
            #expect(!style.displayName.isEmpty)
        }
    }

    @Test("the catalogued display names keep their English bytes")
    func displayNamesEnglishBytes() {
        #expect(CompanionShadingStyle.off.displayName == "Off (textured)")
        #expect(CompanionShadingStyle.phosphor.displayName == "Phosphor")
        #expect(CompanionShadingStyle.cel.displayName == "Cel")
        #expect(CompanionShadingStyle.tube.displayName == "Tube")
    }

    @Test("a season costumes only the Phosphor Fox: the lattice is what it colours, and the others have none")
    func seasonIsFoxOnly() {
        // Kev's iPhone, 2026-10-30: the costume is a rim glow on a near-black body on anything else,
        // which "looks poor". The fox wears it; the others keep their own textures through a season.
        #expect(CompanionShadingStyle.off.wearing(.halloween, on: .phosphorFox) == .phosphor)
        #expect(CompanionShadingStyle.off.wearing(.flightClub, on: .phosphorFox) == .phosphor)
        for spec in CompanionSpec.all where spec != .phosphorFox {
            #expect(CompanionShadingStyle.off.wearing(.halloween, on: spec) == .off, "\(spec.id)")
            #expect(CompanionShadingStyle.cel.wearing(.flightClub, on: spec) == .cel, "\(spec.id)")
        }
    }

    @Test("out of season, the user's pick stands on every companion")
    func outOfSeason() {
        for spec in CompanionSpec.all {
            #expect(CompanionShadingStyle.cel.wearing(nil, on: spec) == .cel, "\(spec.id)")
        }
    }
}
