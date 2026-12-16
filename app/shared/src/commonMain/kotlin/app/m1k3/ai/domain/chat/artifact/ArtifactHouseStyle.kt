// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the Mac has an ArtifactHouseStyle.swift of its
// own, a different sheet with the same job).
// Context: Kev: "can we give the websites a style guide? Like, a minimal, good looking template, pixel titles, with
// serif font, textured off white / black background, with good typography and spacing". A phone brain asked for a
// page spent most of its words on CSS (six pages, 133 to 675 tokens) and its taste varied. With the look in the app,
// the brain writes the words and the structure, and every page looks like M1K3 made it.
// Confidence: 0.7. Seen on the emulator; the palette and the spacing are mine and are Kev's to change.
// Review: Kev + claude-fable-5.2, 2026-12-16 — Kev: "this could be a really nice feature for interactive learning,
// visualization, and content summarisation". No script runs in a sealed page, so the sheet does the doing: a tapped
// answer is marked and the score counted by CSS alone (`:has`, `:checked`, counters), a ticked line is struck, a
// list of dates is a timeline, a `<progress>` is a bar. The briefs in MakingAsk write to these hooks.
// Review: Kev + claude-fable-5.2, 2026-12-16 (accessibility pass) — Kev, of the first cut: "some of the pixel fonts
// there are too heavy and unreadable... Let's do an accessibility pass". The pixel face was on every heading, label
// and mark, bold and in capitals. It is now the page's title and nothing else, in the lighter weight, and not at all
// for a person who reads in OpenDyslexic. Everything else is in the person's own reading face (ReadingMode, as the
// chat's answers are), in sentence case and upright. Text colours are held to AA against their grounds by a test; a
// mark says "Right" or "Not quite" in words and a sign, never by colour alone; what is tapped is 48 pixels high or
// more and shows where the focus is. The same pass fixed the finished-quiz signal: its rules put a `:has()` inside a
// `:has()`, which the engine drops whole (the second code review read it; no test had). Confidence: 0.7, as before:
// the numbers are tested, how it reads is Kev's to say on a phone.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.ReadingMode
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The look of every page M1K3 writes: a classless stylesheet put ahead of whatever the page brought, so plain
 * elements (`<h1>`, `<p>`, `<section>`, `<details>`, `<table>`) come out set, and a page's own `<style>` still wins.
 *
 * The page is sealed ([ArtifactSandboxPolicy]) and can load nothing, so nothing here is fetched: the faces are handed
 * over by the app as base64 and set as `data:` fonts, and the paper's grain is an SVG in a `data:` address. The CSP
 * lets both in (`font-src data:`, `img-src data:`) and nothing else.
 */
object ArtifactHouseStyle {
    const val ID = "m1k3-house"

    /**
     * The pixel face for a page's title, as base64 TrueType: the lighter of its two weights. Asked for when a sheet
     * is built (the app owns the font file and reads it once); null where there is none, and the title is then set
     * in the reading face like everything else.
     */
    var pixelFont: () -> String? = { null }

    /** OpenDyslexic, as base64 OpenType, for a person who reads in it ([ReadingMode.DYSLEXIA]). */
    var dyslexiaFont: () -> String? = { null }

    /**
     * The colours of a page, light or dark. What words are set in ([ink], [soft], [mark], [good], [miss]) is held to
     * [AA] against both grounds ([paper], [card]), and the [edge] of a thing to tap to [AA_EDGE]; [rule] is a hairline
     * that carries no meaning.
     */
    data class Palette(
        val paper: String,
        val card: String,
        val ink: String,
        val soft: String,
        val rule: String,
        val edge: String,
        val mark: String,
        val good: String,
        val miss: String,
    )

    val LIGHT =
        Palette(paper = "#f3eee4", card = "#faf6ee", ink = "#1c1a17", soft = "#5f584e", rule = "#cdc3b1", edge = "#8a8171", mark = "#96431f", good = "#1f6b3f", miss = "#a33a2a")
    val DARK =
        Palette(paper = "#0c0b0a", card = "#161412", ink = "#ebe5d9", soft = "#a39a8c", rule = "#3a3630", edge = "#7a7266", mark = "#e8905e", good = "#7ccf9b", miss = "#f09a8a")

    /** The least contrast words may have with their ground (WCAG 2.1 AA, 1.4.3). */
    const val AA = 4.5

    /** The least contrast the edge of a control may have with what is around it (WCAG 2.1 AA, 1.4.11). */
    const val AA_EDGE = 3.0

    /** The WCAG contrast ratio of two `#rrggbb` colours: 1 for the same colour, 21 for black on white. */
    fun contrast(
        a: String,
        b: String,
    ): Double {
        fun channel(hex: String): Double {
            val c = hex.toInt(16) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }

        fun luminance(colour: String): Double {
            val h = colour.removePrefix("#")
            return 0.2126 * channel(h.substring(0, 2)) + 0.7152 * channel(h.substring(2, 4)) + 0.0722 * channel(h.substring(4, 6))
        }
        val lighter = maxOf(luminance(a), luminance(b))
        val darker = minOf(luminance(a), luminance(b))
        return (lighter + 0.05) / (darker + 0.05)
    }

    /**
     * The page's text size, in percent, for a phone whose font size is set to [fontScale] (1 is the phone's default):
     * the page follows it as the chat does. Held between 85 and 200, the range Android's own setting covers.
     */
    fun textZoom(fontScale: Float): Int = if (fontScale.isNaN()) 100 else (fontScale * 100).roundToInt().coerceIn(85, 200)

    /** The root's size in CSS pixels: what a rem is, before the phone's font size scales it. */
    private const val ROOT_PX = 16f

    /** [value] to three places, as CSS writes a number. */
    private fun thousandths(value: Float): String = ((value * 1000).roundToInt() / 1000.0).toString()

    /** A square of fine noise, drawn in [rgb] at [alpha]: the tooth of paper, or of a dark screen. */
    private fun grain(
        rgb: String,
        alpha: String,
    ): String =
        "url(\"data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' width='180' height='180'>" +
            "<filter id='n'><feTurbulence type='fractalNoise' baseFrequency='.85' numOctaves='2' stitchTiles='stitch'/>" +
            "<feColorMatrix values='0 0 0 0 $rgb  0 0 0 0 $rgb  0 0 0 0 $rgb  0 0 0 $alpha 0'/></filter>" +
            "<rect width='100%25' height='100%25' filter='url(%23n)'/></svg>\")"

    private fun vars(
        palette: Palette,
        grain: String,
    ): String =
        "--paper: ${palette.paper}; --card: ${palette.card}; --ink: ${palette.ink}; --soft: ${palette.soft}; --rule: ${palette.rule}; " +
            "--edge: ${palette.edge}; --mark: ${palette.mark}; --good: ${palette.good}; --miss: ${palette.miss}; --grain: $grain;"

    /** The face words are read in: the person's own reading mode, as the chat's answers are. */
    private fun readingFace(mode: ReadingMode): String =
        when (mode) {
            ReadingMode.SERIF -> "Georgia, \"Noto Serif\", \"Times New Roman\", serif"
            ReadingMode.DYSLEXIA -> "\"M1K3 Dyslexic\", system-ui, Roboto, sans-serif"
            // Bold word starts are the chat's own drawing; a page in that mode is set in the system face.
            ReadingMode.STANDARD, ReadingMode.BIONIC -> "system-ui, Roboto, \"Helvetica Neue\", Arial, sans-serif"
        }

    /**
     * The rules that tell the app something was done ([PageFeel]): each sets a picture at an address only the app
     * answers, and applies only once the thing is done. A question, a card and a ticked line each have an address
     * of their own up to [PageFeel.SLOTS], so the same sound is asked for afresh each time.
     */
    private fun signals(): String =
        buildString {
            for (n in 1..PageFeel.SLOTS) {
                appendLine("""label:has(input[name="q$n"][value="right"]:checked) { background-image: url(${PageFeel.url("right", n)}); }""")
                // Each answer of each question has an address of its own: asked a second time for the same one, the
                // view does not ask again, and a second wrong answer was silent (the emulator, 2026-12-16).
                for (k in 1..PageFeel.ANSWERS) {
                    appendLine("""label:nth-of-type($k):has(input[name="q$n"]:checked:not([value="right"])) { background-image: url(${PageFeel.url("wrong", (n - 1) * PageFeel.ANSWERS + k)}); }""")
                }
                appendLine("""body > details:nth-of-type($n)[open] > summary, section > details:nth-of-type($n)[open] > summary { background-image: url(${PageFeel.url("turn", n)}); }""")
                appendLine("""li:nth-of-type($n) > label:has(input[type="checkbox"]:checked), label:nth-of-type($n):has(> input[type="checkbox"]:checked) { background-image: url(${PageFeel.url("tick", n)}); }""")
            }
            // Every question answered, and every one right: said on the score line, which is the last thing drawn.
            // A `:has()` may not sit inside a `:has()` (the engine drops the rule), so "every question" is spelt out
            // for each length a quiz can be: it has a question n and none after it, and each of the n is answered.
            // The questions are found by the name the brief gives them (q1, q2, ...), wherever they sit in the page.
            fun whole(
                n: Int,
                answered: (Int) -> String,
            ) = """body:has(input[name="q$n"]):not(:has(input[name="q${n + 1}"]))""" + (1..n).joinToString("") { ":has(${answered(it)})" } + "::after"
            for (n in 1..PageFeel.SLOTS) {
                appendLine("""${whole(n) { "input[name=\"q$it\"]:checked" }} { background-image: url(${PageFeel.url("finished")}); }""")
            }
            // Perfect comes after finished and is the more exact rule, so it is asked for instead of it, not as well.
            for (n in 1..PageFeel.SLOTS) {
                appendLine("""${whole(n) { "input[name=\"q$it\"][value=\"right\"]:checked" }} { background-image: url(${PageFeel.url("perfect")}); }""")
            }
        }.trimEnd()

    /** The sheet, for a person who reads in [mode]. */
    fun css(mode: ReadingMode = ReadingMode.default): String {
        val dyslexic = mode == ReadingMode.DYSLEXIA
        // The pixel face is not put in front of a person who has asked for letters that are easier to tell apart.
        val pixel = if (dyslexic) null else pixelFont()
        val reading = if (dyslexic) dyslexiaFont() else null
        val faces =
            pixel?.let { "@font-face { font-family: \"M1K3 Pixel\"; src: url(data:font/ttf;base64,$it) format(\"truetype\"); font-display: block; }\n" }.orEmpty() +
                reading?.let { "@font-face { font-family: \"M1K3 Dyslexic\"; src: url(data:font/otf;base64,$it) format(\"opentype\"); font-display: block; }\n" }.orEmpty()
        val face = readingFace(mode)
        val title =
            if (pixel != null) {
                "font-family: \"M1K3 Pixel\", $face; font-weight: 400; font-size: 1.5rem; line-height: 1.4;"
            } else {
                "font-weight: 700; font-size: 1.7rem; line-height: 1.25;"
            }
        // The size is the chat's own for this mode (17 as a rule, 15 for OpenDyslexic, which is a wide face), and
        // OpenDyslexic keeps the chat's room between its lines and letters (ChatTypography.DYSLEXIA). Other faces get a
        // page's line, roomier than a chat bubble's.
        val type = mode.typography
        val spacing =
            if (dyslexic) {
                "line-height: ${thousandths(type.lineHeightSp / type.bodySizeSp)}; letter-spacing: ${thousandths(type.trackingSp / type.bodySizeSp)}em;"
            } else {
                "line-height: 1.68;"
            }
        return faces +
            """
            :root { color-scheme: light dark; ${vars(LIGHT, grain("0", ".07"))} }
            @media (prefers-color-scheme: dark) { :root { ${vars(DARK, grain("1", ".05"))} } }
            @media (prefers-reduced-motion: reduce) { * { animation: none !important; transition: none !important; scroll-behavior: auto !important; } }
            * { box-sizing: border-box; }
            html { background-color: var(--paper); background-image: var(--grain); -webkit-text-size-adjust: 100%; }
            body { margin: 0 auto; max-width: 36rem; padding: 2.75rem 1.4rem 4.5rem; color: var(--ink); font-family: $face; font-size: ${thousandths(type.bodySizeSp / ROOT_PX)}rem; $spacing overflow-wrap: break-word; }
            h1 { $title margin: 0 0 .6em; }
            h2 { font-size: 1.3rem; font-weight: 700; line-height: 1.3; color: var(--mark); margin: 2.4em 0 .6em; }
            h3, h4 { font-size: 1.1rem; font-weight: 700; line-height: 1.35; margin: 1.8em 0 .5em; }
            p, ul, ol, blockquote, table, pre, details, figure { margin: 0 0 1.15em; }
            ul, ol { padding-left: 1.35em; }
            li { margin: .4em 0; }
            li::marker { color: var(--mark); }
            a { color: var(--mark); text-decoration-thickness: .08em; text-underline-offset: .18em; }
            strong, b { font-weight: 700; }
            em, i, cite, dfn, address { font-style: normal; font-weight: 700; }
            small, figcaption { color: var(--soft); font-size: .94em; }
            hr { border: 0; border-top: 1px solid var(--rule); margin: 2.6rem 0; }
            header { margin: 0 0 2.6rem; padding: 0 0 1.6rem; border-bottom: 1px solid var(--rule); }
            header p { margin: 0; color: var(--soft); font-size: 1.12rem; }
            section, article { margin: 0 0 2.2rem; }
            footer { margin: 3.2rem 0 0; padding: 1.1rem 0 0; border-top: 1px solid var(--rule); color: var(--soft); font-size: .94rem; }
            blockquote { padding: .15em 0 .15em 1.1em; border-left: 3px solid var(--mark); color: var(--soft); }
            details { border: 2px solid var(--edge); border-radius: 10px; background-color: var(--card); }
            summary { cursor: pointer; font-weight: 700; line-height: 1.5; min-height: 3rem; padding: .8rem 1.05rem; }
            summary::marker { color: var(--mark); }
            details > :not(summary) { margin: 0 1.05rem .95rem; }
            table { width: 100%; border-collapse: collapse; font-size: .97rem; }
            th, td { text-align: left; padding: .55em .6em; border-bottom: 1px solid var(--rule); vertical-align: top; }
            th { font-weight: 700; color: var(--soft); }
            code, pre, kbd { font-family: ui-monospace, monospace; font-size: .92em; }
            pre { overflow: auto; padding: 1em; background-color: var(--card); border: 1px solid var(--rule); border-radius: 10px; }
            img, svg, video { max-width: 100%; height: auto; }
            ::selection { background-color: var(--mark); color: var(--paper); }
            :focus-visible { outline: 3px solid var(--mark); outline-offset: 2px; border-radius: 6px; }
            aside { margin: 0 0 1.6rem; padding: .95rem 1.1rem; border: 2px solid var(--mark); border-radius: 10px; background-color: var(--card); }
            aside > :last-child { margin-bottom: 0; }
            mark { background-color: var(--mark); color: var(--paper); padding: 0 .2em; border-radius: 3px; }
            dl { display: grid; gap: .7rem; }
            dt { font-weight: 700; color: var(--mark); }
            dd { margin: 0; padding: 0 0 .7rem; border-bottom: 1px solid var(--rule); }
            ol { counter-reset: step; list-style: none; padding-left: 0; }
            ol > li { counter-increment: step; position: relative; padding-left: 2.4rem; margin: .7em 0; }
            ol > li::before { content: counter(step) "."; position: absolute; left: 0; top: 0; font-weight: 700; color: var(--mark); }
            ol:has(> li > time) > li { padding: 0 0 1.1rem 1.4rem; margin: 0 0 0 .35rem; border-left: 2px solid var(--edge); }
            ol:has(> li > time) > li::before { content: ""; left: -.42rem; top: .5em; width: .7rem; height: .7rem; border-radius: 50%; background-color: var(--mark); }
            time { display: block; font-weight: 700; color: var(--mark); }
            progress, meter { display: block; width: 100%; height: .9rem; margin: .35rem 0 .2rem; border: 1px solid var(--edge); border-radius: 99px; overflow: hidden; background-color: var(--card); -webkit-appearance: none; appearance: none; }
            progress::-webkit-progress-bar { background-color: var(--card); }
            progress::-webkit-progress-value { background-color: var(--mark); border-radius: 99px; }
            ul:has(> li > progress), ul:has(> li > meter), ul:has(> li > label) { list-style: none; padding-left: 0; }
            ul:has(> li > progress) > li, ul:has(> li > meter) > li { margin: .9em 0; }
            body { counter-reset: asked right; }
            fieldset { counter-increment: asked; margin: 0 0 1.4rem; padding: 1rem 1.05rem 1.05rem; border: 1px solid var(--rule); border-radius: 12px; background-color: var(--card); min-width: 0; }
            legend { float: left; width: 100%; padding: 0; margin: 0 0 .7rem; font-weight: 700; font-size: 1.1rem; line-height: 1.5; }
            legend + * { clear: both; }
            label { display: grid; grid-template-columns: auto 1fr auto; align-items: start; gap: .3rem .65rem; min-height: 3rem; padding: .7rem .8rem; margin: .5rem 0; border: 2px solid var(--edge); border-radius: 10px; cursor: pointer; }
            input[type="radio"], input[type="checkbox"] { width: 1.3rem; height: 1.3rem; margin: .2rem 0 0; accent-color: var(--mark); }
            input[value="right"]:checked { counter-increment: right; }
            label::after { font-weight: 700; white-space: nowrap; }
            label:has(input[value="right"]:checked) { border-color: var(--good); }
            label:has(input[value="right"]:checked)::after { content: "\2713  Right"; color: var(--good); }
            label:has(input[type="radio"]:checked:not([value="right"])) { border-color: var(--miss); }
            label:has(input[type="radio"]:checked:not([value="right"]))::after { content: "\2715  Not quite"; color: var(--miss); }
            fieldset:has(input[type="radio"]:checked:not([value="right"])) label:has(input[value="right"]:not(:checked)) { border-color: var(--good); border-style: dashed; }
            fieldset:has(input[type="radio"]:checked:not([value="right"])) label:has(input[value="right"]:not(:checked))::after { content: "\2713  The answer"; color: var(--good); }
            fieldset > details { margin: .8rem 0 0; background-color: transparent; }
            body:has(fieldset input[value="right"])::after { content: "Score: " counter(right) " of " counter(asked); display: block; margin: 2.4rem 0 0; padding: 1rem 0 0; border-top: 1px solid var(--rule); font-weight: 700; font-size: 1.2rem; }
            label:has(input[type="checkbox"]:checked) { color: var(--soft); text-decoration: line-through; }
            label, summary, body::after { background-repeat: no-repeat; background-size: 0 0; }
            """.trimIndent() + "\n" + signals()
    }

    /** The sheet as the one element a page carries it in. */
    fun styleTag(mode: ReadingMode = ReadingMode.default): String = "<style id=\"$ID\">${css(mode)}</style>"

    private val own = Regex("<style id=\"$ID\">.*?</style>\\n?", RegexOption.DOT_MATCHES_ALL)

    /** [html] without the sheet, so a page formatted twice carries it once. */
    fun without(html: String): String = own.replace(html, "")
}
