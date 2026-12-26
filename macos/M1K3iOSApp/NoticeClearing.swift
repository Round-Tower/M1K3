//
//  NoticeClearing.swift
//  M1K3iOS
//
//  Takes M1K3's own notifications back (delivered, and pending). Both calls look instant and are not: each is a
//  synchronous message to the system's notification service, which returns when the service answers. The phone does
//  this every time the app comes to the front, so on the main thread a slow service froze the launch: past 10 s in a
//  new Simulator (sampled 2026-12-26, `UserNoticeNotifier.clearDelivered` under
//  `__NSXPCCONNECTION_IS_WAITING_FOR_A_SYNCHRONOUS_REPLY__`). Shipped since 1.5.0 (#860). Callers still wait for
//  it, so a clear never overtakes the notice posted after it; only the main thread is let go.
//
//  Signed: claude-opus-5-6, 2026-12-26, Confidence 0.8 (the freeze and its end were sampled in the Simulator;
//  whether it explains the "didn't close cleanly" reports is unproven). Prior: none (new file).
//

#if os(iOS)
    import UserNotifications

    enum NoticeClearing {
        static func clear(_ identifier: String) async {
            await Task.detached(priority: .userInitiated) {
                let center = UNUserNotificationCenter.current()
                center.removeDeliveredNotifications(withIdentifiers: [identifier])
                center.removePendingNotificationRequests(withIdentifiers: [identifier])
            }.value
        }
    }
#endif
