#!/usr/bin/env swift
//
//  rkprobe_tick.swift — does each USDZ clip actually MOVE in RealityKit?
//
//  Loads each file in a headless RealityRenderer, plays the file's own first
//  animation, steps the renderer, and compares the skinned model's joint
//  transforms before and after. Prints one line per file, `MOVES` or `FROZEN`,
//  plus the clip's duration. Exit 1 if any file is FROZEN or fails to load.
//
//  This is the pipeline README's required gate ("rkprobe --tick"): presence,
//  durations and controller.isValid all passed on files that render frozen
//  (a SkelRoot named `Rig`). The original probe lived in an untracked scratch
//  folder; this is a tracked stand-in for its --tick mode.
//
//  Usage:
//    swift macos/tools/companion-pipeline/rkprobe_tick.swift [--onto <idle.usdz>] <a.usdz> [b.usdz …]
//
//  --onto plays each file's clip on the idle file's mesh, as the app's clip harvest
//  does (CompanionAvatarView), so "from-rest" is how far the clip takes the idle fox.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-05
//  Prior: none (new file). Context: porting the fox's Sit and Lie clips to the
//  Apple apps, the README's gate tool was not on this machine.
//  Confidence: 0.7 — the joint-delta logic is the gate's; whether RealityRenderer
//  stepping matches the app's display-linked updates exactly is assumed.
//

import Foundation
import Metal
import RealityKit

@MainActor
func jointSnapshot(_ root: Entity) -> [Transform] {
    var out: [Transform] = []
    func walk(_ e: Entity) {
        if let m = e as? ModelEntity { out += m.jointTransforms }
        e.children.forEach(walk)
    }
    walk(root)
    return out
}

/// The largest joint move between two snapshots: translation (model units) and turn (degrees).
@MainActor
func maxDelta(_ a: [Transform], _ b: [Transform]) -> (move: Float, degrees: Float) {
    guard a.count == b.count, !a.isEmpty else { return (.infinity, .infinity) }
    var move: Float = 0
    var degrees: Float = 0
    for (x, y) in zip(a, b) {
        move = max(move, simd_length(x.translation - y.translation))
        let dot = min(1, abs(simd_dot(x.rotation.vector, y.rotation.vector)))
        degrees = max(degrees, 2 * acos(dot) * 180 / .pi)
    }
    return (move, degrees)
}

@MainActor
func probe(_ path: String, onto idlePath: String?, renderer: RealityRenderer, target: MTLTexture) async -> Bool {
    let url = URL(fileURLWithPath: path)
    let name = url.lastPathComponent
    do {
        let donor = try await Entity(contentsOf: url)
        // --onto: play this file's clip on the idle file's mesh, as the app's clip harvest does.
        var entity = donor
        if let idlePath { entity = try await Entity(contentsOf: URL(fileURLWithPath: idlePath)) }
        renderer.entities.removeAll()
        renderer.entities.append(entity)
        guard let anim = donor.availableAnimations.first else {
            print("\(name): NO ANIMATION")
            return false
        }
        let output = try RealityRenderer.CameraOutput(.singleProjection(colorTexture: target))
        try renderer.updateAndRender(deltaTime: 0, cameraOutput: output, onComplete: { _ in })
        let before = jointSnapshot(entity)
        entity.playAnimation(anim.repeat())
        // Pose against the unanimated file (how far the clip takes the body), and frame to frame
        // after the first step (whether it keeps moving: a held posture still breathes).
        var fromRest: (move: Float, degrees: Float) = (0, 0)
        var live: Float = 0
        var last: [Transform] = []
        for step in 0 ..< 24 {
            try renderer.updateAndRender(deltaTime: 1.0 / 12.0, cameraOutput: output, onComplete: { _ in })
            let now = jointSnapshot(entity)
            let d = maxDelta(before, now)
            fromRest = (max(fromRest.move, d.move), max(fromRest.degrees, d.degrees))
            if step > 0 { live = max(live, maxDelta(last, now).degrees) }
            last = now
        }
        let moves = live > 0.01 && live.isFinite
        let duration = String(format: "%.3f", anim.definition.duration)
        let rest = String(format: "%.1f° %.2f units", fromRest.degrees, fromRest.move)
        let frame = String(format: "%.2f", live)
        print("\(name): \(moves ? "MOVES" : "FROZEN") joints=\(before.count) duration=\(duration)s "
            + "from-rest \(rest), frame-to-frame up to \(frame)°")
        return moves
    } catch {
        print("\(name): FAILED \(error)")
        return false
    }
}

@MainActor
func main() async -> Int32 {
    var args = Array(CommandLine.arguments.dropFirst()).filter { $0 != "--tick" }
    var onto: String?
    if let i = args.firstIndex(of: "--onto"), i + 1 < args.count {
        onto = args[i + 1]
        args.removeSubrange(i ... i + 1)
    }
    let files = args
    guard !files.isEmpty else {
        print("usage: rkprobe_tick.swift [--onto <idle.usdz>] <a.usdz> [b.usdz …]")
        return 2
    }
    guard let device = MTLCreateSystemDefaultDevice() else {
        print("no Metal device")
        return 2
    }
    let desc = MTLTextureDescriptor.texture2DDescriptor(
        pixelFormat: .bgra8Unorm_srgb, width: 64, height: 64, mipmapped: false
    )
    desc.usage = [.renderTarget, .shaderRead]
    desc.storageMode = .private
    guard let target = device.makeTexture(descriptor: desc) else {
        print("no render target")
        return 2
    }
    do {
        let renderer = try RealityRenderer()
        var ok = true
        for f in files where !(await probe(f, onto: onto, renderer: renderer, target: target)) {
            ok = false
        }
        return ok ? 0 : 1
    } catch {
        print("renderer failed: \(error)")
        return 2
    }
}

exit(await main())
