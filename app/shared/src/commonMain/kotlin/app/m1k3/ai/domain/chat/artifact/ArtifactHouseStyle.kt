// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the Mac has an ArtifactHouseStyle.swift of its
// own, a different sheet with the same job).
// Context: Kev: "can we give the websites a style guide? Like, a minimal, good looking template, pixel titles, with
// serif font, textured off white / black background, with good typography and spacing". A phone brain asked for a
// page spent most of its words on CSS (six pages, 133 to 675 tokens) and its taste varied. With the look in the app,
// the brain writes the words and the structure, and every page looks like M1K3 made it.
// Confidence: 0.7. Seen on the emulator; the palette and the spacing are mine and are Kev's to change.
package app.m1k3.ai.domain.chat.artifact

/**
 * The look of every page M1K3 writes: a classless stylesheet put ahead of whatever the page brought, so plain
 * elements (`<h1>`, `<p>`, `<section>`, `<details>`, `<table>`) come out set, and a page's own `<style>` still wins.
 *
 * The page is sealed ([ArtifactSandboxPolicy]) and can load nothing, so nothing here is fetched: the pixel face for
 * titles is handed over by the app as base64 and set as a `data:` font, and the paper's grain is an SVG in a `data:`
 * address. The CSP lets both in (`font-src data:`, `img-src data:`) and nothing else.
 */
object ArtifactHouseStyle {
    const val ID = "m1k3-house"

    /**
     * The pixel face for titles, as base64 TrueType. Set once by the app when it starts (it owns the font file);
     * null on a platform that has not, and the titles fall back to the phone's monospace.
     */
    var pixelFontBase64: String? = null

    private const val PIXEL = "\"M1K3 Pixel\", ui-monospace, \"Courier New\", monospace"

    /** A square of fine noise, drawn in [rgb] at [alpha]: the tooth of paper, or of a dark screen. */
    private fun grain(
        rgb: String,
        alpha: String,
    ): String =
        "url(\"data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' width='180' height='180'>" +
            "<filter id='n'><feTurbulence type='fractalNoise' baseFrequency='.85' numOctaves='2' stitchTiles='stitch'/>" +
            "<feColorMatrix values='0 0 0 0 $rgb  0 0 0 0 $rgb  0 0 0 0 $rgb  0 0 0 $alpha 0'/></filter>" +
            "<rect width='100%25' height='100%25' filter='url(%23n)'/></svg>\")"

    /** The sheet. */
    fun css(): String {
        val font = pixelFontBase64?.let { "@font-face { font-family: \"M1K3 Pixel\"; src: url(data:font/ttf;base64,$it) format(\"truetype\"); font-weight: 700; font-display: block; }\n" }.orEmpty()
        return font +
            """
            :root { color-scheme: light dark; --paper: #f3eee4; --ink: #1c1a17; --soft: #6d665b; --rule: #d8cfbf; --mark: #b0522a; --card: #faf6ee; --grain: ${grain("0", ".07")}; }
            @media (prefers-color-scheme: dark) { :root { --paper: #0c0b0a; --ink: #ebe5d9; --soft: #9b9285; --rule: #2b2824; --mark: #e8905e; --card: #151311; --grain: ${grain("1", ".05")}; } }
            * { box-sizing: border-box; }
            html { background-color: var(--paper); background-image: var(--grain); -webkit-text-size-adjust: 100%; }
            body { margin: 0 auto; max-width: 36rem; padding: 2.75rem 1.4rem 4.5rem; color: var(--ink); font: 1.0625rem/1.68 Georgia, "Noto Serif", "Times New Roman", serif; overflow-wrap: break-word; }
            h1, h2, h3, h4, summary, th { font-family: $PIXEL; font-weight: 700; text-transform: uppercase; letter-spacing: .03em; line-height: 1.2; }
            h1 { font-size: 1.85rem; margin: 0 0 .5em; }
            h2 { font-size: 1.05rem; color: var(--mark); margin: 2.6em 0 .7em; }
            h3, h4 { font-size: .9rem; margin: 2em 0 .5em; }
            p, ul, ol, blockquote, table, pre, details, figure { margin: 0 0 1.15em; }
            ul, ol { padding-left: 1.35em; }
            li { margin: .4em 0; }
            li::marker { color: var(--mark); }
            a { color: var(--mark); text-underline-offset: .18em; }
            strong { font-weight: 700; }
            small, figcaption { color: var(--soft); font-size: .88em; }
            hr { border: 0; border-top: 1px solid var(--rule); margin: 2.6rem 0; }
            header { margin: 0 0 2.6rem; padding: 0 0 1.6rem; border-bottom: 1px solid var(--rule); }
            header p { margin: 0; color: var(--soft); font-style: italic; font-size: 1.12rem; }
            section, article { margin: 0 0 2.2rem; }
            footer { margin: 3.2rem 0 0; padding: 1.1rem 0 0; border-top: 1px solid var(--rule); color: var(--soft); font-size: .86rem; }
            blockquote { padding: .15em 0 .15em 1.1em; border-left: 3px solid var(--mark); color: var(--soft); font-style: italic; }
            details { border: 1px solid var(--rule); border-radius: 10px; background: var(--card); padding: .85rem 1.05rem; }
            summary { cursor: pointer; font-size: .82rem; }
            details[open] > summary { margin-bottom: .7rem; }
            details > :last-child { margin-bottom: 0; }
            table { width: 100%; border-collapse: collapse; font-size: .95rem; }
            th, td { text-align: left; padding: .55em .6em; border-bottom: 1px solid var(--rule); vertical-align: top; }
            th { font-size: .72rem; color: var(--soft); }
            code, pre, kbd { font-family: ui-monospace, monospace; font-size: .88em; }
            pre { overflow: auto; padding: 1em; background: var(--card); border: 1px solid var(--rule); border-radius: 10px; }
            img, svg, video { max-width: 100%; height: auto; }
            ::selection { background: var(--mark); color: var(--paper); }
            """.trimIndent()
    }

    /** The sheet as the one element a page carries it in. */
    fun styleTag(): String = "<style id=\"$ID\">${css()}</style>"

    private val own = Regex("<style id=\"$ID\">.*?</style>\\n?", RegexOption.DOT_MATCHES_ALL)

    /** [html] without the sheet, so a page formatted twice carries it once. */
    fun without(html: String): String = own.replace(html, "")
}
