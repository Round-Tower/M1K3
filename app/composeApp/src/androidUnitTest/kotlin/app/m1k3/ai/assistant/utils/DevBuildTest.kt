package app.m1k3.ai.assistant.utils

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: DevBuild lets the R8 `optimized` build keep what a Debug build says and offers (the
 * model behind each brain, Big's second engine, the fox switch, a kept log). The store's build
 * must never be one, so the flag each build type sets is pinned here, read off the build file.
 * Confidence: 0.6 (it reads the build script's text, not a built app; the built `optimized` app
 * is checked on the emulator and a store build is not produced in this repo's CI).
 */
class DevBuildTest {
    private val script = File("build.gradle.kts").readText()

    /** The value of m1k3_dev_build set inside the build type opened by [opener]; the last one wins, as in Gradle. */
    private fun flag(opener: String): String? {
        val start = script.indexOf(opener)
        require(start >= 0) { "no build type opened by $opener" }
        var depth = 0
        var end = start
        for (i in script.indexOf('{', start) until script.length) {
            if (script[i] == '{') depth++
            if (script[i] == '}') depth--
            if (depth == 0) {
                end = i
                break
            }
        }
        return Regex("""resValue\("bool", "m1k3_dev_build", "(true|false)"\)""").findAll(script.substring(start, end)).lastOrNull()?.groupValues?.get(1)
    }

    @Test
    fun `the store's build is never a developer's build`() {
        assertEquals("false", flag("""getByName("release") {"""))
    }

    @Test
    fun `debug and the optimized build are`() {
        assertEquals("true", flag("""getByName("debug") {"""))
        assertEquals("true", flag("""create("optimized") {"""))
    }
}
