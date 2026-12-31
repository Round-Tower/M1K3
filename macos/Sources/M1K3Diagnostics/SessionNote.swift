//
//  SessionNote.swift
//  M1K3Diagnostics
//
//  What M1K3 was last doing, kept beside the session's mark (`SessionGuard`). The snag report used to say only
//  that a session didn't close cleanly. Seven of the eight reports by 2026-12-26 came with no answer to "what
//  were you doing?", no crash line and no device, and the Organizer had no crash to match. So the app writes
//  down its own half: the activity, the brain, the memory free, and any memory warning, which is what separates
//  a memory kill (never reported as a crash) from the rest. Fixed words and numbers only: no field here can
//  hold anything the user typed or said.
//
//  Signed: claude-opus-5-6, 2026-12-26, Confidence 0.85 (pure, TDD-pinned; the shells' wiring is
//  verify-by-launch). Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — `localBrain` and `stamp`, what the phone's Lil crash breaker reads.
//  Neither goes into the snag report. Confidence 0.8.
//

import Foundation

/// What the app is doing right now, as the shell sees it.
public struct SessionMoment: Codable, Sendable, Equatable {
    public enum Activity: String, Codable, Sendable {
        case startingUp, idle, downloadingBrain, loadingBrain, longTask, answering

        /// The riskiest thing under way is the one named.
        public init(answering: Bool, longTask: Bool = false, downloading: Bool, loading: Bool) {
            self = answering ? .answering : longTask ? .longTask
                : downloading ? .downloadingBrain : loading ? .loadingBrain : .idle
        }
    }

    /// The MLX brain this device is loading or holds, and what it is doing with it (`LocalBrainCrashBreaker`).
    public struct LocalBrainUse: Codable, Sendable, Equatable {
        /// The tier's stored raw value ("lil").
        public var tier: String
        public var loading: Bool
        /// A chat answer is being made on this device (not Private Cloud or Home).
        public var answering: Bool

        /// M1K3's own voice is being loaded beside the brain: GPU memory that no evaluation counter sees. Optional, so a
        /// note from an earlier build still reads.
        public var voiceLoading: Bool?

        public init(tier: String, loading: Bool, answering: Bool, voiceLoading: Bool? = nil) {
            self.tier = tier
            self.loading = loading
            self.answering = answering
            self.voiceLoading = voiceLoading
        }
    }

    public var activity: Activity
    public var inVoiceMode: Bool
    /// The brain answering the chat, by display name; nil until the shell has restored one.
    public var brain: String?
    /// Nil on the Mac, on Mini and in notes from earlier versions.
    public var localBrain: LocalBrainUse?

    public init(activity: Activity, inVoiceMode: Bool, brain: String?, localBrain: LocalBrainUse? = nil) {
        self.activity = activity
        self.inVoiceMode = inVoiceMode
        self.brain = brain
        self.localBrain = localBrain
    }

    /// The local brain, and the Private Cloud pick beside it. Never the pick alone: voice, attachments and a cloud
    /// that isn't ready all answer on the device while the pick stands.
    public static func brainLabel(_ local: String, privateCloudPicked: Bool) -> String {
        privateCloudPicked ? "\(local) (Private Cloud Compute picked)" : local
    }

    /// Before the shell is built.
    public static let startingUp = SessionMoment(activity: .startingUp, inVoiceMode: false, brain: nil)
}

/// The last moment a session wrote down.
public struct SessionNote: Codable, Sendable, Equatable {
    public var moment: SessionMoment
    /// When that moment began.
    public var since: Date
    /// Memory the system would still give the app, when it was last read: a change of moment, a model starting or
    /// stopping, or a warning. Nil where it isn't told (Mac).
    public var freeMemoryMB: Int?
    /// Memory warnings since the app last came to the front.
    public var memoryWarnings: Int
    /// A brain was running on this device's GPU, whatever asked for it. Not Mini on Apple Intelligence, nor speech: a load's warm-up, a title and a menu-bar ask are not
    /// chat answers, and crash like one.
    public var modelRunning: Bool
    /// The app build and system that wrote the note ("900|27.2"); a different one at the next launch means an
    /// update came between.
    public var stamp: String?

    /// Whether this note says anything about memory (the report's preamble promises only what is there).
    public var saysMemory: Bool {
        freeMemoryMB != nil || memoryWarnings > 0
    }

    public init(
        moment: SessionMoment, since: Date, freeMemoryMB: Int? = nil, memoryWarnings: Int = 0,
        modelRunning: Bool = false
    ) {
        self.moment = moment
        self.since = since
        self.freeMemoryMB = freeMemoryMB
        self.memoryWarnings = memoryWarnings
        self.modelRunning = modelRunning
    }
}

/// "iPhone17,1", "Mac14,2": the model, never the device's name or an identifier of this one device.
public enum DeviceModel {
    public static let identifier: String = {
        #if os(macOS)
            let key = "hw.model"
        #else
            let key = "hw.machine"
        #endif
        var size = 0
        guard sysctlbyname(key, nil, &size, nil, 0) == 0, size > 1 else { return "unknown model" }
        var buffer = [UInt8](repeating: 0, count: size)
        guard sysctlbyname(key, &buffer, &size, nil, 0) == 0 else { return "unknown model" }
        return String(decoding: buffer.prefix { $0 != 0 }, as: UTF8.self)
    }()
}
