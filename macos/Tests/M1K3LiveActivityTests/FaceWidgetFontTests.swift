#if canImport(CoreText)
    import CoreGraphics
    import CoreText
    import Foundation
    import M1K3LiveActivity
    import Testing

    /// The committed fonts, read back against the source they were drawn from. A font that drifted from
    /// `face_frames.json` (an edit without a rebuild) fails here, with no Python in the test run.
    struct FaceWidgetFontTests {
        private static let fontsDirectory = FaceFrameSource.macosRoot
            .appendingPathComponent("M1K3LiveActivityExtension/Fonts")

        /// The font at one point a font unit, so advances and outlines read in the source's units.
        private func load(_ font: FaceWidgetFont) throws -> CTFont {
            let url = Self.fontsDirectory.appendingPathComponent(font.fileName)
            let descriptors = try #require(CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor])
            let descriptor = try #require(descriptors.first)
            let loaded = CTFontCreateWithFontDescriptor(descriptor, 0, nil)
            return CTFontCreateCopyWithAttributes(loaded, CGFloat(CTFontGetUnitsPerEm(loaded)), nil, nil)
        }

        private func glyphID(_ scalar: UInt32, in font: CTFont) -> CGGlyph? {
            guard let value = Unicode.Scalar(scalar) else { return nil }
            var units = Array(String(Character(value)).utf16)
            var glyphs = [CGGlyph](repeating: 0, count: units.count)
            guard CTFontGetGlyphsForCharacters(font, &units, &glyphs, units.count), glyphs[0] != 0 else { return nil }
            return glyphs[0]
        }

        private func advance(_ glyph: CGGlyph, in font: CTFont) -> Double {
            var glyph = glyph
            return CTFontGetAdvancesForGlyphs(font, .horizontal, &glyph, nil, 1)
        }

        /// The pixels a glyph lights, as rows of `#` and `.`, sampled at each pixel's centre.
        private func pixels(_ glyph: CGGlyph, in font: CTFont, columns: Int, source: FaceFrameSource) -> [String] {
            let path = CTFontCreatePathForGlyph(font, glyph, nil)
            let pixel = Double(source.pixel)
            return (0 ..< source.cellHeight).map { row in
                String((0 ..< columns).map { column -> Character in
                    let point = CGPoint(
                        x: (Double(column) + 0.5) * pixel,
                        y: (Double(source.cellHeight - 1 - row) - 0.5) * pixel
                    )
                    return path?.contains(point) == true ? "#" : "."
                })
            }
        }

        /// What the source says a row of characters looks like, pixel row by pixel row.
        private func expected(_ frame: String, source: FaceFrameSource) throws -> [String] {
            try (0 ..< source.cellHeight).map { row in
                try frame.map { character in try #require(source.glyphs[String(character)])[row] }.joined()
            }
        }

        @Test("each font carries the name SwiftUI asks for", arguments: FaceWidgetFont.allCases)
        func names(font: FaceWidgetFont) throws {
            let loaded = try load(font)
            #expect(CTFontCopyFamilyName(loaded) as String == font.family)
            #expect(CTFontCopyPostScriptName(loaded) as String == font.family)
        }

        @Test("a line is exactly as tall as the font size: seven pixels up, one down, no gap", arguments: FaceWidgetFont.allCases)
        func lineHeight(font: FaceWidgetFont) throws {
            let source = try FaceFrameSource.load()
            let loaded = try load(font)
            #expect(CTFontGetUnitsPerEm(loaded) == UInt32(source.pixel * source.cellHeight))
            // CoreText scales the metrics through the size, so they land a hair off the integer.
            #expect(abs(CTFontGetAscent(loaded) - Double(source.pixel * (source.cellHeight - 1))) < 0.001)
            #expect(abs(CTFontGetDescent(loaded) - Double(source.pixel)) < 0.001)
            #expect(CTFontGetLeading(loaded) == 0)
        }

        @Test("every digit draws its frame, pixel for pixel, and is one whole row wide", arguments: FaceWidgetFont.allCases)
        func digitsDrawTheirFrames(font: FaceWidgetFont) throws {
            let source = try FaceFrameSource.load()
            let loaded = try load(font)
            let rowUnits = Double(source.pixel * source.cellWidth * source.rowCells)
            for digit in 0 ... 9 {
                let glyph = try #require(glyphID(UInt32(0x30 + digit), in: loaded))
                #expect(advance(glyph, in: loaded) == rowUnits)
                let frame = try source.frame(font, digit)
                let drawn = pixels(glyph, in: loaded, columns: source.cellWidth * source.rowCells, source: source)
                #expect(try drawn == expected(frame, source: source), "\(font.family) digit \(digit)")
            }
        }

        @Test("the drawn characters are one cell each, pixel for pixel", arguments: FaceWidgetFont.allCases)
        func cellsDrawTheirMaps(font: FaceWidgetFont) throws {
            let source = try FaceFrameSource.load()
            let loaded = try load(font)
            for (character, map) in source.glyphs {
                let scalar = try #require(character.unicodeScalars.first)
                let glyph = try #require(glyphID(scalar.value, in: loaded), "\(font.family) has no \(character)")
                #expect(advance(glyph, in: loaded) == Double(source.pixel * source.cellWidth))
                #expect(pixels(glyph, in: loaded, columns: source.cellWidth, source: source) == map)
            }
        }

        @Test("what a timer prints between its digits takes no room and draws nothing", arguments: FaceWidgetFont.allCases)
        func separatorsAreEmpty(font: FaceWidgetFont) throws {
            let loaded = try load(font)
            // colon, full stop, comma, ratio, Arabic decimal, the bidi marks, no-break spaces, dashes, an ellipsis.
            for scalar: UInt32 in [0x3A, 0x2E, 0x2C, 0x2236, 0x066B, 0x200E, 0x200F, 0x061C, 0x00A0, 0x202F, 0x2012, 0x2013, 0x2026] {
                let glyph = try #require(glyphID(scalar, in: loaded), "\(font.family) has no U+\(String(scalar, radix: 16))")
                #expect(advance(glyph, in: loaded) == 0)
                #expect(CTFontCreatePathForGlyph(loaded, glyph, nil) == nil)
            }
        }

        @Test("a phone that counts in other digits still draws the face", arguments: FaceWidgetFont.allCases)
        func otherScriptsDigits(font: FaceWidgetFont) throws {
            let loaded = try load(font)
            // Arabic-Indic, Persian, Devanagari, Bengali zeroes.
            for zero: UInt32 in [0x0660, 0x06F0, 0x0966, 0x09E6] {
                for digit: UInt32 in 0 ... 9 {
                    #expect(glyphID(zero + digit, in: loaded) == glyphID(0x30 + digit, in: loaded))
                }
            }
        }
    }
#endif
