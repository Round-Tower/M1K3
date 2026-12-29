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
//  creature that does not need it (`CompanionStage.suits`). No Tube pass here either: that look keeps the RealityView.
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
        /// A hand is turning the creature: draw at 60.
        var turning = false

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
            let view = StageNSView()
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

        init() {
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
            let rate = StagePace.rate(turning: stage?.turning ?? false)
            if link.preferredFrameRateRange.preferred != rate {
                link.preferredFrameRateRange = CAFrameRateRange(minimum: rate / 2, maximum: rate, preferred: rate)
            }
            link.isPaused = false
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
            if link != nil { draw(after: 0) }
        }

        @objc private func tick(_ link: CADisplayLink) {
            let step = last.map { link.timestamp - $0 } ?? link.duration
            last = link.timestamp
            draw(after: step)
            guard paused else { return }
            framesLeft -= 1
            if framesLeft <= 0 {
                link.isPaused = true
                last = nil
            }
        }

        private func draw(after step: CFTimeInterval) {
            autoreleasepool {
                guard let stage, let drawable = metal.nextDrawable() else { return }
                do {
                    let output = try RealityRenderer.CameraOutput(.singleProjection(colorTexture: drawable.texture))
                    nonisolated(unsafe) let shown = drawable
                    try stage.renderer.updateAndRender(
                        deltaTime: min(step, StagePace.longestStep), cameraOutput: output, onComplete: { _ in shown.present() }
                    )
                } catch {
                    Self.log.error("companion stage: frame failed (\(error.localizedDescription, privacy: .public))")
                    stop()
                }
            }
        }
    }
#endif
