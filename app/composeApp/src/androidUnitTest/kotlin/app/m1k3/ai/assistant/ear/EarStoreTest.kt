package app.m1k3.ai.assistant.ear

import app.m1k3.ai.assistant.ai.download.DownloadProgress
import app.m1k3.ai.domain.download.StoredDownloadConsent
import app.m1k3.ai.domain.ear.EarPack
import app.m1k3.ai.domain.tts.VoicePackState
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * What is the ears' own in the store they share with the voice; KokoroVoiceStoreTest holds the shared rules.
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 */
class EarStoreTest {
    private val dir: File = createTempDirectory("ears").toFile()
    private var accepted = emptySet<String>()
    private val asked = mutableListOf<String>()

    private fun store(write: (File) -> Unit = {}) =
        EarStore(
            modelsDir = dir,
            download = { pinned ->
                flow {
                    asked += pinned.localName
                    write(File(dir, pinned.localName))
                    emit(DownloadProgress.Complete(pinned.localName, ""))
                }
            },
            consent = StoredDownloadConsent({ accepted }, { accepted = it }),
        )

    @Test
    fun `the yes is written under the ears' own name, for each file, and taken back by cancel`() {
        val store = store()
        store.install()
        assertEquals(EarPack.files.map { "ears:${it.localName}" }.toSet(), accepted)
        store.cancel()
        assertEquals(emptySet(), accepted)
    }

    @Test
    fun `a file of the right size that is not the pinned one is thrown away, and there are no ears`() =
        runTest {
            val store = store { it.writeBytes(ByteArray(EarPack.files.first { file -> file.localName == it.name }.bytes.toInt())) }
            store.installNow()
            assertIs<VoicePackState.Failed>(store.state.value)
            assertNull(store.files())
            assertEquals(listOf(EarPack.recogniser.localName), asked)
            assertEquals(emptyList(), dir.list().orEmpty().toList())
        }

    @Test
    fun `both files with their records are the ears`() {
        for (pinned in EarPack.files) {
            java.io.RandomAccessFile(File(dir, pinned.localName), "rw").use { it.setLength(pinned.bytes) }
            File(dir, "${pinned.localName}.sha256").writeText(pinned.sha256)
        }
        assertEquals(File(dir, EarPack.recogniser.localName) to File(dir, EarPack.speechOrQuiet.localName), store().files())
    }
}
