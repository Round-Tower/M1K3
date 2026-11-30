//
//  MeteredPathWatch.swift
//  M1K3iOS
//
//  Is the download on mobile data, or in Low Data Mode? One NWPathMonitor, started lazily with `shared` and read
//  only while a brain downloads, so the chat can say "On mobile data. Wi-Fi is faster." (#919). The mapping is
//  `DownloadPathNote` (pure, tested); updates flow through one AsyncStream and one consumer so two quick changes
//  apply in order (the NetworkPathWatch pattern). Its own monitor: one per concern.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.7 (verify-on-device: the Simulator follows the Mac's
//  network, so cellular needs a phone). Prior: Unknown (new file).
//

import M1K3Inference
import Network
import Observation

@MainActor
@Observable
final class MeteredPathWatch {
    static let shared = MeteredPathWatch()

    private(set) var note: DownloadPathNote = .none

    @ObservationIgnored private var monitor: NWPathMonitor?
    @ObservationIgnored private var consumer: Task<Void, Never>?

    private init() {
        let (updates, continuation) = AsyncStream.makeStream(of: DownloadPathNote.self, bufferingPolicy: .unbounded)
        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { path in
            continuation.yield(DownloadPathNote(isExpensive: path.isExpensive, isConstrained: path.isConstrained))
        }
        continuation.onTermination = { _ in monitor.cancel() }
        monitor.start(queue: DispatchQueue(label: "app.m1k3.metered-path-watch"))
        self.monitor = monitor
        consumer = Task { @MainActor [weak self] in
            for await note in updates {
                guard let self else { return }
                self.note = note
            }
        }
    }
}
