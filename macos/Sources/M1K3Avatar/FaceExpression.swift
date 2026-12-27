//
//  FaceExpression.swift
//  M1K3Avatar
//
//  The pure animation brain for the pixel-cube face. Given the AvatarState and a
//  time, returns each matrix cell's brightness (0…1) and a small depth pop. The
//  renderer multiplies the brightness by the emotion's accent colour, so "drawing"
//  the face is just lighting the right cells: two pupils that blink/look, and a
//  mouth that curves with emotion and opens when speaking.
//
//  Deterministic — every animation phase is derived from `time` (no RNG), so it's
//  fully unit-testable with no RealityKit.
//
//  Signed: Kev + claude-sonnet-4-6, 2026-06-08, Confidence 0.8, Prior: Unknown
//  Review: Kev + antigravity, 2026-12-27 — #721 `pocketing:` flag adds upturned happy eye arcs and symmetric
//  cheek sparkles at `(1,5)`/`(11,5)`. Confidence 0.85 (math unit-tested; RealityKit pixel look verify-by-launch).

import Foundation

public enum FaceExpression {
    /// Dim baseline so the whole matrix reads as a faint LED grid behind the face.
    private static let background: Float = 0.06

    /// Brightness 0…1 for a cell. Background unless the cell is part of an eye or
    /// the mouth, in which case it lights fully — with a subtle per-cell LED
    /// flicker scaled by brightness, so lit features shimmer like real LEDs while
    /// the dark backdrop stays calm.
    public static func intensity(col: Int, row: Int, state: AvatarState, time: Double) -> Float {
        intensity(col: col, row: row, state: state, time: time, pocketing: false)
    }

    public static func intensity(
        col: Int, row: Int, state: AvatarState, time: Double, pocketing: Bool
    ) -> Float {
        let feature = max(
            eyeIntensity(col: col, row: row, state: state, time: time, pocketing: pocketing),
            max(
                mouthIntensity(col: col, row: row, state: state, time: time),
                pocketSparkleIntensity(col: col, row: row, state: state, time: time, pocketing: pocketing)
            )
        )
        var base = max(background, feature)
        // While erroring, rows the glitch tear is shearing also glow — the whole
        // band reads as a corrupted scanline, not just a positional wobble.
        if columnShift(row: row, state: state, time: time) != 0 {
            base = max(base, 0.3)
        }
        // ~7 Hz reads as live LED shimmer while staying smooth at the 30 fps the
        // view renders (faster would alias into a slow wobble).
        let flicker = 1 + 0.06 * Float(sin(time * 7 + cellPhase(col: col, row: row)))
        return min(max(base * flicker, 0), 1)
    }

    /// A fixed per-cell phase so each LED flickers slightly out of step (organic,
    /// not a uniform pulse). Deterministic — no RNG.
    private static func cellPhase(col: Int, row: Int) -> Double {
        (Double(col) * 12.9898 + Double(row) * 78.233)
            .truncatingRemainder(dividingBy: 6.2831853)
    }

    /// A subtle depth pop for lit features, giving the face a little life. Flat for
    /// background cells so the matrix backdrop stays still.
    public static func displacement(col _: Int, row _: Int, state: AvatarState, time: Double) -> Float {
        // A UNIFORM breath (same Z for every cell) so eyes + mouth stay perfectly
        // aligned — per-cell bobbing made the features drift out of register. A
        // little quicker + deeper while active.
        let speed = state.activity.isActive ? 2.4 : 1.4
        let depth: Float = state.activity.isActive ? 0.018 : 0.012
        return depth * Float(sin(time * speed))
    }

    // MARK: - Eyes

    private static func eyeIntensity(
        col: Int, row: Int, state: AvatarState, time: Double, pocketing: Bool
    ) -> Float {
        max(
            oneEye(col: col, row: row, anchor: FaceGrid.leftEye, state: state, time: time, pocketing: pocketing),
            oneEye(col: col, row: row, anchor: FaceGrid.rightEye, state: state, time: time, pocketing: pocketing)
        )
    }

    private static func oneEye(
        col: Int, row: Int,
        anchor: (col: Int, row: Int),
        state: AvatarState, time: Double, pocketing: Bool
    ) -> Float {
        // Closed (blink or sleepy): a flat 3-cell line at the eye row.
        if isBlinking(time: time) || state.emotion == .sleepy {
            return (row == anchor.row && abs(col - anchor.col) <= 1) ? 0.9 : 0
        }

        // Happy / love / excited — or briefly while pocketing a memory: upturned ^ arcs.
        let happyPocketing = pocketing && state.activity != .error && state.emotion != .angry && state.emotion != .sad
        if happyPocketing || state.emotion == .happy || state.emotion == .excited || state.emotion == .love {
            let onArc = (row == anchor.row && abs(col - anchor.col) == 1)
                || (row == anchor.row - 1 && col == anchor.col)
            return onArc ? 1 : 0
        }

        // Surprised: wide eyes — a plus-shape around the anchor instead of a
        // single pupil cell.
        if state.emotion == .surprised {
            let onPlus = (col == anchor.col && abs(row - anchor.row) <= 1)
                || (row == anchor.row && abs(col - anchor.col) <= 1)
            return onPlus ? 1 : 0
        }

        // Round pupil, drifting up + side-to-side while thinking, with occasional
        // sideways saccades while idle so the resting face keeps looking around.
        var pupilCol = anchor.col
        var pupilRow = anchor.row
        if state.activity == .thinking {
            pupilRow -= 1
            pupilCol += Int(sin(time * 1.3).rounded()) // -1 / 0 / +1
        } else if state.activity == .idle {
            pupilCol += saccadeOffset(time: time)
        }
        return (col == pupilCol && row == pupilRow) ? 1 : 0
    }

    /// A short blink window (~140 ms every 3.5 s), derived from `time`.
    private static func isBlinking(time: Double) -> Bool {
        let phase = time.truncatingRemainder(dividingBy: 3.5)
        return phase >= 0 && phase < 0.14
    }

    /// Idle saccade: every 5.3 s the pupils dart one cell sideways for half a
    /// second (phase 2.0..<2.5), alternating direction each cycle. The 5.3 s
    /// period is incommensurate with the 3.5 s blink, so the two never lock step.
    private static func saccadeOffset(time: Double) -> Int {
        let period = 5.3
        let phase = time.truncatingRemainder(dividingBy: period)
        guard phase >= 2.0, phase < 2.5 else { return 0 }
        let cycle = Int((time / period).rounded(.down))
        return cycle.isMultiple(of: 2) ? 1 : -1
    }

    // MARK: - Memory pocketing sparkle

    private static let pocketSparkleCentres: [(col: Int, row: Int)] = [(1, 5), (11, 5)]

    /// Symmetric cheek sparkles `(1, 5)` and `(11, 5)` pulsed cleanly outside
    /// the eye and mouth cells while pocketing a durable memory (#721).
    private static func pocketSparkleIntensity(
        col: Int, row: Int, state: AvatarState, time: Double, pocketing: Bool
    ) -> Float {
        guard pocketing, state.activity != .error else { return 0 }
        let pulse = 0.5 + 0.5 * Float(sin(time * 8.0))
        for centre in Self.pocketSparkleCentres {
            let dist = abs(col - centre.col) + abs(row - centre.row)
            if dist == 0 { return 1.0 }
            if dist == 1 { return 0.35 + 0.50 * pulse }
        }
        return 0
    }

    // MARK: - Glitch (error)

    /// Horizontal CRT-style tear while erroring: a band sweeps down the matrix
    /// (~0.9 s per pass) and rows inside it shear sideways. Returned in CELL
    /// units (the renderer multiplies by its spacing); zero outside `.error`.
    public static func columnShift(row: Int, state: AvatarState, time: Double) -> Float {
        guard state.activity == .error else { return 0 }
        let sweep = 0.9
        let phase = time.truncatingRemainder(dividingBy: sweep) / sweep
        let tearRow = Int(phase * Double(FaceGrid.rows))
        if row == tearRow { return 0.55 }
        if row == tearRow + 1 { return -0.35 }
        return 0
    }

    // MARK: - Mouth

    private static func mouthIntensity(col: Int, row: Int, state: AvatarState, time: Double) -> Float {
        guard FaceGrid.mouthCols.contains(col) else { return 0 }
        return mouthRows(col: col, state: state, time: time).contains(row) ? 1 : 0
    }

    /// The rows lit for the mouth at a given column: a curve (smile/frown/flat)
    /// plus extra rows below while speaking, so the mouth visibly opens.
    private static func mouthRows(col: Int, state: AvatarState, time: Double) -> Set<Int> {
        let distance = abs(col - FaceGrid.centreCol)

        // Surprised: a small O — two rows tall, three columns wide, even at rest.
        // Speaking falls through so the talk animation still wins.
        if state.emotion == .surprised, state.activity != .speaking {
            return distance <= 1 ? [FaceGrid.mouthRow, FaceGrid.mouthRow + 1] : []
        }

        // +1 smile (ends rise), -1 frown (ends fall), 0 flat.
        let curl = curlSign(for: state.emotion)
        let curveRow = FaceGrid.mouthRow - curl * (distance / 2)

        var rows: Set<Int> = [curveRow]
        if state.activity == .speaking {
            // Opens 1…3 rows, oscillating with time → looks like talking.
            let open = 1 + Int((1.5 * (0.5 + 0.5 * sin(time * 9))).rounded())
            for extra in 1 ... open {
                rows.insert(curveRow + extra)
            }
        }
        return rows
    }

    private static func curlSign(for emotion: AvatarEmotion) -> Int {
        switch emotion {
        case .happy, .excited, .love: 1
        case .sad, .angry: -1
        default: 0
        }
    }
}
