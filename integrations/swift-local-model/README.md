# M1K3LocalModel

Use the brain M1K3 has loaded on this Mac from your own Swift app, through Apple's
Foundation Models framework.

> **Status: proposed (ADR 0014), not released.** Tested against a stub of the Local API.
> A local check (not committed, since it builds M1K3's whole package) also drove it through
> M1K3's real Local API server code with a stand-in brain. It hasn't yet run against the app
> itself with a real brain loaded.

```swift
import FoundationModels
import M1K3LocalModel

let model = M1K3LocalModel(apiKey: key)          // the brain M1K3 has ready
let session = LanguageModelSession(model: model, instructions: "Be brief.")
for try await partial in session.streamResponse(to: "Say hello in five words.") {
    print(partial.content)
}
```

It talks to M1K3's [Local API](../../macos/docs/LOCAL_API.md) at `http://127.0.0.1:4141`,
so the user stays in charge. They switch the Local API on in **M1K3 ▸ Settings ▸ Server ▸
Local API**, copy its key, and give it to your app. All of the Local API's rules still
apply: this Mac only, its own key, the person at the Mac goes first, and nothing is kept
between calls.

## What you need

- macOS 27 for `M1K3LocalModel` (Apple's `LanguageModel` protocol), built with Xcode 27.
- macOS 26 is enough for `M1K3LocalClient`, the plain streaming client underneath.
- M1K3 running, with its Local API on.
- A sandboxed app (every Mac App Store app) needs **Outgoing Connections (Client)**,
  `com.apple.security.network.client`, even for 127.0.0.1. Without it, every call fails to
  connect.

## Adding it

SwiftPM adds a package by URL only from the root of a repository, and this one sits in a
folder of M1K3's repository. For now, add the `integrations/swift-local-model` folder to
your project as a local package (Xcode: **File ▸ Add Package Dependencies… ▸ Add Local…**).

## What it does

| You do | M1K3LocalModel does |
| --- | --- |
| `M1K3LocalModel(apiKey:)` | asks M1K3 which brain is loaded, at every turn, and uses it |
| `M1K3LocalModel(brain: .big, apiKey:)` | asks Big only (`404` when Big isn't the brain M1K3 has loaded) |
| `brain: .cloud` | Apple's Private Cloud Compute, lent through M1K3, only if the user switched that on. Never picked unless you name it. It ignores `temperature` and the response limit, and reports no token counts. |
| `streamResponse` | shows the answer as it arrives |
| instructions, prompts, earlier answers | sent as the whole conversation, every turn |
| `temperature`, `maximumResponseTokens` | sent; greedy sampling is sent as temperature 0 |
| top-k, top-p, a seed | not sent: the Local API doesn't take them |
| tools, images, `@Generable` output | refused before anything is sent: the model declares no capabilities. A refused guided prompt left in the transcript is skipped on later turns. |
| another model's reasoning in the transcript | dropped |

## Errors

The errors your app already handles come back as Apple's:

| M1K3 says | You get |
| --- | --- |
| `429` busy (the person at the Mac is using M1K3) | `LanguageModelError.rateLimited`, with `resetDate` from `Retry-After`. A call stopped mid-answer has no `Retry-After`, so its `resetDate` is nil. |
| `400 content_filter` | `LanguageModelError.guardrailViolation` |
| `400 context_length_exceeded` | `LanguageModelError.contextSizeExceeded`, with both counts 0: M1K3 doesn't report them, so read them as unknown |
| nothing for `idleTimeout` seconds (300 by default; `M1K3LocalModel(…, idleTimeout:)`) | `LanguageModelError.timeout` |

Anything else is an `M1K3LocalModelError` with a message you can show the user:

- `.notRunning`: M1K3 isn't open, or its Local API is off.
- `.unauthorized`: the key is wrong. `.noKey`: it's empty. A pasted key is trimmed of spaces and
  newlines first.
- `.noBrainReady`, `.modelNotFound` and `.unavailable`.
- `.quotaExhausted`: the cloud allowance is spent, and trying again soon won't help.
- `.notLoopback` and the rest.

A network failure the client doesn't recognise comes through as the `URLError` it is.

## The key, and what stays on the Mac

- Treat the key like a password: keep it in the Keychain, never in your bundle or logs.
- The client sends it only to `127.0.0.1`, the one address M1K3 listens on. `localhost` is
  refused, because it can resolve to `::1` first, where another process could be listening.
- That's only as safe as M1K3's hold on the port. While the Local API is off, any process on
  the Mac could listen on 127.0.0.1:4141 and be handed the key, as with any loopback API.
- The client uses its own connection settings: no proxy (even one the system sets), no
  cache, no cookies.
- It never follows a redirect, since M1K3 never sends one.
- `description` and `dump()` never show the key. The debugger's variables view can, like
  any stored value.

## Without Foundation Models

`M1K3LocalClient` works on macOS 26 too:

```swift
let client = try M1K3LocalClient(apiKey: key)
let ending = try await client.streamChat(
    model: .lil, messages: [.init(role: .user, content: "Hello")], options: .init()
) { piece in print(piece, terminator: "") }
```

Cancelling the task stops M1K3's answer and throws `CancellationError`. `streamChat` runs on the
caller's executor, so from the main actor, reading the stream runs there too.

## Tests

```sh
swift test
```

The tests run against a stub of the Local API on a loopback port. The `LanguageModel`
tests drive a real `LanguageModelSession`, so they run on macOS 27 only.

<!--
Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.7, Prior: none (new file).
Review: Kev + claude-opus-5.5, 2026-12-17 — review fold: the status is said up top, not hidden; the sandbox
entitlement; 127.0.0.1 only; the client's own session; streaming; the cloud brain's limits; the quota stays
M1K3's own error. Confidence 0.75.
Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: idleTimeout, the trimmed key, the port caveat,
the softened sandbox claim, the interop check marked local. Confidence 0.75.
Open: one run against the app itself with a real brain loaded.
Open: where it lives. SwiftPM needs it at a repository's root to add by URL; its own repository
(and its licence) is Kev's call.
-->
