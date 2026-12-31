package app.m1k3.ai.assistant.ui

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: Unknown. The entries lived inside `LicensesScreen` (MetaScreens.kt), unsigned apart from
 * the two Kokoro lines; this file is that list moved out so a test can read it, then corrected.
 * Context: what the app credits, as data. Corrected on 2026-12-05 against what ships:
 *   - versions now equal `gradle/libs.versions.toml` (`catalogKey` names the key a test checks);
 *   - gone, because the build no longer has them: CameraX, Ktor, Logback, ML Kit Vision and Text
 *     Recognition, Play Services Location, Health Connect, SceneView, Three.js, AndroidX Core as a
 *     declared library, and the Omabuarts, Quaternius and Mask models (only the fox ships);
 *   - added: llama.cpp, LiteRT-LM, Filament, JVector, the ML Kit Prompt API, AndroidX Activity,
 *     and the two bundled fonts;
 *   - changed: Kermit is Apache 2.0 and ONNX Runtime is MIT (their POMs say so; the screen had
 *     them the other way round), and the fox credits its animator, whose part is CC BY 4.0.
 * Sources read that day: each library's POM in the Gradle cache, the fonts' own name tables,
 * llama.cpp's LICENSE in the submodule, and the repo's NOTICE for the fox.
 * Confidence: 0.8 on what is listed. Not covered: transitive libraries, the downloaded brains
 * (Gemma, Qwen), JetBrains Mono (fetched by the system's font provider, not bundled), and
 * SQLCipher's exact terms (its POM gives only a link; "BSD" is carried over from before).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later) — JetBrains Mono is bundled now (three
 * weights, v2.304, OFL 1.1 read from the repository's OFL.txt) and credited; the Google Fonts
 * library that used to fetch it is gone from the build, and so is its entry. The line above
 * that says JetBrains Mono is "not covered" is superseded by this. Still not shipped with the
 * app: the OFL's own text for any of the three fonts; the screen credits them by name only.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (reading modes) — OpenDyslexic is bundled (Regular
 * and Bold, v0.920, the Mac app's two files) and credited: OFL 1.1, copyright Abbie Gonzalez,
 * both read from the font's own name table and the OFL file beside it in macos/M1K3App. That is
 * four bundled fonts now, still credited by name only.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (fox clips) — the fox's entry says what M1K3 changed
 * (two animations of its own, Sit and Lie), as CC BY 4.0 asks. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-16 — JVector's entry is gone with the library: the memory stack that
 * used it had no caller left, and the build no longer declares it.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — tinyasr and Silero VAD (M1K3's ears, ADR 0016), read from tinyasr's LICENSE
 * and README. Its training speech is CC BY 3.0, so it is credited too. Confidence 0.8.
 */

internal enum class LicenseType { CC0, CCBY, APACHE, MIT, BSD, OFL, TERMS }

internal data class LicenseEntry(
    val name: String,
    val license: String,
    val licenseType: LicenseType,
    val author: String,
    val version: String? = null,
    val description: String? = null,
    /** The key in `gradle/libs.versions.toml` that [version] must equal. */
    val catalogKey: String? = null,
)

internal data class LicenseGroup(
    val title: String,
    val entries: List<LicenseEntry>,
)

internal object LicenseCatalogue {
    private fun apache(
        name: String,
        author: String,
        version: String,
        catalogKey: String,
        description: String? = null,
    ) = LicenseEntry(name, "Apache 2.0", LicenseType.APACHE, author, version, description, catalogKey)

    val groups: List<LicenseGroup> =
        listOf(
            LicenseGroup(
                title = "3D Assets",
                entries =
                    listOf(
                        LicenseEntry(
                            name = "Fox (Khronos glTF Sample Assets)",
                            license = "CC0 1.0 + CC BY 4.0",
                            licenseType = LicenseType.CCBY,
                            author = "PixelMannen (model), tomkranis (rigging and animation)",
                            description =
                                "The model is CC0 1.0. The rigging and animation are CC BY 4.0. " +
                                    "Changed: M1K3 added the Sit and Lie animations, on the same rig.",
                        ),
                    ),
            ),
            LicenseGroup(
                title = "Fonts",
                entries =
                    listOf(
                        LicenseEntry("Doto", "OFL 1.1", LicenseType.OFL, "The Doto Project Authors"),
                        LicenseEntry("JetBrains Mono", "OFL 1.1", LicenseType.OFL, "The JetBrains Mono Project Authors"),
                        LicenseEntry(
                            "OpenDyslexic",
                            "OFL 1.1",
                            LicenseType.OFL,
                            "Abbie Gonzalez",
                            description = "The dyslexia-friendly reading face.",
                        ),
                        LicenseEntry("Silkscreen", "OFL 1.1", LicenseType.OFL, "The Silkscreen Project Authors"),
                    ),
            ),
            LicenseGroup(
                title = "Apache License 2.0",
                entries =
                    listOf(
                        apache("Kotlin & KMP", "JetBrains", "2.5.0", "kotlin"),
                        apache("Compose Multiplatform", "JetBrains", "1.13.0", "composeMultiplatform"),
                        apache("AndroidX Activity", "Google", "1.13.0", "androidx-activity"),
                        apache("AndroidX Lifecycle", "Google / JetBrains", "2.11.0", "androidx-lifecycle"),
                        apache("AndroidX Navigation", "Google / JetBrains", "2.10.0", "androidx-navigation"),
                        apache("AndroidX WorkManager", "Google", "2.12.0", "androidx-work"),
                        apache("AndroidX Security", "Google", "1.1.0", "androidx-security"),
                        apache("Koin", "Insert-Koin.io", "4.2.2", "koin-core"),
                        apache("SQLDelight", "CashApp", "2.4.1", "sqldelight"),
                        apache("Kermit Logging", "Touchlab", "2.2.0", "kermit"),
                        apache("kotlinx-serialization", "JetBrains", "1.13.0", "kotlinx-serialization"),
                        apache("kotlinx-coroutines", "JetBrains", "1.11.0", "kotlinx-coroutines"),
                        apache("kotlinx-datetime", "JetBrains", "0.8.0", "kotlinx-datetime"),
                        apache(
                            "LiteRT-LM",
                            "Google",
                            "0.20.1",
                            "litertlm",
                            description = "A second way to run the Big brain. On trial in debug builds.",
                        ),
                        apache("Filament", "Google", "1.81.1", "filament", description = "Draws the 3D fox."),
                        // Signed: Kev + claude-fable-5.2, 2026-12-04, for these two entries only (M1K3's voice). Prior: Unknown.
                        LicenseEntry(
                            "Kokoro-82M",
                            "Apache 2.0",
                            LicenseType.APACHE,
                            "hexgrad",
                            description = "M1K3's voice, with Daniel's voice file. Downloaded when you ask for it.",
                        ),
                        LicenseEntry(
                            "tinyasr",
                            "Apache 2.0",
                            LicenseType.APACHE,
                            "tinyasr contributors, Telegram Messenger",
                            description =
                                "M1K3's ears. Downloaded when you ask for them. " +
                                    "Trained mostly on YODAS v3 (ESPnet, CC BY 3.0).",
                        ),
                        LicenseEntry(
                            "misaki British English dictionary",
                            "Apache 2.0",
                            LicenseType.APACHE,
                            "hexgrad",
                            description = "How M1K3's voice pronounces 197,000 words.",
                        ),
                    ),
            ),
            LicenseGroup(
                title = "MIT License",
                entries =
                    listOf(
                        LicenseEntry(
                            "llama.cpp",
                            "MIT",
                            LicenseType.MIT,
                            "The ggml authors",
                            description = "Runs M1K3's brains on this phone.",
                        ),
                        LicenseEntry(
                            "ONNX Runtime",
                            "MIT",
                            LicenseType.MIT,
                            "Microsoft",
                            version = "1.32.0",
                            description = "Runs M1K3's voice.",
                            catalogKey = "onnxruntime",
                        ),
                        LicenseEntry(
                            "Silero VAD",
                            "MIT",
                            LicenseType.MIT,
                            "Silero Team",
                            description = "Tells speech from quiet, for M1K3's ears.",
                        ),
                    ),
            ),
            LicenseGroup(
                title = "BSD License",
                entries =
                    listOf(
                        LicenseEntry(
                            name = "SQLCipher",
                            license = "BSD",
                            licenseType = LicenseType.BSD,
                            author = "Zetetic LLC",
                            version = "4.21.0",
                            description = "Encrypted SQLite for Android",
                            catalogKey = "sqlcipher",
                        ),
                    ),
            ),
            LicenseGroup(
                title = "Other terms",
                entries =
                    listOf(
                        LicenseEntry(
                            name = "ML Kit GenAI Prompt API",
                            license = "ML Kit Terms",
                            licenseType = LicenseType.TERMS,
                            author = "Google",
                            version = "1.0.0-beta5",
                            description = "Talks to the phone's own model, where it has one. Not open source.",
                            catalogKey = "mlkit-genai-prompt",
                        ),
                    ),
            ),
        )
}
