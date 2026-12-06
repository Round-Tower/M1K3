//
//  TubeEffect.swift
//  M1K3App
//
//  The Tube skin's screen pass: a RealityKit `PostProcessEffect` (iOS 26 / macOS 26) that the
//  companion's RealityView runs on every frame it renders. It takes the bright parts of the frame
//  at quarter resolution (Tube.metal `tubeBright`), blurs them (MPSImageGaussianBlur), and adds the
//  glow back over the frame greyed to one phosphor, with a faint lit glass, the flicker and the
//  power-on sweep (`tubeComposite`). The numbers are `TubeLook`'s (M1K3Avatar, tested); the
//  scanlines stay the SwiftUI CRTOverlay's. Android draws the same look with Filament's bloom
//  and its own CrtOverlay.
//
//  A pass that writes nothing leaves the frame blank, so anything that can't run (no metallib,
//  no pipeline, no encoder) copies the frame through untouched.
//
//  macOS and iOS only: visionOS has no `renderingEffects` on its RealityView content.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.6 (builds; the look, its cost per frame and
//  the alpha over the backdrop are verify-by-launch on the iPhone and Mac). Prior: none (new file).
//  Review: Kev + claude-opus-5.5, 2026-12-06 — Kev: the Settings preview "just doesn't seem to update" from
//  Tube. RealityKit calls `prepare` only on the first effect a view sets; a replacement went without
//  pipelines and passed frames through. `encode` now builds from the frame's device when `prepare`
//  never came, and the compiled kernels are cached per GPU (TubePipelines), so a re-set is cheap.
//  The layout check is a precondition. Confidence 0.85: a five-second on/off flip on the Mac logged
//  "pass ready" on every set and the frames alternate; the iPhone preview is Kev's check.
//

import M1K3Avatar
import Metal
import MetalPerformanceShaders
import os
import RealityKit

struct TubeEffect: PostProcessEffect {
    let look: TubeLook
    private let renderer = TubeRenderer()

    mutating func prepare(for device: any MTLDevice) {
        renderer.prepare(device: device, look: look)
    }

    mutating func postProcess(context: borrowing PostProcessEffectContext<any MTLCommandBuffer>) {
        renderer.encode(
            commandBuffer: context.commandBuffer,
            source: context.sourceColorTexture,
            target: context.targetColorTexture,
            time: context.time,
            look: look
        )
    }
}

/// Mirrors `TubeUniforms` in Tube.metal field for field: six 4-byte scalars, 24 bytes.
private struct TubeUniforms {
    var bloomStrength: Float
    var bloomThreshold: Float
    var brightness: Float
    var reveal: Float
    var glassGlow: Float
    var monochrome: UInt32
}

/// The compiled kernels, one pair per GPU for the app's life. Compiling is the slow part of a set,
/// and a view that switches skins sets a new effect each time.
private final class TubePipelines: @unchecked Sendable {
    static let shared = TubePipelines()

    private let lock = NSLock()
    private var byDevice: [UInt64: (any MTLComputePipelineState, any MTLComputePipelineState)] = [:]

    /// The bright and composite pipelines for `device`, compiled on first ask. Throws when the
    /// kernels are missing or don't compile; nothing half-built is cached.
    func pair(for device: any MTLDevice) throws -> (any MTLComputePipelineState, any MTLComputePipelineState) {
        try lock.withLock {
            if let made = byDevice[device.registryID] { return made }
            let library = try device.makeDefaultLibrary(bundle: .main)
            guard let brightFn = library.makeFunction(name: "tubeBright"),
                  let compositeFn = library.makeFunction(name: "tubeComposite")
            else { throw TubeKernelsMissing() }
            let made = try (
                device.makeComputePipelineState(function: brightFn),
                device.makeComputePipelineState(function: compositeFn)
            )
            byDevice[device.registryID] = made
            return made
        }
    }
}

private struct TubeKernelsMissing: LocalizedError {
    var errorDescription: String? {
        "kernels missing from default.metallib"
    }
}

/// The pass's GPU state. Each set of the effect makes a new one. RealityKit calls `prepare` on
/// the first effect a view sets, but NOT on one that replaces it (measured on the Mac,
/// 2026-12-06: Off → Tube in a live Settings preview logged "no pipeline" and passed frames
/// through), so `encode` builds from the frame's own device when `prepare` never came.
/// The lock is for RealityKit calling those from different threads.
private final class TubeRenderer: @unchecked Sendable {
    private static let log = Logger(subsystem: "app.m1k3", category: "phosphor")

    private let lock = NSLock()
    private var bright: (any MTLComputePipelineState)?
    private var composite: (any MTLComputePipelineState)?
    private var blur: MPSImageGaussianBlur?
    private var brightTexture: (any MTLTexture)?
    private var glowTexture: (any MTLTexture)?
    /// The GPU the state above was built for (or a build failed on), so a failure is tried once,
    /// not every frame, and a new GPU starts clean.
    private var builtFor: UInt64?
    /// The power-on sweep's clock, in the scene's time.
    private var clock = TubePowerOnClock()
    /// The last fallback reason logged, so each new reason is logged once, not every frame.
    private var loggedFallback: String?

    func prepare(device: any MTLDevice, look: TubeLook) {
        lock.withLock { build(device: device, look: look) }
    }

    /// Call with the lock held.
    private func build(device: any MTLDevice, look: TubeLook) {
        // The kernels read this layout; a field added on one side only would shift every one after it.
        precondition(MemoryLayout<TubeUniforms>.stride == 24, "TubeUniforms no longer matches Tube.metal")
        // A new device (or a re-prepare) starts clean: no half-built pipeline pair, no textures
        // that belong to another GPU.
        builtFor = device.registryID
        bright = nil
        composite = nil
        blur = nil
        brightTexture = nil
        glowTexture = nil
        do {
            (bright, composite) = try TubePipelines.shared.pair(for: device)
            let gaussian = MPSImageGaussianBlur(device: device, sigma: look.bloomRadius)
            gaussian.edgeMode = .clamp
            blur = gaussian
            let (bloom, radius) = (look.bloomStrength, look.bloomRadius)
            Self.log.notice("tube: pass ready (bloom \(bloom, privacy: .public), radius \(radius, privacy: .public))")
        } catch {
            Self.log.error("tube: pipeline failed (\(error.localizedDescription, privacy: .public))")
        }
    }

    func encode(
        commandBuffer: any MTLCommandBuffer,
        source: any MTLTexture,
        target: any MTLTexture,
        time: TimeInterval,
        look: TubeLook
    ) {
        lock.lock()
        defer { lock.unlock() }
        if builtFor != commandBuffer.device.registryID {
            build(device: commandBuffer.device, look: look)
        }
        guard let bright, let composite, let blur else {
            passThrough(commandBuffer: commandBuffer, source: source, target: target, why: "no pipeline")
            return
        }
        guard case let (brightTexture, glowTexture)? = textures(for: source, device: commandBuffer.device) else {
            passThrough(commandBuffer: commandBuffer, source: source, target: target, why: "no glow textures")
            return
        }
        let elapsed = clock.elapsed(at: time)
        var uniforms = TubeUniforms(
            bloomStrength: look.bloomStrength,
            bloomThreshold: look.bloomThreshold,
            brightness: look.flicker(at: time),
            reveal: look.powerOn(elapsed: elapsed),
            glassGlow: look.glassGlow,
            monochrome: look.monochrome ? 1 : 0
        )

        guard let first = commandBuffer.makeComputeCommandEncoder() else {
            passThrough(commandBuffer: commandBuffer, source: source, target: target, why: "no encoder")
            return
        }
        first.setComputePipelineState(bright)
        first.setTexture(source, index: 0)
        first.setTexture(brightTexture, index: 1)
        first.setBytes(&uniforms, length: MemoryLayout<TubeUniforms>.stride, index: 0)
        dispatch(first, pipeline: bright, over: brightTexture)
        first.endEncoding()

        blur.encode(commandBuffer: commandBuffer, sourceTexture: brightTexture, destinationTexture: glowTexture)

        guard let second = commandBuffer.makeComputeCommandEncoder() else {
            passThrough(commandBuffer: commandBuffer, source: source, target: target, why: "no encoder")
            return
        }
        second.setComputePipelineState(composite)
        second.setTexture(source, index: 0)
        second.setTexture(glowTexture, index: 1)
        second.setTexture(target, index: 2)
        second.setBytes(&uniforms, length: MemoryLayout<TubeUniforms>.stride, index: 0)
        dispatch(second, pipeline: composite, over: target)
        second.endEncoding()
    }

    /// The quarter-resolution bright and glow textures, remade when the frame changes size.
    private func textures(for source: any MTLTexture, device: any MTLDevice) -> (any MTLTexture, any MTLTexture)? {
        let width = max(1, source.width / 4)
        let height = max(1, source.height / 4)
        if let brightTexture, let glowTexture, brightTexture.width == width, brightTexture.height == height {
            return (brightTexture, glowTexture)
        }
        let descriptor = MTLTextureDescriptor.texture2DDescriptor(
            pixelFormat: .rgba16Float, width: width, height: height, mipmapped: false
        )
        descriptor.usage = [.shaderRead, .shaderWrite]
        descriptor.storageMode = .private
        guard let made = device.makeTexture(descriptor: descriptor),
              let glow = device.makeTexture(descriptor: descriptor)
        else { return nil }
        brightTexture = made
        glowTexture = glow
        return (made, glow)
    }

    private func dispatch(
        _ encoder: any MTLComputeCommandEncoder, pipeline: any MTLComputePipelineState, over texture: any MTLTexture
    ) {
        let width = pipeline.threadExecutionWidth
        let height = max(1, pipeline.maxTotalThreadsPerThreadgroup / width)
        encoder.dispatchThreads(
            MTLSize(width: texture.width, height: texture.height, depth: 1),
            threadsPerThreadgroup: MTLSize(width: width, height: height, depth: 1)
        )
    }

    /// The frame as RealityKit drew it: the pass must always write the target.
    /// A blit copies only between textures of one format and size; if RealityKit ever hands over
    /// two that differ, nothing can be written here, and the reason is logged.
    private func passThrough(
        commandBuffer: any MTLCommandBuffer, source: any MTLTexture, target: any MTLTexture, why: String
    ) {
        let copyable = source.pixelFormat == target.pixelFormat
            && source.width == target.width && source.height == target.height
            && source.sampleCount == target.sampleCount
        let reason = copyable ? why : "\(why); source and target differ, frame not copied"
        if loggedFallback != reason {
            loggedFallback = reason
            Self.log.error("tube: pass unavailable (\(reason, privacy: .public)), frames pass through")
        }
        guard copyable, let blit = commandBuffer.makeBlitCommandEncoder() else { return }
        blit.copy(from: source, to: target)
        blit.endEncoding()
    }
}
