package app.m1k3.ai.assistant.eval

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EvalResultTest {
    private fun sampleReport() =
        EvalRunReport(
            run =
                EvalRunMeta(
                    model = EvalModelKey.MINI,
                    thinkingRequested = false,
                    thinkingEffective = false,
                    cpuVariantRequested = "libggml-cpu-android_armv9.0_1.so",
                    cpuVariantLoaded = "libggml-cpu-android_armv9.0_1.so",
                    timestampMs = 1_755_000_000_000L,
                ),
            results =
                listOf(
                    EvalResult(
                        fixtureId = "chat-hello",
                        kind = "open-chat",
                        passed = true,
                        answer = "Hey there!",
                        toolsCalled = emptyList(),
                        chars = 10,
                        tokens = 4,
                        generateMs = 812,
                        firstTokenMs = 210,
                    ),
                    EvalResult(
                        fixtureId = "small-talk-capabilities",
                        kind = "small-talk",
                        passed = false,
                        failedChecks = listOf("called tool(s) when none were expected: [get_battery_level]"),
                        answer = "Checking your battery...",
                        toolsCalled = listOf("get_battery_level"),
                        chars = 25,
                        tokens = 6,
                        generateMs = 1400,
                    ),
                ),
        )

    @Test
    fun `round-trips through JSON`() {
        val report = sampleReport()
        val json = report.toJson()
        val parsed = parseEvalRunReport(json)

        assertEquals(report, parsed)
    }

    @Test
    fun `the load time rides in the run's facts, and a report written before it existed still reads`() {
        val timed = sampleReport().let { it.copy(run = it.run.copy(loadMs = 4_200)) }
        assertEquals(4_200L, parseEvalRunReport(timed.toJson()).run.loadMs)

        val older = sampleReport().toJson().replace(Regex(",?\\s*\"loadMs\"\\s*:\\s*null"), "")
        assertEquals(null, parseEvalRunReport(older).run.loadMs)
    }

    @Test
    fun `JSON carries the broken-logits shape a tripwire can read`() {
        val json = sampleReport().toJson()
        assertTrue(json.contains("armv9.0_1"))
        assertTrue(json.contains("cpuVariantLoaded"))
    }

    @Test
    fun `an errored fixture is representable without a passed verdict`() {
        val result =
            EvalResult(
                fixtureId = "tool-datetime",
                kind = "tool-use",
                passed = false,
                answer = "",
                chars = 0,
                tokens = 0,
                generateMs = 5,
                error = "engine init failed: no model file",
            )
        val json =
            EvalRunReport(
                run = sampleReport().run,
                results = listOf(result),
            ).toJson()
        val parsed = parseEvalRunReport(json)

        assertEquals("engine init failed: no model file", parsed.results.single().error)
    }

    @Test
    fun `a result keeps the turns before its question - asked and answered - to be read`() {
        val report =
            EvalRunReport(
                run = EvalRunMeta("m", null, false, null, null, 1L),
                results =
                    listOf(
                        EvalResult(
                            fixtureId = "mt-why",
                            kind = "multi-turn",
                            passed = true,
                            answer = "Because it has seeds.",
                            chars = 21,
                            tokens = 6,
                            generateMs = 10,
                            earlier = listOf(EvalExchange(asked = "Is a tomato a fruit?", answer = "A fruit.")),
                        ),
                    ),
            )
        val back = parseEvalRunReport(report.toJson())
        assertEquals(listOf(EvalExchange("Is a tomato a fruit?", "A fruit.")), back.results.single().earlier)
        // A file written before this field existed still reads.
        val old = report.toJson().replace(Regex(""",?\s*"earlier"\s*:\s*\[[\s\S]*?\]\s*(?=[,}])"""), "")
        assertEquals(emptyList(), parseEvalRunReport(old).results.single().earlier)
    }
}
