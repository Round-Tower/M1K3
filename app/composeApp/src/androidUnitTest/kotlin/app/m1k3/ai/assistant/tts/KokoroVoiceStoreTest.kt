package app.m1k3.ai.assistant.tts

import app.m1k3.ai.assistant.ai.download.DownloadProgress
import app.m1k3.ai.domain.download.StoredDownloadConsent
import app.m1k3.ai.domain.tts.KokoroVoicePack
import app.m1k3.ai.domain.tts.VoicePackState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import java.io.File
import java.security.MessageDigest
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KokoroVoiceStoreTest {
    private val dir: File = createTempDirectory("kokoro-store").toFile()
    private val modelBytes = ByteArray(4_000) { (it % 251).toByte() }
    private val voiceBytes = ByteArray(1_000) { (it % 13).toByte() }
    private val model = pinned("model.onnx", modelBytes)
    private val voice = pinned("voice.bin", voiceBytes)
    private val fetched = mutableListOf<String>()

    private fun pinned(
        name: String,
        bytes: ByteArray,
    ) = KokoroVoicePack.PinnedFile(
        remotePath = name,
        localName = name,
        bytes = bytes.size.toLong(),
        sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
    )

    /** A downloader that writes [served] for each file, as the real one does on success. */
    private fun store(
        served: Map<String, ByteArray> = mapOf(model.localName to modelBytes, voice.localName to voiceBytes),
        failing: String? = null,
    ) = KokoroVoiceStore(
        modelsDir = dir,
        download = { file -> serve(file, served, failing) },
        files = listOf(model, voice),
        consent = consent,
    )

    private var accepted = emptySet<String>()
    private val consent = StoredDownloadConsent({ accepted }, { accepted = it })

    private fun serve(
        file: KokoroVoicePack.PinnedFile,
        served: Map<String, ByteArray>,
        failing: String?,
    ): Flow<DownloadProgress> =
        flow {
            fetched += file.localName
            emit(DownloadProgress.Starting(file.localName))
            if (failing == file.localName) {
                emit(DownloadProgress.Failed(file.localName, "HTTP 503"))
                return@flow
            }
            val bytes = served.getValue(file.localName)
            emit(DownloadProgress.InProgress(file.localName, bytes.size / 2L, bytes.size.toLong(), 50))
            File(dir, file.localName).writeBytes(bytes)
            emit(DownloadProgress.Complete(file.localName, File(dir, file.localName).absolutePath))
        }

    @Test
    fun `a phone without the files has no voice of its own`() {
        val store = store()

        assertFalse(store.isInstalled)
        assertEquals(VoicePackState.NotInstalled, store.state.value)
    }

    @Test
    fun `downloading both files and matching their hashes installs the voice`() =
        runTest {
            val store = store()

            store.installNow()

            assertTrue(store.isInstalled)
            assertEquals(VoicePackState.Installed, store.state.value)
            assertEquals(listOf("model.onnx", "voice.bin"), fetched)
            assertEquals(File(dir, "model.onnx").absolutePath, store.file(model).absolutePath)
        }

    @Test
    fun `a file whose contents do not match is thrown away`() =
        runTest {
            val tampered = modelBytes.copyOf().also { it[10] = 99 }
            val store = store(served = mapOf(model.localName to tampered, voice.localName to voiceBytes))

            store.installNow()

            assertIs<VoicePackState.Failed>(store.state.value)
            assertFalse(store.isInstalled)
            assertFalse(File(dir, "model.onnx").exists())
        }

    // The download manager refuses a file with no yes on record (Kev, 2026-12-11), and the voice
    // is two files: the touch that asks for the voice is the yes to both, and cancel takes both back.
    @Test
    fun `asking for the voice writes the yes for each of its files, and cancel takes them back`() {
        val store = store()

        store.install()
        assertEquals(setOf("kokoro:model.onnx", "kokoro:voice.bin"), accepted)

        store.cancel()
        assertEquals(emptySet(), accepted)
    }

    @Test
    fun `a download that fails says so in plain words and keeps nothing as installed`() =
        runTest {
            val store = store(failing = voice.localName)

            store.installNow()

            val failed = assertIs<VoicePackState.Failed>(store.state.value)
            assertFalse("503" in failed.message, failed.message)
            assertFalse(store.isInstalled)
        }

    @Test
    fun `a file that is already whole and correct is not fetched again`() =
        runTest {
            File(dir, "model.onnx").writeBytes(modelBytes)
            File(dir, "model.onnx.tmp").writeBytes(ByteArray(10))
            val store = store()

            store.installNow()

            assertEquals(listOf("voice.bin"), fetched)
            assertTrue(store.isInstalled)
            assertFalse(File(dir, "model.onnx.tmp").exists(), "a part-download beside a whole file is cleared")
        }

    @Test
    fun `a file of the right size and the wrong contents is fetched again`() =
        runTest {
            File(dir, "model.onnx").writeBytes(modelBytes.copyOf().also { it[0] = 7 })
            val store = store()

            assertFalse(store.isInstalled, "size alone is not trusted for a file the app did not check")
            store.installNow()

            assertEquals(listOf("model.onnx", "voice.bin"), fetched)
            assertTrue(store.isInstalled)
        }

    @Test
    fun `files checked once are trusted on the next launch without hashing them again`() =
        runTest {
            store().installNow()
            fetched.clear()

            val next = store()

            assertTrue(next.isInstalled)
            assertEquals(VoicePackState.Installed, next.state.value)
        }

    @Test
    fun `removing the voice deletes its files and tells whoever holds it open first`() =
        runTest {
            val store = store()
            store.installNow()
            var released = 0
            store.onRemove = { released++ }

            store.remove()

            assertEquals(1, released)
            assertFalse(store.isInstalled)
            assertEquals(VoicePackState.NotInstalled, store.state.value)
            assertFalse(File(dir, "model.onnx").exists())
            assertFalse(File(dir, "voice.bin").exists())
        }

    @Test
    fun `an old record does not vouch for a newly fetched file`() =
        runTest {
            // A record with no file beside it (a restored backup keeps the small record and not the model).
            File(dir, "${model.localName}.sha256").writeText(model.sha256)
            val wrong = ByteArray(modelBytes.size) { 7 }
            val store = store(served = mapOf(model.localName to wrong, voice.localName to voiceBytes))

            store.installNow()

            assertFalse(store.isInstalled)
            assertFalse(File(dir, "${model.localName}.sha256").exists(), "the old record is gone, so nothing reads as checked")
            assertFalse(File(dir, model.localName).exists())
        }
}
