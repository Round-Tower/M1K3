//
//  WebURLPolicyTests.swift
//  M1K3PreviewTests
//
//  The agent-facing safety gate: a visiting agent (over MCP) or M1K3's own local
//  model can ask the review panel to open a web page — but it must NOT be able to
//  point the embedded WebView at the user's local network (router admin pages,
//  localhost daemons, the 169.254.169.254 cloud-metadata address). Requests fire
//  from the user's Mac, so an un-gated open_link is an SSRF-lite surface. A USER
//  typing http://localhost:3000 is fine (handled at a different layer); this policy
//  guards only the automation paths.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-20, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-fable-5.1, 2026-09-11 — the resolver-deadline pin no longer
//  reads a wall clock (#276): the slow lookup blocks on a semaphore the test
//  releases only after the await returns, so "not held for the lookup" is a
//  structural fact under any scheduler load; a 30 s safety valve turns a
//  regression into a failure instead of a hung runner. Confidence now 0.85.
//  Review: Kev + claude-opus-5, 2026-09-12 — #269: CGNAT / multicast / reserved IPv4 pinned
//  both sides of each boundary, as a literal, a URL host and an IPv4-mapped answer.
//  Review: Kev + Claude, 2026-10-05 — the live smoke gets a 30 s budget: the 4 s default is a product
//  deadline, and on a loaded CI runner it beat a localhost lookup that had not been scheduled yet (#493).
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `cancelledLookupReturns`. Confidence 0.9.

import Foundation
@testable import M1K3Preview
import Testing

struct WebURLPolicyTests {
    private func url(_ string: String) throws -> URL {
        try #require(URL(string: string))
    }

    // MARK: - Public destinations are allowed

    @Test("ordinary public web URLs are not local/private")
    func publicAllowed() throws {
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("https://example.com")))
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("https://m1k3.app/docs")))
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("http://93.184.216.34")))
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("https://1.1.1.1")))
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("https://8.8.8.8")))
    }

    // MARK: - Loopback / localhost

    @Test("loopback and localhost are local")
    func loopback() throws {
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://localhost:3000")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://127.0.0.1")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://127.5.6.7:8080")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://0.0.0.0")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://router.localhost")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://[::1]:8080")))
    }

    // MARK: - RFC 1918 private ranges

    @Test("private IPv4 ranges are local")
    func privateRanges() throws {
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://10.0.0.1")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://10.255.255.255")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://192.168.1.1")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://172.16.0.1")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://172.31.255.255")))
    }

    @Test("172.16/12 boundaries are respected — .15 and .32 are public")
    func privateRangeBoundaries() throws {
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("http://172.15.0.1")))
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("http://172.32.0.1")))
        // A public address that merely starts with "17" must not be caught.
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("http://17.0.0.1")))
    }

    // MARK: - Link-local (incl. cloud metadata) + mDNS

    @Test("link-local 169.254/16 (cloud metadata) is local")
    func linkLocal() throws {
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://169.254.169.254")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://169.254.0.1")))
    }

    @Test(".local mDNS hostnames are local")
    func mdns() throws {
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://my-mac.local")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://printer.local:631")))
    }

    @Test("IPv6 link-local and unique-local are local")
    func ipv6Private() throws {
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://[fe80::1]")))
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://[fd00::1]")))
    }

    // MARK: - Obfuscated IPv4 literals (the resolver still routes these to loopback)

    @Test("obfuscated IPv4 literals (decimal/octal/hex/abbreviated/trailing-dot) are local")
    func obfuscatedIPv4() throws {
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://2130706433"))) // 127.0.0.1 as a 32-bit int
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://0177.0.0.1"))) // octal 0177 = 127
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://0x7f.0.0.1"))) // hex 0x7f = 127
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://127.1"))) // abbreviated a.d
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://127.0.0.1."))) // trailing FQDN dot
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://2852039166"))) // 169.254.169.254 metadata as int
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://0xA9FEA9FE"))) // 169.254.169.254 as a hex int
    }

    @Test("a public IP in non-canonical form is still allowed (no over-blocking)")
    func obfuscatedPublicAllowed() throws {
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("http://1.1.1.1."))) // trailing dot, public
        #expect(try !WebURLPolicy.isLocalOrPrivate(url("http://example.com.")))
    }

    // MARK: - Defensive

    // MARK: - Resolved addresses (#210)

    @Test("a resolved address literal is judged like a host: IPv4-mapped, zone-scoped, full IPv6")
    func resolvedAddressLiterals() {
        #expect(WebURLPolicy.isPrivateAddress("10.0.0.1"))
        #expect(WebURLPolicy.isPrivateAddress("169.254.169.254"))
        #expect(WebURLPolicy.isPrivateAddress("::ffff:127.0.0.1")) // IPv4-mapped loopback
        #expect(WebURLPolicy.isPrivateAddress("::ffff:192.168.1.1"))
        #expect(WebURLPolicy.isPrivateAddress("fe80::1%en0")) // zone id stripped
        #expect(WebURLPolicy.isPrivateAddress("fd12:3456::1"))
        #expect(!WebURLPolicy.isPrivateAddress("93.184.216.34"))
        #expect(!WebURLPolicy.isPrivateAddress("::ffff:93.184.216.34"))
        #expect(!WebURLPolicy.isPrivateAddress("2606:4700:4700::1111"))
        #expect(!WebURLPolicy.isPrivateAddress("")) // nothing to judge — the fetch fails on its own
    }

    @Test("CGNAT, multicast, reserved and broadcast IPv4 are never public — as a host or as a DNS answer (#269)")
    func nonPublicIPv4Blocks() throws {
        // 100.64.0.0/10, carrier-grade NAT (RFC 6598): Tailscale-style overlays live here
        // (100.100.100.100 is Tailscale's own resolver).
        #expect(WebURLPolicy.isPrivateAddress("100.64.0.1"))
        #expect(WebURLPolicy.isPrivateAddress("100.100.100.100"))
        #expect(WebURLPolicy.isPrivateAddress("100.127.255.255"))
        #expect(!WebURLPolicy.isPrivateAddress("100.63.255.255")) // just below the block
        #expect(!WebURLPolicy.isPrivateAddress("100.128.0.1")) // just above it
        // 224.0.0.0/4 multicast (239.255.255.250 is SSDP — every smart TV answers it).
        #expect(WebURLPolicy.isPrivateAddress("224.0.0.1"))
        #expect(WebURLPolicy.isPrivateAddress("239.255.255.250"))
        #expect(!WebURLPolicy.isPrivateAddress("223.255.255.255"))
        // 240.0.0.0/4 reserved, including the limited broadcast address.
        #expect(WebURLPolicy.isPrivateAddress("240.0.0.1"))
        #expect(WebURLPolicy.isPrivateAddress("255.255.255.255"))
        // The same table gates hosts and mapped answers.
        #expect(try WebURLPolicy.isLocalOrPrivate(url("http://100.100.100.100")))
        #expect(WebURLPolicy.isPrivateAddress("::ffff:100.64.0.1"))
    }

    private struct FakeResolver: HostResolving {
        let table: [String: [String]]
        func addresses(for host: String) async -> [String]? {
            table[host] ?? []
        }
    }

    @Test("a public name that resolves into private space is refused — the DNS SSRF hole")
    func resolvedPrivateRefused() async throws {
        let resolver = FakeResolver(table: [
            "metadata.example.com": ["169.254.169.254"],
            "mixed.example.com": ["93.184.216.34", "10.1.2.3"],
            "public.example.com": ["93.184.216.34", "2606:4700::1"],
        ])
        #expect(try await WebURLPolicy.isLocalOrPrivate(url("https://metadata.example.com/x"), resolver: resolver))
        // ANY private answer refuses — a rotating record must not slip through on the public one.
        #expect(try await WebURLPolicy.isLocalOrPrivate(url("https://mixed.example.com"), resolver: resolver))
        #expect(try await !WebURLPolicy.isLocalOrPrivate(url("https://public.example.com"), resolver: resolver))
    }

    @Test("a literal host never consults the resolver; an unresolvable name is left to the fetch")
    func resolverScope() async throws {
        let resolver = FakeResolver(table: [:])
        // The literal check already decided; no DNS needed either way.
        #expect(try await WebURLPolicy.isLocalOrPrivate(url("http://127.0.0.1"), resolver: resolver))
        #expect(try await !WebURLPolicy.isLocalOrPrivate(url("https://1.1.1.1"), resolver: resolver))
        // No answer: not our verdict to give — the connection fails with its own error.
        #expect(try await !WebURLPolicy.isLocalOrPrivate(url("https://nope.example.com"), resolver: resolver))
    }

    private struct FailingResolver: HostResolving {
        func addresses(for _: String) async -> [String]? {
            nil
        }
    }

    @Test("a lookup that FAILS (error, timeout) refuses — the gate never saw the answer")
    func lookupFailureRefuses() async throws {
        #expect(try await WebURLPolicy.isLocalOrPrivate(url("https://slow.example.com"), resolver: FailingResolver()))
        // Literals still never ask.
        #expect(try await !WebURLPolicy.isLocalOrPrivate(url("https://1.1.1.1"), resolver: FailingResolver()))
    }

    @Test("the whole fe80::/10 block is link-local, not just fe80:")
    func linkLocalIPv6Block() {
        #expect(WebURLPolicy.isPrivateAddress("fe90::1"))
        #expect(WebURLPolicy.isPrivateAddress("febf::1"))
        #expect(!WebURLPolicy.isPrivateAddress("fec0::1")) // site-local (deprecated), outside /10
    }

    @Test(
        "a slow lookup is a failed lookup at the deadline — the caller is NOT held for it",
        .timeLimit(.minutes(1))
    )
    func systemResolverTimesOut() async {
        // A lookup that blocks UNTIL THIS TEST RELEASES IT (getaddrinfo's shape:
        // no cancellation point) against a 50 ms budget. The old `< 1.5 s` bound
        // measured the CI VM's scheduling, not the resolver (#276: 4.8 s, 1.6 s,
        // 7.4 s across three runs, the timer winning every time). The pin is
        // structural instead: the test releases the lookup only AFTER the await
        // returns, so a resolver that joined the lookup (#266 review: a task
        // group would) can only come back through the safety valve — 30 s, far
        // past any scheduling stall, and opening it is the failure. A regression
        // therefore FAILS in 30 s rather than hanging the runner on a semaphore.
        let release = DispatchSemaphore(value: 0)
        let valve = ValveState()
        let slow = SystemHostResolver(timeout: 0.05) { _ in
            release.wait()
            return ["93.184.216.34"]
        }
        let safety = Task.detached {
            // Cancelled (the passing path) → leave without touching the valve;
            // `try?` would fall through and open it anyway.
            do { try await Task.sleep(for: .seconds(30)) } catch { return }
            valve.open()
            release.signal()
        }
        let answers = await slow.addresses(for: "slow.example.com")
        let heldForTheLookup = valve.isOpen
        safety.cancel()
        release.signal() // the abandoned lookup finishes now, and its answer is discarded
        #expect(answers == nil)
        #expect(!heldForTheLookup, "the caller came back only when the valve released the lookup")
    }

    /// Whether the 30 s safety valve had to open (see `systemResolverTimesOut`).
    private final class ValveState: @unchecked Sendable {
        private let lock = NSLock()
        private var opened = false
        var isOpen: Bool {
            lock.withLock { opened }
        }

        func open() {
            lock.withLock { opened = true }
        }
    }

    @Test("a cancelled caller is let go before the lookup or its deadline, and refused")
    func cancelledLookupReturns() async {
        let release = DispatchSemaphore(value: 0)
        defer { release.signal() }
        // Neither the lookup nor an hour's deadline can end this: only the cancel does.
        let stuck = SystemHostResolver(timeout: 3600) { _ in
            release.wait()
            return ["93.184.216.34"]
        }
        let asking = Task { await stuck.addresses(for: "slow.example.com") }
        asking.cancel()
        #expect(await asking.value == nil)
    }

    @Test("the system resolver answers for localhost with a loopback literal (live smoke)")
    func systemResolverSmoke() async {
        // A smoke of the REAL resolver, not of the deadline (`systemResolverTimesOut`
        // pins that): on a loaded CI VM the 4 s default lost the race to a lookup
        // that had not even been scheduled (#493: 4,485 tests in flight), so the
        // budget here is generous enough that only a broken resolver fails it.
        let answers = await SystemHostResolver(timeout: 30).addresses(for: "localhost") ?? []
        #expect(!answers.isEmpty)
        #expect(answers.allSatisfy(WebURLPolicy.isPrivateAddress))
    }

    @Test("a URL with no host is treated as local (refused)")
    func noHostIsLocal() throws {
        // file:// has no host; defensively the policy refuses rather than allows.
        #expect(try WebURLPolicy.isLocalOrPrivate(url("file:///tmp/x")))
    }
}

/// #269 part 2: the review panel's web view followed a page's own navigation — a server
/// redirect, a script, a meta refresh — straight into private space, outside the gate, and
/// captured that page's text into the chat. A person's own click may go anywhere.
extension WebURLPolicyTests {
    private var router: FakeResolver {
        FakeResolver(table: ["router.example": ["192.168.1.1"], "news.example": ["93.184.216.34"]])
    }

    @Test("#269: a public page can't carry the panel into private space by itself")
    func pageDrivenNavigationIntoPrivateRefused() async throws {
        for target in ["http://127.0.0.1:4242/mcp", "http://192.168.1.1/admin", "http://router.example/", "http://printer.local/"] {
            #expect(
                try await WebURLPolicy.refusesNavigation(
                    startedPrivate: false, to: url(target), userInitiated: false, resolver: router
                ),
                "\(target)"
            )
        }
    }

    @Test("#269: a person's click may go anywhere; public-to-public and same-host moves pass")
    func allowedNavigations() async throws {
        #expect(try !(await WebURLPolicy.refusesNavigation(
            startedPrivate: false, to: url("http://192.168.1.1/"), userInitiated: true, resolver: router
        )))
        #expect(try !(await WebURLPolicy.refusesNavigation(
            startedPrivate: false, to: url("https://www.example.org/"), userInitiated: false, resolver: router
        )))
        #expect(try !(await WebURLPolicy.refusesNavigation(
            startedPrivate: false, to: url("https://news.example/next"), userInitiated: false, resolver: router
        )))
    }

    @Test("#443 review: a same-host move is still resolved — the host may have rebound to private")
    func sameHostRebindRefused() async throws {
        // Vetted public when the panel opened it; the attacker's short TTL now answers private.
        let rebound = FakeResolver(table: ["evil.example": ["192.168.1.1"]])
        #expect(try await WebURLPolicy.refusesNavigation(
            startedPrivate: false, to: url("https://evil.example/next"),
            userInitiated: false, resolver: rebound
        ))
    }

    @Test("#443 review: a page can't send the panel to a local file, whatever it started on")
    func pageDrivenFileRefused() async throws {
        // Nor a click: a remote page's own link has no business pointing at a file, and a
        // script-synthesised a.click() reads as a click (#443 review).
        for startedPrivate in [false, true] {
            for userInitiated in [false, true] {
                #expect(try await WebURLPolicy.refusesNavigation(
                    startedPrivate: startedPrivate, to: url("file:///Users/kev/.ssh/id_ed25519"),
                    userInitiated: userInitiated, resolver: router
                ))
            }
        }
    }

    @Test("#269: a page opened on a private address may move within private space")
    func privateStartIsNotGated() async throws {
        #expect(try !(await WebURLPolicy.refusesNavigation(
            startedPrivate: true, to: url("http://192.168.1.1/login"),
            userInitiated: false, resolver: router
        )))
        #expect(try !(await WebURLPolicy.refusesNavigation(
            startedPrivate: true, to: url("http://10.0.0.2/"),
            userInitiated: false, resolver: router
        )))
    }

    @Test("#443 review: a start is private by literal or by a lookup that answered private — judged once")
    func startsPrivate() async throws {
        let tailnet = FakeResolver(table: ["mybox.tailnet.ts.net": ["100.101.102.103"], "news.example": ["93.184.216.34"]])
        #expect(try await WebURLPolicy.startsPrivate(url("http://192.168.1.1/"), resolver: tailnet))
        #expect(try await WebURLPolicy.startsPrivate(url("http://printer.local/"), resolver: tailnet))
        // A typed MagicDNS name: private by its answer, so its own moves stay ungated.
        #expect(try await WebURLPolicy.startsPrivate(url("https://mybox.tailnet.ts.net/"), resolver: tailnet))
        #expect(try !(await WebURLPolicy.startsPrivate(url("https://news.example/"), resolver: tailnet)))
    }

    @Test("#443 review: a failed lookup is a public start — slow DNS can't switch the gate off")
    func failedStartLookupIsPublic() async throws {
        #expect(try !(await WebURLPolicy.startsPrivate(url("https://slow.example/"), resolver: FailingResolver())))
    }

    @Test("#269: a failed lookup on a page-driven move refuses, as the gate does")
    func failedLookupRefuses() async throws {
        #expect(try await WebURLPolicy.refusesNavigation(
            startedPrivate: false, to: url("https://unresolvable.example/"),
            userInitiated: false, resolver: FailingResolver()
        ))
    }
}
