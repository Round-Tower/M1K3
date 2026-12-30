//
//  SpikeBackgroundGPUIntent.swift
//  M1K3iOSApp
//
//  SPIKE (branch spike/widget-face, never lands as is): the Shortcuts door to the background-GPU test (the widget
//  button is the other, in SpikeSharedGPU.swift), and what only the app can say about itself.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.3 (a spike; compile-checked only), Prior: none.
//

#if os(iOS)
    import AppIntents
    import BackgroundTasks
    import Foundation
    import UIKit

    enum SpikeEnv {
        static func describe() async -> String {
            let state = await MainActor.run { UIApplication.shared.applicationState.rawValue }
            let gpu = BGTaskScheduler.supportedResources.contains(.gpu)
            return "appState=\(state) (0 active, 1 inactive, 2 background) supportedResources.gpu=\(gpu)"
        }
    }

    /// The control: the same Metal work when the app is simply sent to the background, with no intent running.
    /// If this is refused while the widget's tap is allowed, the tap really is a door.
    @MainActor
    enum SpikeBackgroundControl {
        private static var installed = false

        static func install() {
            guard !installed else { return }
            installed = true
            NotificationCenter.default.addObserver(
                forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main
            ) { _ in
                Task { @MainActor in
                    let token = UIApplication.shared.beginBackgroundTask(withName: "spike-control")
                    try? await Task.sleep(for: .seconds(4))
                    let env = await SpikeEnv.describe()
                    let passes = await SpikeMetal.passes(6)
                    let mini = await SpikeMini.say()
                    SpikeReport.append(
                        "run \(Date.now.formatted(.iso8601)) from=plain background (no intent)\n\(env)\nbare: \(passes)\nmini: \(mini)"
                    )
                    UIApplication.shared.endBackgroundTask(token)
                }
            }
        }
    }

    @available(iOS 27.0, *)
    struct SpikeBackgroundGPUIntent: LongRunningIntent {
        static let title: LocalizedStringResource = "Spike: background GPU"
        static let description = IntentDescription("Spike only. Tries GPU work while M1K3 is not in front and reports what iOS allowed.")
        static let supportedModes: IntentModes = .background

        func perform() async throws -> some IntentResult & ProvidesDialog {
            let report = await spikeGPUReport(source: "shortcut")
            return .result(dialog: IntentDialog(stringLiteral: report))
        }
    }
#endif
