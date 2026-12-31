package app.m1k3.ai.assistant.tts

import app.m1k3.ai.assistant.ai.download.DownloadProgress
import app.m1k3.ai.assistant.ai.download.PinnedPackStore
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.tts.KokoroVoicePack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * M1K3's own voice on this phone: whether its two files are here, fetching
 * them when the user asks, and removing them. A file counts only after its
 * SHA-256 has matched the pinned one ([KokoroVoicePack]); a match is recorded
 * beside the file so the 86 MB model is not hashed again on every launch.
 *
 * The fetch goes through the app's one model downloader ([download]), so this
 * adds no network caller of its own.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. The rules are
 * unit-tested against a fake downloader. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later), after two independent reads (security, code review) —
 * a fetch deletes the old record before the file (tested), and a new download
 * waits for a cancelled one to finish stopping (not tested: the race is
 * between threads and the test dispatcher cannot show it).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the voice's two touches now write the person's yes
 * into the download ledger ([DownloadConsent]), because the download manager refuses any file that
 * is not in it; cancel takes the yes back. Nothing else changed. Confidence 0.7, as before.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — the code moved, unchanged, to [PinnedPackStore], which M1K3's ears share.
 */
class KokoroVoiceStore(
    modelsDir: File,
    download: (KokoroVoicePack.PinnedFile) -> Flow<DownloadProgress>,
    files: List<KokoroVoicePack.PinnedFile> = KokoroVoicePack.files,
    /** The record of what the person said yes to fetching; the download manager refuses a file not in it. */
    consent: DownloadConsent? = null,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : PinnedPackStore(modelsDir, download, files, ID, consent, scope) {
    companion object {
        private const val ID = "kokoro"

        /** The id a voice file is fetched and accepted under. */
        fun downloadId(pinned: KokoroVoicePack.PinnedFile): String = downloadId(ID, pinned)
    }
}
