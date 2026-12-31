package app.m1k3.ai.assistant.ear

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The committed library is the one tools/ear/build.sh made from the committed source: a source changed without a
 * rebuild, or a library swapped by hand, fails here. It cannot tell that the build itself was honest.
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 */
class EarLibraryTest {
    private val app = File("..")

    private val recorded: Map<String, String> =
        File(app, "tools/ear/built.sha256").readLines().filter { it.isNotBlank() }.associate { it.substringAfter("  ") to it.substringBefore("  ") }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun `the library and what it was built from are as they were when it was built`() {
        val changed = recorded.filter { (path, hash) -> File(app, path).let { !it.isFile || sha256(it) != hash } }.keys
        assertEquals(emptySet(), changed, "run app/tools/ear/build.sh")
    }

    @Test
    fun `every source file and both libraries are on the record`() {
        val source = File(app, "third_party/tinyasr").let { root -> listOf("src", "include").flatMap { File(root, it).walk().filter(File::isFile) } }
        assertTrue(source.size > 15)
        assertEquals(emptyList(), source.map { it.relativeTo(app).path }.filterNot { it in recorded })
        for (abi in listOf("arm64-v8a", "x86_64")) assertTrue("composeApp/src/androidMain/jniLibs/$abi/libm1k3ear.so" in recorded)
    }

    @Test
    fun `the bridge's native names are in the library`() {
        val library = File(app, "composeApp/src/androidMain/jniLibs/arm64-v8a/libm1k3ear.so").readBytes().toString(Charsets.ISO_8859_1)
        val natives = EarNative::class.java.declaredMethods.map { it.name }.distinct()
        assertEquals(7, natives.size)
        assertEquals(emptyList(), natives.filterNot { "Java_app_m1k3_ai_assistant_ear_EarBridge_$it" in library })
    }
}
