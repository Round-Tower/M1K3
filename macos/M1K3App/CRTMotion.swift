//
//  CRTMotion.swift
//  M1K3App
//
//  The CRT pass's scanlines and rolling band, played by Core Animation. As a SwiftUI timeline they ticked 30 times a second
//  through the whole window's layout, and Liquid Glass above them was worked out again each time. Handed to the
//  compositor once, they cost M1K3 nothing until the size or the look changes.
//
//  The Mac only: `CRTOverlay` keeps its SwiftUI clock elsewhere until this has been seen on a phone.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.7 (the numbers are CRTOverlay's, `CRTPlan`; the look is
//  verify-by-launch). Prior: CRTOverlay in AvatarView.swift (Kev + claude-fable-5, 2026-06-11).
//

#if os(macOS)
    import AppKit
    import M1K3Avatar
    import QuartzCore
    import SwiftUI

    struct CRTMotion: NSViewRepresentable {
        let lineOpacity: Double
        let bandOpacity: Double
        let paused: Bool

        func makeNSView(context _: Context) -> CRTMotionView {
            CRTMotionView()
        }

        func updateNSView(_ view: CRTMotionView, context _: Context) {
            view.show(lines: lineOpacity, band: bandOpacity, paused: paused)
        }
    }

    final class CRTMotionView: NSView {
        private let lines = CALayer()
        private let band = CAGradientLayer()
        private var lineOpacity = 0.0
        private var bandOpacity = 0.0
        private var paused = false
        private var drawnFor: (size: CGSize, scale: CGFloat, opacity: Double)?

        init() {
            super.init(frame: .zero)
            wantsLayer = true
            layer?.masksToBounds = true
            band.locations = [0, 0.5, 1]
            // A layer that only slides and fades: no implicit fades of its own when it is resized.
            for part in [lines, band] {
                part.actions = ["bounds": NSNull(), "position": NSNull(), "contents": NSNull(), "colors": NSNull()]
                layer?.addSublayer(part)
            }
        }

        @available(*, unavailable)
        required init?(coder _: NSCoder) {
            nil
        }

        override var isFlipped: Bool {
            true
        }

        override func hitTest(_: NSPoint) -> NSView? {
            nil
        }

        func show(lines: Double, band: Double, paused: Bool) {
            if lines != lineOpacity || band != bandOpacity {
                lineOpacity = lines
                bandOpacity = band
                redraw()
            }
            guard paused != self.paused else { return }
            self.paused = paused
            hold(paused)
        }

        override func layout() {
            super.layout()
            redraw()
        }

        override func viewDidChangeBackingProperties() {
            super.viewDidChangeBackingProperties()
            redraw()
        }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            // A layer out of a window loses its animations.
            drawnFor = nil
            redraw()
        }

        private func redraw() {
            let scale = window?.backingScaleFactor ?? 2
            guard window != nil, bounds.width > 0, bounds.height > 0 else { return }
            let white = NSColor.white
            band.colors = [0, bandOpacity, 0].map { white.withAlphaComponent($0).cgColor }
            if let drawnFor, drawnFor.size == bounds.size, drawnFor.scale == scale, drawnFor.opacity == lineOpacity { return }
            drawnFor = (bounds.size, scale, lineOpacity)
            lines.frame = bounds
            lines.contentsScale = scale
            lines.contents = Self.scanlines(height: bounds.height, scale: scale, opacity: lineOpacity)
            // Under a running animation: the band keeps its place through a resize.
            let at = band.presentation()?.value(forKeyPath: "transform.translation.y") as? Double ?? 0
            band.frame = CGRect(x: 0, y: -CRTPlan.bandHeight, width: bounds.width, height: CRTPlan.bandHeight)
            animate(from: at)
        }

        private func animate(from at: Double) {
            let rate = CAFrameRateRange(minimum: 15, maximum: 30, preferred: 30)
            let roll = CABasicAnimation(keyPath: "transform.translation.y")
            roll.fromValue = 0
            roll.toValue = CRTPlan.bandTravel(height: bounds.height)
            roll.duration = CRTPlan.bandSeconds(height: bounds.height)
            roll.repeatCount = .infinity
            roll.timeOffset = at / CRTPlan.bandSpeed
            roll.preferredFrameRateRange = rate
            band.add(roll, forKey: "roll")
            guard lines.animation(forKey: "breath") == nil else { return }
            let breath = CABasicAnimation(keyPath: "opacity")
            breath.fromValue = CRTPlan.faintest
            breath.toValue = 1
            breath.duration = CRTPlan.halfBreath
            breath.autoreverses = true
            breath.repeatCount = .infinity
            breath.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            breath.preferredFrameRateRange = rate
            lines.add(breath, forKey: "breath")
        }

        /// Stop where it is, and carry on from there.
        private func hold(_ held: Bool) {
            for part in [lines, band] {
                if held {
                    let now = part.convertTime(CACurrentMediaTime(), from: nil)
                    part.speed = 0
                    part.timeOffset = now
                } else {
                    let since = part.timeOffset
                    part.speed = 1
                    part.timeOffset = 0
                    part.beginTime = 0
                    part.beginTime = part.convertTime(CACurrentMediaTime(), from: nil) - since
                }
            }
        }

        /// One pixel wide and stretched across: every line is the same from edge to edge.
        private static func scanlines(height: CGFloat, scale: CGFloat, opacity: Double) -> CGImage? {
            let rows = Int((height * scale).rounded(.up))
            guard let context = CGContext(
                data: nil, width: 1, height: rows, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return nil }
            context.translateBy(x: 0, y: CGFloat(rows))
            context.scaleBy(x: 1, y: -scale)
            context.setFillColor(CGColor(gray: 0, alpha: min(1, opacity * (1 + CRTPlan.breathe))))
            let spacing = CRTOverlay.scanlineSpacing(forHeight: height)
            for y in stride(from: 0, to: height, by: spacing) {
                context.fill(CGRect(x: 0, y: y, width: 1, height: 1))
            }
            return context.makeImage()
        }
    }
#endif
