# 0014. Other apps reach M1K3 as a Foundation Models `LanguageModel` through a client of the Local API

Date: 2026-12-17
Status: PROPOSED (Kev to decide: this, where the package lives, and its licence).
Proposed by: Kev + claude-opus-5-5 (decider: Kev)
Came from: Kev, 2026-12-17: "let's do the implementation of the language model bridge", after the
December model and engine review (ADR 0013, on #997, decision 2: Apple's `LanguageModel` is M1K3's
outward contract on OS 27+).
Challenger verdict (2026-12-17): no-go on wiring the in-app conformance, which has no consumer;
build the outward surface instead.
Supersedes: [ADR 0001](0001-adopt-languagemodel-protocol-as-conformance-bridge.md), in part (decision 1
for anything outside M1K3's own process).

## Context

ADR 0001 said other apps "could even import M1K3-as-a-local-`LanguageModel`-provider via SPM". Six
months on, what we know:

- **A `LanguageModel` runs in the process that uses it.** `LanguageModelSession(model:)` builds the
  model's executor and calls its `respond` in the caller's process. M1K3 cannot hand a conformer to
  another app across a process boundary.
- **The in-app conformance has no consumer.** `M1K3FoundationModel` (in `M1K3Agent`) compiles on
  Xcode 27 but nothing constructs it. Nothing in M1K3 runs a `LanguageModelSession` over its own
  brains, and its transcript walk keeps only the user's text.
- **Linking M1K3's package is the wrong door.** Another app would pull in MLX and the whole engine
  graph, load a second copy of a brain into its own memory, and skip the user's say-so.
- **The consented door already exists.** Since 1.4, M1K3 lends the brain it has loaded to other apps
  on the same Mac through the Local API ([LOCAL_API.md](../LOCAL_API.md)). It is off by default,
  loopback only, with its own key, and the user's own chats go first. ADR 0011 adds the cloud brain
  behind its own switch.
- **Probed on the macOS 27.2 SDK, and pinned by the package tests against a real
  `LanguageModelSession`:**
  - A session with tools, or a guided-generation call, is refused before the executor sends
    anything.
  - An error the executor throws reaches the caller unchanged, though the framework drops its
    `metadata`.
  - `streamResponse` shows text as it arrives only when each piece carries a non-zero token count.
  - A later `updateUsage` replaces the per-piece counts in `session.usage`.
  - A refused guided call stays in the transcript, so a later turn must not refuse it again.

## Decision

1. **Ship `M1K3LocalModel`, a small Swift package, at `integrations/swift-local-model/`.** It uses
   Foundation and FoundationModels only, and never M1K3's own package.
   - `M1K3LocalModel` is a `LanguageModel` (macOS 27) that sends each turn to the Local API.
   - `M1K3LocalClient` (macOS 26) is the plain streaming client underneath.
2. **Nothing new is exposed.** The package is a client, so the server's rules all hold.
   - **Where the key goes.** The client sends the key only to `http://127.0.0.1`, the one address
     M1K3 listens on, refusing any other before a request is made. `localhost` is refused too: it
     can resolve to `::1` first, where another process could listen. 127.0.0.1 is only as safe as
     M1K3's hold on the port: while the Local API is off, any local process could listen there, as
     with any loopback API.
   - **Its own connection settings.** No proxy (a system PAC script can claim 127.0.0.1), no cache,
     no cookies, and no redirects followed. Reads are capped.
   - **Never printed.** Neither the client's nor the configuration's `description` or `dump()` shows
     the key.
3. **Text only, and said so.** The model declares no capabilities, so the framework refuses tools
   and guided generation itself; the executor refuses a schema or tools again as
   `unsupportedCapability`. Tool turns, attachments and structured content are refused as
   `unsupportedTranscriptContent`, naming each entry. An earlier prompt with a response format is
   left out: M1K3 never answers one, so it is the trace of a refused guided call. Another model's
   reasoning in the transcript is dropped.
4. **The ready brain by default; the cloud only when named.** M1K3 answers with the brain it has
   loaded, and gives `404` for any other. So with no brain named, the model asks `/v1/models` at
   each turn and takes the first local brain. `cloud-m1k3` sends the conversation off the Mac, so it
   is used only when the app names it, and the user has switched it on.
5. **Errors an app already handles come back as Apple's.**
   - Busy becomes `rateLimited` (with `resetDate` from `Retry-After`). A spent cloud allowance
     stays `M1K3LocalModelError.quotaExhausted`: `rateLimited` would tell the app to wait a little,
     and the reset can be hours away.
   - `content_filter` becomes `guardrailViolation`.
   - `context_length_exceeded` (and `413`) becomes `contextSizeExceeded`, with both counts 0: M1K3
     reports neither, and the description says so.
   - A stall becomes `timeout`.
   - The rest stay `M1K3LocalModelError`, each with a message a person can read.
6. **`M1K3FoundationModel` stays unwired.** This ADR proposes retiring it and its registry in a
   follow-up, once Kev agrees. The mirror module `M1K3LanguageModel` is untouched.

## Open, for Kev

- **Where it lives.** SwiftPM adds a package by URL only from a repository's root. Today an app adds
  this folder as a local package.
  - Its own public repository would make it one line in Xcode, but that is a new repository.
  - It also needs a licence. FSL-1.1 (ADR 0005) on a client library may put app developers off,
    since its future licence is Apache 2.0 anyway; a permissive licence for the client alone is the
    usual pattern.
  - Recommendation: its own repository under Apache 2.0, once the live run below passes. Kev's call.
- **Retire `M1K3FoundationModel`** (decision 6).
- **One run against the app itself**, with a real brain loaded (Lil and Big, a streamed answer, a
  busy `429`). The package tests use a stub server. A local scratch harness (not committed: it
  builds M1K3's whole package) has also driven the client through M1K3's real Local API server code
  (`M1K3LocalAPI`) with a stand-in brain: streaming, two turns, usage, `401`, `429`, `404`, a
  refusal mid-answer, an over-long conversation, all 8 passing. A committed golden-bytes test from
  the real server would keep the stub honest; it is a follow-up.

## Consequences

- Positive:
  - ADR 0001's interop promise, kept with the user's consent intact.
  - About 700 lines of client code (with comments) and none in M1K3's binary.
  - Tested without M1K3 running: 61 package tests, plus 8 local ones against the real server code.
- Negative:
  - The Local API keeps nothing between calls, so every turn re-reads the conversation, and a long
    chat costs a longer wait for the first word.
  - Text only.
  - One more surface to keep in step with the Local API (the tests mirror its wire format).
  - The `LanguageModel` half needs macOS 27.
- Neutral: Mac only, because the Local API listens on loopback.

## Alternatives considered

- **Wire `M1K3FoundationModel` inside M1K3.** Rejected: nothing in M1K3 would call it, and it cannot
  cross into another app's process.
- **An XPC service that lends a brain.** Rejected for now: it needs a helper and entitlements, plus
  a second consent path beside the Local API's.
- **Do nothing, since OpenAI clients already work.** Rejected: a Swift app on macOS 27 reaches for
  `LanguageModelSession`, and the client is small.

## References

- ADR 0001, ADR 0005, ADR 0011; ADR 0013 (on #997)
- `macos/docs/LOCAL_API.md`; `integrations/swift-local-model/README.md`
- WWDC26 339, "Bring an LLM provider to the Foundation Models framework"
- FoundationModels.swiftinterface, macOS 27.2 SDK (`LanguageModel`, `LanguageModelExecutor`,
  `LanguageModelExecutorGenerationChannel`, `LanguageModelError`)

Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.7. The wire format and the framework's
behaviour are pinned by tests; the live Local API run and the home of the package are open.
Review: Kev + claude-opus-5-5, 2026-12-17 — a four-lens review (23 findings, 22 confirmed) folded
before the first push: 127.0.0.1 only, the client's own session, streaming that streams, the quota
error, and the probed framework facts above. A code-quality pass then added the session timeout
ceiling, idleTimeout, the trimmed key and tighter tests. Confidence 0.75.
