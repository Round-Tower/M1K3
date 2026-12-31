package app.m1k3.ai.assistant.ear

import app.m1k3.ai.assistant.ai.download.DownloadProgress
import app.m1k3.ai.assistant.ai.download.PinnedPackStore
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.ear.EarPack
import app.m1k3.ai.domain.tts.KokoroVoicePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import java.io.File

/** M1K3's ears as files on this phone ([EarPack]). Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8. */
class EarStore(
    modelsDir: File,
    download: (KokoroVoicePack.PinnedFile) -> Flow<DownloadProgress>,
    consent: DownloadConsent? = null,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : PinnedPackStore(modelsDir, download, EarPack.files, ID, consent, scope) {
    /** The two files [Ear] opens, once both are here and checked. */
    fun files(): Pair<File, File>? = if (isInstalled) file(EarPack.recogniser) to file(EarPack.speechOrQuiet) else null

    companion object {
        private const val ID = "ears"

        fun downloadId(pinned: KokoroVoicePack.PinnedFile): String = downloadId(ID, pinned)
    }
}
