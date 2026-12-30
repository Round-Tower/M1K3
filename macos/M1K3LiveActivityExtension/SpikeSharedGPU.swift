//
//  SpikeSharedGPU.swift
//  M1K3LiveActivityExtension (also compiled into M1K3iOS: see project.yml)
//
//  SPIKE (branch spike/widget-face, never lands as is): the background-GPU test, shared by the app and the widget
//  extension so a WIDGET BUTTON can run it. Apple's rule: a widget button's action runs in the widget extension
//  unless it is a `LiveActivityIntent` (or a few others), in which case the system performs it in the APP's
//  process. `SpikeWidgetGPUIntent` is one, so a tap on the widget is a zero-setup way to ask: may the app use the
//  GPU while it is not in front? The report says which process ran it and what each of three tries got.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.3 (a spike; compile-checked only), Prior: none.
//

import AppIntents
import Foundation
#if canImport(FoundationModels)
    import FoundationModels
#endif
import Metal
import os

enum SpikeReport {
    /// Appends to Documents/spike-background-gpu.txt in THIS process's container, and to the log.
    static func append(_ report: String) {
        Logger(subsystem: "app.m1k3", category: "spike").notice("spike background gpu:\n\(report, privacy: .public)")
        if let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
            let url = documents.appendingPathComponent("spike-background-gpu.txt")
            let old = (try? String(contentsOf: url, encoding: .utf8)) ?? ""
            try? (old + report + "\n\n").write(to: url, atomically: true, encoding: .utf8)
        }
    }
}

/// One short line from Apple's on-device model (Mini), with how long it took, or why it could not.
enum SpikeMini {
    static func say() async -> String {
        #if canImport(FoundationModels)
            let availability = SystemLanguageModel.default.availability
            guard case .available = availability else { return "unavailable: \(availability)" }
            let started = Date.now
            let answer = await withTaskGroup(of: String?.self) { group in
                group.addTask {
                    do {
                        let session = LanguageModelSession(
                            instructions: "You are M1K3, a small friendly pixel face. Reply with one short line, under eight words."
                        )
                        return try await session.respond(to: "Someone just poked you. What do you say?").content
                    } catch {
                        return "error: \(error)"
                    }
                }
                group.addTask {
                    try? await Task.sleep(for: .seconds(12))
                    return nil
                }
                let first = await group.next() ?? nil
                group.cancelAll()
                return first ?? "no reply in 12 s"
            }
            return String(format: "%@ (%.1f s)", answer, Date.now.timeIntervalSince(started))
        #else
            return "FoundationModels is not in this SDK"
        #endif
    }
}

enum SpikeMetal {
    /// `count` buffer copies on the GPU, half a second apart; returns "ok n/count" plus the first error seen.
    static func passes(_ count: Int, onPass: (Int) -> Void = { _ in }) async -> String {
        guard let device = MTLCreateSystemDefaultDevice(), let queue = device.makeCommandQueue() else {
            return "no Metal device"
        }
        let length = 1 << 20
        guard let source = device.makeBuffer(length: length, options: .storageModePrivate),
              let target = device.makeBuffer(length: length, options: .storageModePrivate)
        else { return "no buffers" }
        var completed = 0
        var firstError: String?
        for pass in 1 ... count {
            guard let buffer = queue.makeCommandBuffer(), let blit = buffer.makeBlitCommandEncoder() else {
                firstError = firstError ?? "no command buffer"
                continue
            }
            blit.copy(from: source, sourceOffset: 0, to: target, destinationOffset: 0, size: length)
            blit.endEncoding()
            await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
                buffer.addCompletedHandler { _ in done.resume() }
                buffer.commit()
            }
            if buffer.status == .completed {
                completed += 1
            } else if firstError == nil {
                firstError = "status \(buffer.status.rawValue): \(buffer.error?.localizedDescription ?? "no error text")"
            }
            onPass(pass)
            try? await Task.sleep(for: .milliseconds(500))
        }
        return "ok \(completed)/\(count)" + (firstError.map { " first error: \($0)" } ?? "")
    }
}

@available(iOS 27.0, *)
extension LongRunningIntent {
    /// The same Metal work three ways; writes the report to this process's Documents and the log, and returns it.
    func spikeGPUReport(source: String) async -> String {
        var lines: [String] = []
        let process = ProcessInfo.processInfo.processName
        let bundle = Bundle.main.bundleIdentifier ?? "?"
        lines.append("run \(Date.now.formatted(.iso8601)) from=\(source) process=\(process) bundle=\(bundle)")
        lines.append(await SpikeEnv.describe())
        lines.append("bare: " + (await SpikeMetal.passes(6)))
        do {
            let plain = try await performBackgroundTask {
                progress.totalUnitCount = 6
                return await SpikeMetal.passes(6) { progress.completedUnitCount = Int64($0) }
            }
            lines.append("task(no options): " + plain)
        } catch {
            lines.append("task(no options): threw \(error)")
        }
        do {
            let gpu = try await performBackgroundTask(options: .requiresGPU) {
                progress.totalUnitCount = 6
                return await SpikeMetal.passes(6) { progress.completedUnitCount = Int64($0) }
            }
            lines.append("task(requiresGPU): " + gpu)
        } catch {
            lines.append("task(requiresGPU): threw \(error)")
        }
        lines.append("mini: " + (await SpikeMini.say()))
        let report = lines.joined(separator: "\n")
        SpikeReport.append(report)
        return report
    }
}

/// The widget's button. A Live Activity intent, so the system performs it in the app's process, not the widget's.
@available(iOS 27.0, *)
struct SpikeWidgetGPUIntent: LiveActivityIntent, LongRunningIntent {
    static let title: LocalizedStringResource = "Spike: GPU from the widget"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        _ = await spikeGPUReport(source: "widget button")
        return .result()
    }
}
