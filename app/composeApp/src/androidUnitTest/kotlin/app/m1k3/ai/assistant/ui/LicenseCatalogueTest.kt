package app.m1k3.ai.assistant.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file)
 * Context: the Licenses screen had drifted from the build: old version numbers, eight libraries
 * that had left, four that had arrived without credit, two licences that disagreed with the
 * packages' own files, and the fox's animator uncredited. These tests tie the screen to the
 * version catalogue and to the files that ship, so the next bump fails here first.
 * Confidence: 0.8. Each licence was read from the package's POM, the font's name table, the
 * submodule's LICENSE or the repo's NOTICE on 2026-12-05. Transitive libraries are not covered.
 */
class LicenseCatalogueTest {
    private val entries = LicenseCatalogue.groups.flatMap { it.entries }

    /** `[versions]` of the build's catalogue. Unit tests run from the module folder. */
    private val catalogue: Map<String, String> =
        File("../gradle/libs.versions.toml")
            .readLines()
            .dropWhile { it.trim() != "[versions]" }
            .drop(1)
            .takeWhile { !it.trim().startsWith("[") }
            .mapNotNull { Regex("""^([A-Za-z0-9-]+)\s*=\s*"([^"]+)"""").find(it.trim()) }
            .associate { it.groupValues[1] to it.groupValues[2] }

    private fun entry(name: String): LicenseEntry =
        assertNotNull(entries.firstOrNull { it.name.contains(name, ignoreCase = true) }, "$name is not credited")

    @Test
    fun `every version shown is the one the build uses`() {
        assertTrue(catalogue.size > 10, "the version catalogue was not read")
        entries.filter { it.version != null }.forEach { shown ->
            val key = assertNotNull(shown.catalogKey, "${shown.name} shows a version with nothing to check it against")
            assertEquals(catalogue[key], shown.version, "${shown.name} is out of step with $key")
        }
    }

    @Test
    fun `the libraries the build declares are credited`() {
        val required =
            listOf(
                "kotlin", "composeMultiplatform", "koin-core", "sqldelight", "kermit", "onnxruntime",
                "sqlcipher", "jvector", "filament", "litertlm", "mlkit-genai-prompt", "androidx-work",
                "androidx-security", "kotlinx-serialization", "kotlinx-coroutines", "kotlinx-datetime",
            )
        val credited = entries.mapNotNull { it.catalogKey }.toSet()
        assertEquals(emptyList(), required.filterNot { it in credited })
        assertEquals(LicenseType.MIT, entry("llama.cpp").licenseType)
    }

    @Test
    fun `a library that left the build has left the screen`() {
        val gone = listOf("CameraX", "Ktor", "Logback", "ML Kit Vision", "Text Recognition", "Play Services", "Health Connect", "SceneView", "Three.js")
        assertEquals(emptyList(), gone.filter { name -> entries.any { it.name.contains(name, ignoreCase = true) } })
    }

    @Test
    fun `licences are the ones the packages declare`() {
        assertEquals(LicenseType.APACHE, entry("Kermit").licenseType)
        assertEquals(LicenseType.MIT, entry("ONNX Runtime").licenseType)
        assertEquals(LicenseType.TERMS, entry("ML Kit").licenseType)
    }

    @Test
    fun `every bundled font is credited under the Open Font License`() {
        val families =
            File("src/androidMain/res/font")
                .listFiles { file -> file.extension in setOf("ttf", "otf") }
                .orEmpty()
                .map { it.name.substringBefore('_') }
                .distinct()
        assertTrue(families.isNotEmpty(), "no bundled fonts were found")
        families.forEach { assertEquals(LicenseType.OFL, entry(it).licenseType, it) }
    }

    @Test
    fun `every bundled model credits the people who made it`() {
        val models = File("src/androidMain/assets/companions").listFiles { file -> file.extension == "glb" }.orEmpty()
        assertEquals(listOf("fox.glb"), models.map { it.name }, "a new model needs its own credit and a line here")
        val fox = entry("Fox")
        assertTrue("PixelMannen" in fox.author && "tomkranis" in fox.author, fox.author)
        assertTrue("CC BY 4.0" in fox.license, "the rigging and animation are CC BY 4.0, which asks for credit")
    }
}
