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
        #expect(HTMLTextExtractor.text(from: "<p>High<span><span>9°</span></span><span>Low</span></p>") == "High 9° Low")
        #expect(HTMLTextExtractor.text(from: "<p>Leopardstown<span>Ballymaloe</span></p>") == "Leopardstown Ballymaloe")
        #expect(HTMLTextExtractor.text(from: "<td>red<img src='x'>white</td>") == "red white")
    }

    /// A challenger's finds on 84 pages the first rules had never seen (2026-12-29).
    @Test("a label and its figure, a price and what it follows, come apart", arguments: [
        ("<p><span>kcal</span>844</p>", "kcal 844"),
        ("<p><span>fat</span><span>52 g</span></p>", "fat 52 g"),
        ("<p>Leeds<span>3</span></p>", "Leeds 3"),
        ("<span>From</span><div><span>€9.90</span></div>", "From €9.90"),
        ("<p><span>€19.95</span><span>€14.95</span></p>", "€19.95 €14.95"),
        ("<p><span>A. Robinson</span><span>+0.23s</span></p>", "A. Robinson +0.23s"),
        ("<p><a>LaLiga (ESP)</a><a>Serie A (ITA)</a></p>", "LaLiga (ESP) Serie A (ITA)"),
        ("<p><span>Group A</span><span>won</span></p>", "Group A won"),
        // Written as the page's code writes it (eae3ad65…, a real shop).
        ("<p>Save<span>&#8364;14.00</span></p>", "Save €14.00"),
        ("<p><span>Mbapp&eacute;</span><span>2</span></p>", "Mbappé 2"),
        ("<p><span>9&deg;</span><span>Low</span></p>", "9° Low"),
        // A custom element is not the tag it starts like.
        ("<p><b-col>Munster</b-col><b-col>24</b-col></p>", "Munster 24"),
        // Only a block says so here.
        ("<div>Dublin<div>(IE)</div></div>", "Dublin (IE)"),
        ("<p><span>14</span><span>-7</span></p>", "14-7"),
    ])
    func figuresComeApart(_ html: String, _ text: String) {
        #expect(HTMLTextExtractor.text(from: html) == text)
    }

    /// Known costs, written down so a change to them is a choice.
    @Test("what the rules get wrong", arguments: [
        ("<p>You<span>Tube</span></p>", "You Tube"),
        ("<p><b>20</b><b>26</b></p>", "20 26"),
        ("<p><b>2</b><b>9</b></p>", "2 9"),
    ])
    func knownCosts(_ html: String, _ text: String) {
        #expect(HTMLTextExtractor.text(from: html) == text)
    }

    @Test("what is one word stays one word", arguments: [
        ("<p>29<sup>th</sup> December</p>", "29th December"),
        ("<p><span>29</span><sup>th</sup></p>", "29th"),
        ("<p><span>29</span><span>th</span> <b>December</b></p>", "29th December"),
        ("<p>super<p-mark>market</p-mark></p>", "supermarket"),
        ("<p><span>“T</span><span>he king</span></p>", "“The king"),
        ("<p>H<sub>2</sub>O</p>", "H2O"),
        ("<p>Harry Maguire<sup>c</sup></p>", "Harry Maguirec"),
        ("<p><b>F</b><b>ULL</b> time</p>", "FULL time"),
        ("<p><em>un</em>believable</p>", "unbelievable"),
        ("<p><span>T</span><span>he</span> end</p>", "The end"),
        ("<p>super<wbr>market</p>", "supermarket"),
        ("<p>get<wbr><span>Element</span></p>", "getElement"),
        ("<p>“<span>T</span><span>he king</span></p>", "“The king"),
        ("<p>km<sup>2</sup></p>", "km2"),
        ("<p>print<span>ed</span></p>", "printed"),
        ("<p><span>£</span><span>14</span><span>.95</span></p>", "£14.95"),
        ("<p>caf<span>é</span></p>", "café"),
        ("<p>caf<span>&eacute;</span></p>", "café"),
        ("<p><span></span></p>", ""),
    ])
    func oneWordStaysOne(_ html: String, _ text: String) {
        #expect(HTMLTextExtractor.text(from: html) == text)
    }

    @Test("a megabyte of tags and letters is one pass", .timeLimit(.minutes(1)))
    func hostileRunsReturn() {
        #expect(!HTMLTextExtractor.text(from: String(repeating: "a<b>", count: 250_000)).isEmpty)
        #expect(!HTMLTextExtractor.text(from: String(repeating: "&eacute;<a></a>", count: 60000)).isEmpty)
    }
}
