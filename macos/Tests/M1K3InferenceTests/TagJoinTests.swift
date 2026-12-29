//
//  TagJoinTests.swift
//  M1K3InferenceTests
//
//  Which words a page's tags hold apart, read through the extractor that uses them.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85. Prior: none (new file).
//

import Foundation
import M1K3Inference
import Testing

struct TagJoinTests {
    /// wetalkrugby.com, 2026-12-28: "MUMunster 24LELeinster 7", and Lil gave the wrong score.
    @Test("a name and its score are two words, however deep each is boxed")
    func namesAndScoresComeApart() {
        let row = """
        <span class="teams"><span class="team"><span class="tile"><img src="m.png"><span class="mono">MU</span></span>\
        <span class="name">Munster</span><span class="sc">24</span></span><span class="team"><span class="tile"><img src="l.png">\
        <span class="mono">LE</span></span><span class="name">Leinster</span><span class="sc">7</span></span></span>
        """
        #expect(HTMLTextExtractor.text(from: row) == "MU Munster 24 LE Leinster 7")
        #expect(HTMLTextExtractor.text(from: "<p><span>Hull City</span></a><i></i><b>v</b> Leeds</p>") == "Hull City v Leeds")
        #expect(HTMLTextExtractor.text(from: "<p><b>4</b><b>2</b></p>") == "4 2")
        #expect(HTMLTextExtractor.text(from: "<dl><dt>Leinster wins</dt><dd>1</dd></dl>") == "Leinster wins 1")
        #expect(HTMLTextExtractor.text(from: "<p>High<span><span>9°</span></span><span>Low</span></p>").hasSuffix("9° Low"))
        #expect(HTMLTextExtractor.text(from: "<p>Leopardstown<span>Ballymaloe</span></p>") == "Leopardstown Ballymaloe")
        #expect(HTMLTextExtractor.text(from: "<td>Hull<img src='x'>Leeds</td>") == "Hull Leeds")
    }

    @Test("what is one word stays one word", arguments: [
        ("<p>29<sup>th</sup> December</p>", "29th December"),
        ("<p><span>29</span><sup>th</sup></p>", "29th"),
        ("<p>H<sub>2</sub>O</p>", "H2O"),
        ("<p>Harry Maguire<sup>c</sup></p>", "Harry Maguirec"),
        ("<p><b>F</b><b>ULL</b> time</p>", "FULL time"),
        ("<p><em>un</em>believable</p>", "unbelievable"),
        ("<p><span>T</span><span>he</span> end</p>", "The end"),
        ("<p>super<wbr>market</p>", "supermarket"),
        ("<p>print<span>ed</span></p>", "printed"),
        ("<p><span>£</span><span>14</span><span>.95</span></p>", "£14.95"),
        ("<p>caf<span>é</span></p>", "café"),
        ("<p><span></span></p>", ""),
    ])
    func oneWordStaysOne(_ html: String, _ text: String) {
        #expect(HTMLTextExtractor.text(from: html) == text)
    }
}
