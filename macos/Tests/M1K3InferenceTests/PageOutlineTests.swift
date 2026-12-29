//
//  PageOutlineTests.swift
//  M1K3InferenceTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85. Prior: none (new file).
//

import Foundation
import M1K3Inference
import Testing

struct PageOutlineTests {
    @Test("the lines are the extractor's own", arguments: [
        "<div><h2>Demetri Martin</h2><p>March 22nd</p></div><div><h2>Next</h2><p>March 23rd<br>late</p></div>",
        "<table><tr><td>Munster</td><td>24</td></tr></table> loose words <b>bold</b><i>er</i>",
        "<ul><li>one<li>two</ul></div></div> stray closers <p>and <img src='x'>a picture</p>",
        "<p>\n  spaced \n over lines </p>\r\n<p>caf&eacute; &#8364;5</p>", "just text", "",
        "<select><option>1</option></select><script>var a = '<p>no</p>'</script><p>yes</p>",
    ])
    func sameText(_ html: String) {
        #expect(PageOutline.lines(from: html).map(\.text).joined(separator: "\n") == HTMLTextExtractor.text(from: html))
    }

    @Test("two lines of one card share more boxes than two cards do")
    func boxes() {
        let page = "<main><div><h2>Act one</h2><p>4 January</p></div><div><h2>Act two</h2><p>22 March</p></div></main>"
        let shared = PageOutline.lines(from: page).map(\.shared)
        #expect(shared.count == 4)
        // A page's own icon, from the same private range, is a line like any other.
        #expect(PageOutline.lines(from: "<div><h2>Act</h2><p>&#xE100;</p><p>4 January</p></div>").count == 3)
        // The flag is picked afresh for each page, so a page that writes one is right by luck once in 4,096: ask three times.
        let forged = "<div><h2>Act</h2><p>&#xE900;&#xE100;</p><p>4 January</p></div>"
        #expect((0 ..< 3).contains { _ in PageOutline.lines(from: forged).count == 3 })
        #expect(shared[1] == shared[3] && shared[2] < shared[1])
    }

    @Test("a closer with no opener, or an opener never closed, loses nothing and doesn't trap", .timeLimit(.minutes(1)))
    func broken() {
        #expect(PageOutline.lines(from: "</div></p>a<div><div><p>b").map(\.text) == ["a b"])
        #expect(PageOutline.lines(from: String(repeating: "<div>a", count: 100_000)).count >= 1)
        #expect(PageOutline.lines(from: String(repeating: "</div>", count: 150_000)).isEmpty)
    }
}
