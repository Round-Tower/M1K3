//
//  CompanionStage.swift
//  M1K3App
//
//  The companion drawn at M1K3's own pace. A `RealityView` draws at the display's full rate whatever it is asked (120 times
//  a second on a ProMotion Mac; `ARView.__preferredFrameRate` and pausing both do nothing), on the main thread, beside the
//  typing and the streaming answer. A `RealityRenderer` draws when it is told to: 30 a second for a creature sitting behind
//  a chat, 60 while a hand is turning it, and nothing at all once a parked one has settled.
//
//  Measured on an M1 Max with the Phosphor Fox in a 1280×800 window (Release, 2026-12-29): RealityView 120 fps at 33% CPU, 21%
//  of the main thread; this at 30 fps, 8% and 5%.
//
//  It lights nothing by itself: a RealityView adds Apple's own soft room light, and this does not, so it is only for a
//  creature that does not need it (`StagePace.suits`). No Tube pass here either: that look keeps the RealityView.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.6 (measured in a probe; the look beside glass, resizing and a second
//  screen are verify-by-launch). Prior: none (new file).
//

#if os(macOS)
    import AppKit
    import M1K3Avatar
    import Metal
    import os
    import QuartzCore
    import RealityKit
    import SwiftUI

    /// Where the companion view puts its entities, and how it asks to be told about each frame.
    @MainActor
    final class CompanionStage {
        fileprivate let renderer: RealityRenderer
        /// Asked before every frame, because a turn ends on its own, some seconds after the hand has gone.
        var turning: () -> Bool = { false }
        /// Nothing to draw, and nowhere to draw it from, until the scaffold is in.
        fileprivate var hasCamera: Bool {
            renderer.activeCamera != nil
        }

        fileprivate init() throws {
            renderer = try RealityRenderer()
            renderer.cameraSettings.colorBackground = .color(CGColor(gray: 0, alpha: 0))
        }

        func add(_ entity: Entity) {
            renderer.entities.append(entity)
            if entity is PerspectiveCamera { renderer.activeCamera = entity }
        }

        func onFrame(_ step: @escaping (Float) -> Void) -> EventSubscription {
            renderer.subscribe(to: SceneEvents.Update.self) { step(Float($0.deltaTime)) }
        }
    }

    struct CompanionStageView: NSViewRepresentable {
        /// Parked: a short run of frames for whatever just changed, then none.
        let paused: Bool
        let make: @MainActor (CompanionStage) async -> Void
        let update: @MainActor (CompanionStage) -> Void
        /// This Mac can't draw one: the caller goes back to a RealityView.
        let failed: @MainActor () -> Void

        func makeNSView(context _: Context) -> StageNSView {
            let view = StageNSView(failed: failed)
            if let stage = view.stage {
                Task { await make(stage) }
            } else {
                Task { failed() }
            }
            return view
        }

        func updateNSView(_ view: StageNSView, context _: Context) {
            guard let stage = view.stage else { return }
            update(stage)
            view.pace(paused: paused)
        }

        static func dismantleNSView(_ view: StageNSView, coordinator _: ()) {
            view.stop()
        }
    }

    final class StageNSView: NSView {
        private static let log = Logger(subsystem: "app.m1k3", category: "companion")

        let stage: CompanionStage?
        private let device = MTLCreateSystemDefaultDevice()
        private let metal = CAMetalLayer()
        private var link: CADisplayLink?
        private var last: CFTimeInterval?
        private var paused = false
        private var framesLeft = StagePace.settle
        private let failed: @MainActor () -> Void
        /// Frames in a row that could not be drawn.
        private var misses = 0
        /// Frames the GPU still has. Beside a busy brain it can fall behind, and asking for a third drawable then would hold up
        /// the main thread until one came free.
        private let inFlight = OSAllocatedUnfairLock(initialState: 0)

        init(failed: @escaping @MainActor () -> Void) {
            self.failed = failed
            do {
                stage = try device.map { _ in try CompanionStage() }
            } catch {
                stage = nil
                Self.log.error("companion stage: no renderer (\(error.localizedDescription, privacy: .public))")
            }
            super.init(frame: .zero)
            metal.device = device
            metal.pixelFormat = .bgra8Unorm_srgb
            // A RealityView's colours are the display's wide ones: read as sRGB the same red came out duller (192 for 208).
            metal.colorspace = CGColorSpace(name: CGColorSpace.displayP3)
            metal.isOpaque = false
            metal.contentsGravity = .resizeAspect
            layer = metal
            wantsLayer = true
        }

        @available(*, unavailable)
        required init?(coder _: NSCoder) {
            nil
        }

        /// A backdrop: clicks belong to what is in front of it.
        override func hitTest(_: NSPoint) -> NSView? {
            nil
        }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            stop()
            guard window != nil, stage != nil else { return }
            fitLayer()
            // Follows the view's own screen, and rests while the view can't be seen.
            let link = displayLink(target: self, selector: #selector(tick(_:)))
            link.add(to: .main, forMode: .common)
            self.link = link
            pace(paused: paused)
        }

        override func viewDidChangeBackingProperties() {
            super.viewDidChangeBackingProperties()
            fitLayer()
        }

        override func setFrameSize(_ newSize: NSSize) {
            super.setFrameSize(newSize)
            fitLayer()
        }

        func pace(paused: Bool) {
            self.paused = paused
            framesLeft = StagePace.settle
            guard let link else { return }
            setRate(of: link)
            link.isPaused = false
        }

        private func setRate(of link: CADisplayLink) {
            let rate = StagePace.rate(turning: stage?.turning() ?? false)
            guard link.preferredFrameRateRange.preferred != rate else { return }
            link.preferredFrameRateRange = CAFrameRateRange(minimum: rate / 2, maximum: rate, preferred: rate)
        }

        func stop() {
            link?.invalidate()
            link = nil
            last = nil
        }

        private func fitLayer() {
            let scale = window?.backingScaleFactor ?? 2
            let size = CGSize(width: bounds.width * scale, height: bounds.height * scale)
            guard size.width >= 1, size.height >= 1, metal.drawableSize != size else { return }
            metal.contentsScale = scale
            metal.drawableSize = size
            // The new size at once, not a stretched old frame until the next tick.
            framesLeft = StagePace.settle
            link?.isPaused = false
            if link != nil { _ = draw(after: 0) }
        }

        @objc private func tick(_ link: CADisplayLink) {
            setRate(of: link)
            // From the last frame drawn, so a skipped one is made up for by the next.
            if draw(after: last.map { link.timestamp - $0 } ?? link.duration) { last = link.timestamp }
            guard paused else { return }
            framesLeft -= 1
            if framesLeft <= 0 {
                link.isPaused = true
                last = nil
            }
        }

        /// Whether a frame went to the GPU.
        private func draw(after step: CFTimeInterval) -> Bool {
            guard let stage, stage.hasCamera, inFlight.withLock({ $0 }) < StagePace.framesInFlight else { return false }
            return autoreleasepool {
                guard let drawable = metal.nextDrawable() else { return false }
                do {
                    let output = try RealityRenderer.CameraOutput(.singleProjection(colorTexture: drawable.texture))
                    // Touched again only here, once the GPU has finished with it.
                    nonisolated(unsafe) let shown = drawable
                    let inFlight = inFlight
                    inFlight.withLock { $0 += 1 }
                    do {
                        try stage.renderer.updateAndRender(
                            deltaTime: min(step, StagePace.longestStep), cameraOutput: output,
                            onComplete: { _ in
                                shown.present()
                                inFlight.withLock { $0 -= 1 }
                            }
                        )
                    } catch {
                        inFlight.withLock { $0 -= 1 }
                        throw error
                    }
                    misses = 0
                    return true
                } catch {
                    missed(error)
                    return false
                }
            }
        }

        /// One bad frame is let go; a run of them hands the creature back to a RealityView.
        private func missed(_ error: any Error) {
            misses += 1
            guard misses >= StagePace.missesAllowed else { return }
            Self.log.error("companion stage: giving up (\(error.localizedDescription, privacy: .public))")
            stop()
            failed()
        }
    }
#endif
