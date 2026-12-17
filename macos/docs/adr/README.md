# Architecture Decision Records — M1K3 (macOS)

Significant architectural decisions for the Mac-native app. New ADRs supersede,
never edit, accepted ones.

| Number | Title | Status | Date |
|--------|-------|--------|------|
| [0001](0001-adopt-languagemodel-protocol-as-conformance-bridge.md) | Adopt the WWDC26 `LanguageModel` protocol as a conformance bridge, not a rebuild | Superseded in part (the bridge was never wired; 0013 proposes its realignment) | 2026-06-14 |
| [0002](0002-pin-and-verify-downloaded-model-weights.md) | Pin and verify downloaded model weights; refuse on mismatch rather than heal | Accepted | 2026-07-21 |
| [0003](0003-okf-as-an-export-format-not-the-memory-model.md) | OKF is an export format, not the memory model | Accepted | 2026-08-30 |
| [0004](0004-brain-catalogue-ships-in-the-binary.md) | The brain catalogue ships in the binary; the site publishes evals the app never reads | Accepted | 2026-09-05 |
| [0005](0005-relicense-to-fsl-organisations-are-the-paid-line.md) | Relicense forward to FSL-1.1-ALv2; humans stay free, organisations are the paid line | Accepted | 2026-09-09 |
| [0006](0006-private-cloud-compute-rung-and-the-private-by-design-posture.md) | Add Private Cloud Compute as an opt-in rung; move the posture from "Nothing leaves" to private by design | Accepted | 2026-09-14 |
| [0007](0007-private-cloud-consent-per-conversation.md) | Private Cloud Compute consent holds for a conversation, not one request | Accepted | 2026-09-26 |
| [0008](0008-mini-routes-plain-chat-around-the-tool-palette.md) | Mini routes plain chat around the tool palette | Accepted | 2026-09-26 |
| [0009](0009-mini-runs-read-only-tools-outside-the-model-loop.md) | Mini runs read-only tools outside the model loop | Accepted | 2026-09-26 |
| [0010](0010-private-cloud-is-a-brain-pick-that-holds.md) | Private Cloud Compute is a brain you pick, and the pick holds | Accepted | 2026-10-01 |
| [0011](0011-private-cloud-compute-lent-to-other-apps.md) | Private Cloud Compute can be lent to other apps on this Mac, behind its own switches | Accepted | 2026-11-12 |
| [0012](0012-scripted-pages-run-only-when-asked-and-proven-sealed.md) | Scripted pages run only when asked, in a sandboxed frame, and only after a canary proves the seal | Proposed | 2026-11-23 |
| [0013](0013-engines-per-model-family-and-languagemodel-as-the-outward-contract.md) | Engines are chosen per model family; Apple's `LanguageModel` is the outward contract, not the engine seam | Proposed (realigns 0001) | 2026-12-17 |
