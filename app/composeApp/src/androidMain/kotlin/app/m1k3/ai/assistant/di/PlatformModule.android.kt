package app.m1k3.ai.assistant.di

import android.content.Context
import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.LlamaCppEngine
import app.m1k3.ai.assistant.ai.download.HttpModelDownloadManager
import app.m1k3.ai.assistant.ai.download.ModelDownloadWorker
import app.m1k3.ai.assistant.ai.ondevice.AndroidSystemBrainProbe
import app.m1k3.ai.assistant.ai.ondevice.GeminiNanoEngine
import app.m1k3.ai.assistant.app.AndroidDatabaseInitializer
import app.m1k3.ai.assistant.app.IDatabaseInitializer
import app.m1k3.ai.assistant.app.InitializationViewModel
import app.m1k3.ai.assistant.app.LoggerAdapter
import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import app.m1k3.ai.assistant.database.AndroidDatabaseFactory
import app.m1k3.ai.assistant.database.DatabaseConfig
import app.m1k3.ai.assistant.database.DatabaseFactory
import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.embedding.EmbeddingEngine
import app.m1k3.ai.assistant.embedding.EmbeddingEngineManager
import app.m1k3.ai.assistant.embedding.EmbeddingEngineManagerImpl
import app.m1k3.ai.assistant.embedding.MaEmbeddingEngine
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.history.ExportManager
import app.m1k3.ai.assistant.history.HistoryViewModel
import app.m1k3.ai.assistant.history.SearchRepository
import app.m1k3.ai.assistant.memory.MemoryManager
import app.m1k3.ai.assistant.onboarding.OnboardingDownloadState
import app.m1k3.ai.assistant.onboarding.OnboardingViewModel
import app.m1k3.ai.assistant.platform.DateTimeProvider
import app.m1k3.ai.assistant.platform.DeviceInfoProvider
import app.m1k3.ai.assistant.platform.DeviceInfoProviderInterface
import app.m1k3.ai.assistant.platform.PreferencesStore
import app.m1k3.ai.assistant.platform.PreferencesStoreInterface
import app.m1k3.ai.assistant.tools.AndroidToolRegistry
import app.m1k3.ai.assistant.tts.AudioEffectsProcessor
import app.m1k3.ai.assistant.tts.AudioPlayer
import app.m1k3.ai.assistant.tts.KokoroTtsEngine
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import kotlinx.coroutines.flow.map
import app.m1k3.ai.assistant.voice.KokoroOrPlatformSpeaker
import app.m1k3.ai.assistant.voice.Speaker
import app.m1k3.ai.assistant.voice.TextToSpeechSpeaker
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.MiniBrain
import app.m1k3.ai.domain.ai.ModelDownloadManager
import app.m1k3.ai.domain.ai.SystemBrainProbe
import app.m1k3.ai.domain.ai.SystemBrainResolver
import app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder
import app.m1k3.ai.domain.platform.DateTimeProviderInterface
import app.m1k3.ai.domain.platform.DeviceTier
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.tts.TtsEngine
import app.m1k3.ai.domain.tts.Voice
import app.m1k3.ai.domain.usecases.chat.LlmOutputProcessor
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.core.module.dsl.*
import org.koin.dsl.module

/**
 * Resolves the brain this phone is set to ([app.m1k3.ai.domain.ai.BrainConfig]): onboarding's
 * pick, and since 2026-12-07 whichever brain last came up in the chat (Kev: "let's persist the
 * model choice across opens"). The saved keys and their mapping live in BrainConfig; this is the
 * ONE place the launch path reads it — both the
 * real [BaseLlmEngine] and [ChatScreenViewModel]'s initial UI state (what
 * Settings' Brain section shows as selected) read it from here, so they
 * can never drift apart the way they used to (Settings showing "Lil" while
 * the tier the user actually picked, and the engine actually loaded, was
 * Mini — a hardcoded [LlmModel.default] in `ChatUiState` vs. this same
 * prefs-driven resolution done a second time, separately, for the engine).
 */
private fun resolveSelectedModel(prefs: PreferencesStoreInterface): LlmModel =
    app.m1k3.ai.domain.ai
        .PrefsBrainConfigStore(prefs)
        .read()
        .tier.model

/**
 * Android platform module
 *
 * Provides Android-specific dependencies:
 * - SQLDelight Android driver
 * - Android Context
 * - AI Engines (LlamaCppEngine — the real chat path. ML Kit GenAI/OnDeviceAi
 *   was a parallel engine never wired into ChatScreenViewModel; cut 2026-08.)
 */
actual val platformModule =
    module {
        /**
         * DatabaseFactory for Android — SQLCipher-backed encrypted DB.
         *
         * First cold-start after shipping SQLCipher runs a one-shot wipe of the
         * legacy plaintext DB so SupportOpenHelperFactory doesn't try to open
         * unencrypted bytes. In active development with no prod users; the
         * wipe is idempotent and gated on a SharedPreferences marker.
         */
        single { AndroidDatabaseFactory(get<Context>()) }
        single {
            wipeLegacyPlaintextDbIfNeeded(get<Context>())
            DatabaseFactory(driver = get<AndroidDatabaseFactory>().buildEncryptedDriver())
        }

        // ===== Platform Abstractions =====

        /**
         * DeviceInfoProvider
         *
         * Provides device information for adaptive generation:
         * - RAM for token limit scaling
         * - Device model for debugging
         * - Battery level for power-aware generation
         */
        single<DeviceInfoProviderInterface> {
            DeviceInfoProvider(get<Context>())
        }

        /**
         * DateTimeProvider
         *
         * Provides date/time context for prompts:
         * - Current time for context-aware greetings
         * - Locale for formatting
         */
        single<DateTimeProviderInterface> {
            DateTimeProvider()
        }

        /**
         * PreferencesStore
         *
         * SharedPreferences wrapper for feature flags and settings.
         * Thread-safe with reactive observation support.
         */
        single<PreferencesStoreInterface> {
            PreferencesStore(get<Context>())
        }

        // ===== Embedding Engine =====

        /**
         * EmbeddingEngineManager
         *
         * Manages lifecycle and initialization of embedding engines.
         * Provides thread-safe singleton pattern with lazy model loading.
         *
         * Must call initialize() in MainActivity to load the ONNX model.
         */
        single<EmbeddingEngineManager> {
            EmbeddingEngineManagerImpl(get<Context>(), sharedEngine = get<EmbeddingEngine>())
        }

        /**
         * EmbeddingEngine
         *
         * Provides text-to-vector embeddings for semantic search and RAG.
         *
         * EmbeddingGemma-300m (768-dim) via the Ma / llama.cpp bridge — one
         * runtime and tokenizer shared with the chat brains. Loading it never
         * fetches its file: NotesSearchStore (below) is the only thing that does,
         * and only after the person says yes (Kev, 2026-12-11).
         *
         * Note: Engine is created but NOT loaded. NotesSearchStore.start() loads it at launch when the file is here.
         */
        single<EmbeddingEngine> {
            MaEmbeddingEngine(
                context = get<Context>(),
                downloadManager = get<ModelDownloadManager>() as HttpModelDownloadManager,
            )
        }

        /**
         * The notes model's file: whether it is here, and the only way it is fetched (a yes on the
         * Documents card or the Settings row). When it is here, at launch or on arrival, the engine
         * is loaded and notes saved without a vector are given one.
         */
        single {
            val downloads = get<ModelDownloadManager>() as HttpModelDownloadManager
            app.m1k3.ai.assistant.passages.NotesSearchStore(
                isHere = { downloads.isFileAvailable(EmbeddingModelSpec.FILENAME, EmbeddingModelSpec.MIN_FILE_SIZE_MB) },
                partBytes = { downloads.partialBytes(EmbeddingModelSpec.FILENAME) },
                consent = app.m1k3.ai.assistant.ai.download.PhoneDownloadConsent.of(get<Context>()),
                fetch = {
                    downloads
                        .download(
                            EmbeddingModelSpec.MODEL_ID,
                            EmbeddingModelSpec.DISPLAY_NAME,
                            EmbeddingModelSpec.DOWNLOAD_URL,
                            EmbeddingModelSpec.FILENAME,
                            sha256 = EmbeddingModelSpec.SHA256,
                        )
                        .map { progress ->
                            when (progress) {
                                is app.m1k3.ai.assistant.ai.download.DownloadProgress.Starting -> app.m1k3.ai.assistant.passages.NotesSearchStore.Step.Percent(null)
                                is app.m1k3.ai.assistant.ai.download.DownloadProgress.InProgress ->
                                    app.m1k3.ai.assistant.passages.NotesSearchStore.Step.Percent(progress.progressPercent)
                                is app.m1k3.ai.assistant.ai.download.DownloadProgress.Complete -> app.m1k3.ai.assistant.passages.NotesSearchStore.Step.Done
                                is app.m1k3.ai.assistant.ai.download.DownloadProgress.Failed -> app.m1k3.ai.assistant.passages.NotesSearchStore.Step.Stopped(progress.error)
                            }
                        }
                },
                removePart = { downloads.removePartial(EmbeddingModelSpec.FILENAME) },
                removeFile = {
                    get<EmbeddingEngineManager>().release()
                    downloads.removeFile(EmbeddingModelSpec.FILENAME)
                },
                onHere = {
                    get<EmbeddingEngineManager>().initialize().getOrThrow()
                    val given =
                        (get<app.m1k3.ai.domain.passages.repositories.PassageRepository>() as? app.m1k3.ai.assistant.passages.SqlDelightPassageRepository)
                            ?.embedMissing() ?: 0
                    if (given > 0) Logger.withTag("NotesSearch").i { "Gave vectors to $given notes saved without one" }
                },
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO),
            )
        }

        // ===== TTS Engine Layer =====

        /**
         * AudioEffectsProcessor
         *
         * DSP effects for TTS audio output (RadioChat, Intercom, etc.).
         * Stateless — singleton is fine.
         */
        single { AudioEffectsProcessor() }

        /**
         * AudioPlayer
         *
         * AudioTrack-based playback for synthesized audio.
         * 24kHz mono PCM float (Kokoro native format).
         */
        single { AudioPlayer() }

        /**
         * TtsEngine (Kokoro)
         *
         * On-device text-to-speech via ONNX Runtime.
         * INT8 quantized model (~90MB). Daniel voice default.
         *
         * Note: Call loadModel() before first synthesis.
         */
        single<TtsEngine> {
            KokoroTtsEngine(get<Context>(), get<app.m1k3.ai.assistant.tts.KokoroVoiceStore>())
        }

        /**
         * M1K3's own voice as files on this phone: fetched through the one
         * model downloader when the user asks in Settings, checked against
         * pinned hashes, removable.
         */
        single {
            val downloads = get<ModelDownloadManager>() as HttpModelDownloadManager
            app.m1k3.ai.assistant.tts.KokoroVoiceStore(
                modelsDir = java.io.File(get<Context>().filesDir, "models").also { it.mkdirs() },
                download = { file -> downloads.download(app.m1k3.ai.assistant.tts.KokoroVoiceStore.downloadId(file), "M1K3's voice", file.url, file.localName) },
                consent = app.m1k3.ai.assistant.ai.download.PhoneDownloadConsent.of(get<Context>()),
            ).also { store -> store.onRemove = { get<TtsEngine>().release() } }
        }

        /**
         * Speaker — the spoken-audio sink voice mode AND "speak replies aloud"
         * both use. Kokoro when it's loaded and healthy; Android's platform
         * TextToSpeech when it isn't (Kokoro's ONNX synth has a logged
         * "/encoder/bert/Expand invalid shape" failure mode — this is the
         * floor that never fails silently under it).
         */
        /** Whether M1K3 is speaking right now, and the sounds that must never play over it. */
        single { app.m1k3.ai.assistant.sound.SpeakingState() }
        single {
            val prefs = get<PreferencesStoreInterface>()
            val speaking = get<app.m1k3.ai.assistant.sound.SpeakingState>()
            app.m1k3.ai.assistant.sound.EarconPlayer(
                enabled = { prefs.getBoolean(app.m1k3.ai.domain.sound.EarconCues.PREF_KEY, true) },
                isSpeaking = { speaking.isSpeaking },
            )
        }

        // Review: Kev + claude-opus-5.5, 2026-12-05 — the voice now minds the phone's audio
        // (MannerlySpeaker: focus, ducking, a call, headphones out), and the HUD can stop it whole.
        single {
            val prefs = get<PreferencesStoreInterface>()
            app.m1k3.ai.assistant.sound.MannerlySpeaker(get<Context>(), setVolume = { get<AudioPlayer>().volume = it }, inner = KokoroOrPlatformSpeaker(
                kokoro = get<TtsEngine>(),
                platform = TextToSpeechSpeaker(get<Context>()),
                playAudio = { audio ->
                    val warmed =
                        get<AudioEffectsProcessor>()
                            .apply(audio, app.m1k3.ai.domain.tts.TtsEffect.Chain.M1K3_DEFAULT)
                    get<AudioPlayer>().playToCompletion(warmed)
                },
                stopAudio = { get<AudioPlayer>().stop() },
                voice = {
                    val voiceId =
                        prefs.getString(
                            app.m1k3.ai.assistant.platform.PreferenceKeys.SELECTED_VOICE,
                            Voice.default.id,
                        ) ?: Voice.default.id
                    Voice.findById(voiceId) ?: Voice.default
                },
                available = { get<app.m1k3.ai.assistant.tts.KokoroVoiceStore>().isInstalled },
            ))
        }
        single<Speaker> {
            get<app.m1k3.ai.assistant.sound.SpeakingState>().tracking(get<app.m1k3.ai.assistant.sound.MannerlySpeaker>())
        }

        /** What the phone's card (the HUD) shows, and who answers its buttons. */
        single { app.m1k3.ai.assistant.hud.VoiceHudHub() }

        // ===== AI Engine Layer =====

        /**
         * SystemBrainProbe — asks ML Kit GenAI whether this device has (or can
         * fetch) its own on-device model (Gemini Nano / AICore).
         */
        single<SystemBrainProbe> {
            AndroidSystemBrainProbe(get<Context>())
        }

        /**
         * SystemBrainResolver — the once-per-process resolution of what answers
         * for [LlmModel.Qwen35_0B8] (M1K3Tier.Mini): the platform's system
         * model, or our own weights. Started at Koin init (createdAtStart) on
         * an IO scope and NEVER awaited on the main thread — the first cut did
         * `runBlocking { probe.availability() }` here and ANR'd a Pixel 9a:
         * ML Kit answers checkStatus() through a main-looper callback.
         * `resolver.current` answers immediately (weights until the probe
         * lands). Re-probed on next launch, not mid-session.
         */
        single(createdAtStart = true) {
            SystemBrainResolver(get<SystemBrainProbe>(), LlmModel.Qwen35_0B8).also {
                it.start(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))
            }
        }

        /**
         * LlamaCppEngine (BaseLlmEngine implementation)
         *
         * Used as fallback when ML Kit GenAI is not available.
         * Also used directly for fine-grained LLM control.
         */
        single<app.m1k3.ai.assistant.ai.LiveBrain> {
            // The brain this phone is set to, built once; a switch in the chat replaces it here
            // (LiveBrain), so a chat opened later in this process gets the brain that is loaded.
            val model = resolveSelectedModel(get<PreferencesStoreInterface>())
            val overridePath = get<ModelDownloadManager>().getModelPath(model.id)
            app.m1k3.ai.assistant.ai.LiveBrain(
                model,
                engineForModel(get<Context>(), model, overridePath, get<SystemBrainResolver>().current, get<PreferencesStoreInterface>()),
            )
        }

        /** The engine that is loaded now: never a singleton of its own, which a switch would leave behind. */
        factory<BaseLlmEngine> { get<app.m1k3.ai.assistant.ai.LiveBrain>().engine }

        // ===== The recorder (Kev, 2026-12-09) =====
        // Its files live where the phone's backup never reaches: a recording stays on this phone.
        single {
            app.m1k3.ai.assistant.recorder.FileRecordingShelf(
                java.io.File(get<Context>().noBackupFilesDir, app.m1k3.ai.domain.recorder.RecordingFiles.FOLDER),
            )
        }
        // One for the app: it outlives a turn of the phone. It holds the LiveBrain, never an engine.
        single {
            val shelf = get<app.m1k3.ai.assistant.recorder.FileRecordingShelf>()
            val whenFormat =
                java.time.format.DateTimeFormatter
                    .ofPattern("d MMM, HH:mm")
            app.m1k3.ai.assistant.recorder.Recorder(
                microphone = app.m1k3.ai.assistant.recorder.MicCapture(get<Context>(), shelf),
                shelf = shelf,
                library =
                    app.m1k3.ai.assistant.recorder.LibraryTranscripts(
                        passages = get(),
                        // Its own importer: the library's usual one drops a passage under twenty tokens
                        // when a longer one exists, which lost the last words of a long transcript.
                        import =
                            app.m1k3.ai.domain.passages.usecases.ImportTextUseCase(
                                chunker =
                                    app.m1k3.ai.domain.passages.services
                                        .PassageChunker(minChunkTokens = 1),
                                repository = get(),
                                idProvider = {
                                    java.util.UUID
                                        .randomUUID()
                                        .toString()
                                },
                                clock = { System.currentTimeMillis() },
                            ),
                    ),
                listener = app.m1k3.ai.assistant.recorder.BrainListener(get<app.m1k3.ai.assistant.ai.LiveBrain>()),
                whenText = { moment ->
                    whenFormat.format(java.time.Instant.ofEpochMilli(moment).atZone(java.time.ZoneId.systemDefault()))
                },
                scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate),
                io = kotlinx.coroutines.Dispatchers.IO,
                // The card is up: Android lets the microphone run with the recorder out of sight.
                keptGoing = { app.m1k3.ai.assistant.recorder.RecorderService.hold.holds },
            )
        }

        // ===== Model Download Manager =====

        /**
         * HttpModelDownloadManager
         *
         * Downloads GGUF model files from HuggingFace to internal storage.
         * Used for large models (Gemma 4 E2B) that can't be bundled in APK.
         */
        single<ModelDownloadManager> {
            HttpModelDownloadManager(
                context = get<Context>(),
            )
        }

        // ===== Tool Calling Infrastructure =====

        /**
         * Android Tool Registry
         *
         * Registers Android-specific tools:
         * - Device info (battery, time)
         * - System controls (flashlight)
         * - App launchers (camera, browser, settings)
         */
        single<ToolRegistry> {
            AndroidToolRegistry(
                context = get<Context>(),
            )
        }

        // ===== Personal Knowledge (Passages) =====

        /**
         * PassageRepository — SQLCipher-backed storage for user-imported notes + docs.
         * Day-one retrieval is keyword LIKE; embedding-backed search lands with the
         * embedding pipeline wiring.
         */
        /**
         * PassageEmbedder — semantic vectors for passage save + search.
         * Null-tolerant: if the engine fails to load, repo degrades to keyword LIKE.
         */
        single<app.m1k3.ai.domain.passages.services.PassageEmbedder> {
            app.m1k3.ai.assistant.passages.EngineBackedPassageEmbedder(
                engine = get<EmbeddingEngine>(),
            )
        }

        /**
         * VectorIndex — in-memory top-K cache of passage embeddings.
         *
         * Baseline [LinearScanVectorIndex] holds vectors deserialized for the
         * lifetime of the process, so search avoids pulling every embedded
         * row on every query. The repository lazy-warms it from the DB on
         * the first search after launch.
         *
         * Scoped as `single` so one index per app process; survives ViewModel
         * recreation but not process death (DB is the source of truth — a
         * rebuild on cold start is fine).
         */
        single<app.m1k3.ai.domain.passages.services.VectorIndex> {
            app.m1k3.ai.domain.passages.services
                .LinearScanVectorIndex()
        }

        single<app.m1k3.ai.domain.passages.repositories.PassageRepository> {
            app.m1k3.ai.assistant.passages.SqlDelightPassageRepository(
                database = get<MaDatabase>(),
                embedder = get<app.m1k3.ai.domain.passages.services.PassageEmbedder>(),
                vectorIndex = get<app.m1k3.ai.domain.passages.services.VectorIndex>(),
            )
        }

        /**
         * RetrievePassagesUseCase — thin domain wrapper called from ContextRetrievalUseCase.
         * Guards against blank queries / non-positive limits before hitting storage.
         */
        single {
            app.m1k3.ai.domain.passages.usecases.RetrievePassagesUseCase(
                repository = get(),
            )
        }

        /**
         * PassageChunker — paragraph-aware greedy chunker for personal-doc ingestion.
         * Stateless, safe to share.
         */
        single {
            app.m1k3.ai.domain.passages.services
                .PassageChunker()
        }

        /**
         * ImportTextUseCase — orchestrates chunk + persist for user-imported text.
         * UUID ids and `System.currentTimeMillis()` clock are Android-native fine.
         */
        single {
            app.m1k3.ai.domain.passages.usecases.ImportTextUseCase(
                chunker = get(),
                repository = get(),
                idProvider = {
                    java.util.UUID
                        .randomUUID()
                        .toString()
                },
                clock = { System.currentTimeMillis() },
            )
        }

        // ===== MemoryManager =====
        // MemoryManager is NOT registered as a singleton because it requires projectId scoping.
        // It is created inline in the ChatScreenViewModel factory below.

        // ===== Initialization Layer =====

        /**
         * AndroidDatabaseInitializer
         *
         * Handles database initialization and knowledge import.
         * Registered as singleton to ensure single initialization flow.
         */
        single<IDatabaseInitializer> {
            val logger = Logger.withTag("DatabaseInitializer")
            AndroidDatabaseInitializer(
                context = get<Context>(),
                logger = LoggerAdapter(logger),
            )
        }

        // ===== ViewModel Layer =====

        /**
         * InitializationViewModel
         *
         * Manages app initialization state (knowledge import).
         * Database is created by Koin and injected.
         * Registered as ViewModel for proper lifecycle management.
         */
        viewModel {
            InitializationViewModel(
                database = get<MaDatabase>(),
                databaseInitializer = get<IDatabaseInitializer>(),
            )
        }

        /**
         * ChatScreenViewModel (optional projectId parameter)
         *
         * Main chat interface ViewModel with full dependency injection.
         * Accepts optional projectId via parametersOf(), defaults to "default".
         *
         * Usage:
         * ```kotlin
         * // With default projectId
         * val chatViewModel = koinViewModel<ChatScreenViewModel>()
         *
         * // With custom projectId
         * val chatViewModel = koinViewModel<ChatScreenViewModel> {
         *     parametersOf("my-project")
         * }
         * ```
         */
        // M1K3 Home: when the brain sleeps. One per process, on the main thread, outliving any chat.
        single {
            app.m1k3.ai.assistant.ai.BrainIdleClock(
                scope =
                    kotlinx.coroutines.CoroutineScope(
                        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate,
                    ),
                idleMs = app.m1k3.ai.domain.home.BrainIdlePolicy.IDLE_MS,
                wallClockMs = { System.currentTimeMillis() },
                memorySignals = app.m1k3.ai.assistant.home.MemorySignals.flow,
                // M1K3 Home's "Brain" row: this process's id while the brain is in memory.
                onAwake = { awake ->
                    get<PreferencesStoreInterface>().let { prefs ->
                        val key = app.m1k3.ai.domain.home.BrainPresence.AWAKE_PID_KEY
                        if (awake) prefs.setString(key, android.os.Process.myPid().toString()) else prefs.remove(key)
                    }
                },
            )
        }

        viewModel { params ->
            val projectId = params.getOrNull<String>() ?: "default"
            val context = get<Context>()

            // MemoryManager is scoped per project — created here with projectId
            val memoryManager =
                MemoryManager(
                    chunker = get<app.m1k3.ai.domain.memory.services.SemanticChunker>(),
                    repository = get<app.m1k3.ai.assistant.memory.MemoryDataSource>(),
                    importanceCalculator = get<app.m1k3.ai.domain.memory.ImportanceCalculator>(),
                    memoryRanker = get<app.m1k3.ai.assistant.memory.MemoryRanker>(),
                    projectId = projectId,
                    // embeddingRepository and vectorSearchRepository left null for now —
                    // basic ops (stats, recent, pin) work; create/retrieve need embeddings (Priority 6)
                )

            // An eval run names its own model (ADR 0008; EvalHarness sets it before asking for this
            // view model) and gets an engine of its own: it never borrows the person's loaded brain,
            // and the brain it builds is never left behind as theirs. Everything else is handed the
            // brain that is loaded (LiveBrain).
            val evalRun = app.m1k3.ai.assistant.eval.EvalAudition.running
            val live = if (evalRun) null else get<app.m1k3.ai.assistant.ai.LiveBrain>()
            // A run that names no model measures the saved one, on an engine built for the run.
            val startModel =
                live?.model ?: app.m1k3.ai.assistant.eval.EvalAudition.model ?: resolveSelectedModel(get<PreferencesStoreInterface>())
            val startEngine =
                live?.engine
                    ?: engineForModel(
                        get<Context>(),
                        startModel,
                        get<ModelDownloadManager>().getModelPath(startModel.id),
                        get<SystemBrainResolver>().current,
                        get<PreferencesStoreInterface>(),
                    )

            ChatScreenViewModel(
                aiEngine = startEngine,
                conversationRepo = get<ConversationRepository>(),
                database = get<MaDatabase>(),
                deviceInfo = get<DeviceInfoProviderInterface>(),
                preferences = get<PreferencesStoreInterface>(),
                projectId = projectId,
                memoryManager = memoryManager,
                // Nor the person's saved passages: the retriever is not scoped to a project, so an eval's
                // questions drew on the owner's own library and its answers carried it off the phone.
                // "Read <site>" under a web answer: one page, on a tap (ADR 0006, addendum 2026-12-15).
                pageFetcher = app.m1k3.ai.assistant.web.PageReader(),
                passageRetriever = app.m1k3.ai.assistant.eval.EvalAudition.personal { get<app.m1k3.ai.domain.passages.usecases.RetrievePassagesUseCase>() },
                toolRegistry = get<ToolRegistry>(),
                processLlmOutput = get<LlmOutputProcessor>(),
                dateTimeProvider = get<DateTimeProviderInterface>(),
                engineFactory = { model ->
                    val downloadManager = get<ModelDownloadManager>()
                    val overridePath = downloadManager.getModelPath(model.id)
                    engineForModel(context, model, overridePath, get<SystemBrainResolver>().current, get<PreferencesStoreInterface>())
                },
                bigEngineMenu = { bigEngineMenu(context) },
                isModelDownloaded = { model ->
                    // Mini's system-model brain needs no weights download — it
                    // ships with the OS/Play Services. Every other model still
                    // gates on the real on-disk check.
                    if (model == LlmModel.Qwen35_0B8 && get<SystemBrainResolver>().current is MiniBrain.SystemModel) {
                        true
                    } else {
                        get<ModelDownloadManager>().isModelAvailable(model.id)
                    }
                },
                deleteModel = { model ->
                    get<ModelDownloadManager>().deleteModel(model.id)
                },
                // No brain's file is fetched without the person's yes (ChatScreenViewModel.askThenFetch).
                fetchConsent = app.m1k3.ai.assistant.ai.download.PhoneDownloadConsent.of(get<Context>()),
                downloadModel = { model, onProgress ->
                    val httpManager = get<ModelDownloadManager>() as HttpModelDownloadManager

                    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
                    val job =
                        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            httpManager.download(model).collect { progress ->
                                val state =
                                    when (progress) {
                                        is app.m1k3.ai.assistant.ai.download.DownloadProgress.Starting -> {
                                            app.m1k3.ai.assistant.chat.ModelDownloadState
                                                .Starting(model.displayName)
                                        }

                                        is app.m1k3.ai.assistant.ai.download.DownloadProgress.InProgress -> {
                                            app.m1k3.ai.assistant.chat.ModelDownloadState.InProgress(
                                                modelName = model.displayName,
                                                progressPercent = progress.progressPercent,
                                                downloadedMB = progress.bytesDownloaded / 1_000_000,
                                                totalMB = progress.totalBytes / 1_000_000,
                                            )
                                        }

                                        is app.m1k3.ai.assistant.ai.download.DownloadProgress.Complete -> {
                                            app.m1k3.ai.assistant.chat.ModelDownloadState
                                                .Complete(model.displayName)
                                        }

                                        is app.m1k3.ai.assistant.ai.download.DownloadProgress.Failed -> {
                                            app.m1k3.ai.assistant.chat.ModelDownloadState
                                                .Failed(model.displayName, progress.error)
                                        }
                                    }
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    onProgress(state)
                                }
                            }
                        }
                    // Cancelling the collector aborts the HTTP read mid-stream; the
                    // .tmp stays and the next attempt resumes it (Range request).
                    app.m1k3.ai.assistant.chat
                        .DownloadHandle { job.cancel() }
                },
                onSpeakText = { text -> get<Speaker>().speak(text) },
                // Review: Kev + claude-opus-5.5, 2026-12-05 — the chat can stop an answer it is reading
                // (Kev: "a way to stop the auto narration"). Confidence 0.8.
                onStopSpeech = { get<Speaker>().stop() },
                playEarcon = { earcon -> get<app.m1k3.ai.assistant.sound.EarconPlayer>().play(earcon) },
                // An eval run has no name (EvalAudition.personal): the answers leave the phone.
                userNameProvider = {
                    app.m1k3.ai.assistant.eval.EvalAudition.personal {
                        app.m1k3.ai.assistant.context
                            .UserNameProvider(context)
                            .getUserFirstName()
                    }
                },
                toolExecutionDataSource = get<app.m1k3.ai.assistant.tools.ToolExecutionDataSource>(),
                // M1K3 Home (Kev, 2026-12-06): the brain sleeps after ten quiet minutes or on real
                // memory pressure, and wakes on the next turn. App-scoped: it outlives the chat.
                brainIdle = get<app.m1k3.ai.assistant.ai.BrainIdleClock>(),
                // The brain that is loaded, which after a switch is not the one the app launched on.
                initialModel = startModel,
                onBrainBuilt = live?.let { it::becomes },
                // This project's own book: the person's for the chat, an eval run's own for a run.
                memoryBook = get<app.m1k3.ai.domain.memory.MemoryBook> { org.koin.core.parameter.parametersOf(projectId) },
                // Titles of the person's own documents, for the line under an answer that read
                // them. An eval run reads none of the person's library, so it is given no titles.
                documentTitle =
                    app.m1k3.ai.assistant.eval.EvalAudition.personal {
                        val library = get<app.m1k3.ai.domain.passages.repositories.PassageRepository>()
                        val title: suspend (String) -> String? = { id -> library.getSource(id)?.title }
                        title
                    },
            )
        }

        /**
         * OnboardingViewModel
         *
         * Drives the first-launch experience: tier detection, model download,
         * and onboarding-complete persistence.
         */
        viewModel {
            val deviceInfo = get<DeviceInfoProviderInterface>()
            val httpManager = get<ModelDownloadManager>() as HttpModelDownloadManager
            OnboardingViewModel(
                // "About you" at first run is a memory in the chat's own book (encrypted, not backed up).
                keepAboutYou = { said -> get<app.m1k3.ai.domain.memory.MemoryBook> { org.koin.core.parameter.parametersOf("default") }.keep(said) },
                getDeviceTier = {
                    val ramGB = deviceInfo.getDeviceRamGB()
                    when {
                        ramGB >= 12 -> DeviceTier.FLAGSHIP
                        ramGB >= 8 -> DeviceTier.HIGH_END
                        ramGB >= 6 -> DeviceTier.MID_RANGE
                        ramGB >= 4 -> DeviceTier.BUDGET
                        else -> DeviceTier.LOW_END
                    }
                },
                // WorkManager download — survives screen lock, Doze, backgrounding
                downloadModel = { model ->
                    val ctx = get<Context>()
                    ModelDownloadWorker.enqueue(ctx, model) // REPLACE, resuming from the .tmp: safe to call repeatedly
                    ModelDownloadWorker.observeAsFlow(ctx, model) // observe by name, not UUID
                },
                prefs = get<PreferencesStoreInterface>(),
                // M1K3's own voice, offered during setup and fetched only when asked for.
                voiceState = get<app.m1k3.ai.assistant.tts.KokoroVoiceStore>().state,
                installVoice = { get<app.m1k3.ai.assistant.tts.KokoroVoiceStore>().install() },
                // What Big fetches depends on what is already here (BigEngineChoice.setUp).
                isModelOnPhone = { model -> get<ModelDownloadManager>().isModelAvailable(model.id) },
                // The pick of a brain is the yes to its download: the card names the size.
                acceptDownload = { model -> app.m1k3.ai.assistant.ai.download.PhoneDownloadConsent.of(get<Context>()).accept(model.id) },
            )
        }

        /**
         * HistoryViewModel
         *
         * Manages conversation history UI state.
         * Handles search, export, and conversation management.
         */
        viewModel {
            HistoryViewModel(
                conversationRepository = get<ConversationRepository>(),
                searchRepository = get<SearchRepository>(),
                exportManager = get<ExportManager>(),
            )
        }
    }

/**
 * One-shot migration: delete the pre-SQLCipher plaintext `ma_ai.db` on first
 * cold-start after the SQLCipher cutover, so [SupportOpenHelperFactory]
 * doesn't fail opening plaintext bytes with an encrypted driver.
 *
 * Idempotent via a SharedPreferences marker; re-runs are no-ops. Safe at
 * current phase: active development, no prod users.
 */
private fun wipeLegacyPlaintextDbIfNeeded(context: Context) {
    val prefs = context.getSharedPreferences("ma_db_meta", Context.MODE_PRIVATE)
    if (prefs.getBoolean("sqlcipher_initialized", false)) return
    context.deleteDatabase(DatabaseConfig.DATABASE_NAME)
    prefs.edit().putBoolean("sqlcipher_initialized", true).apply()
}

/**
 * The one place that decides which [BaseLlmEngine] actually answers for a
 * given [LlmModel] selection. Every tier maps 1:1 onto [LlamaCppEngine] over
 * its GGUF weights EXCEPT [LlmModel.Qwen35_0B8] (Mini M1K3): when [miniBrain]
 * resolved to [MiniBrain.SystemModel] (see the `single<MiniBrain>` binding
 * above), Mini is answered by [GeminiNanoEngine] instead — the platform's own
 * on-device model, never our weights, for that tier.
 *
 * Shared by both the initial `single<BaseLlmEngine>` pick and
 * [ChatScreenViewModel]'s `engineFactory` (tier-switch mid-session) so the
 * two paths can't disagree about which engine a given model resolves to.
 *
 * Big can be answered by LiteRT-LM instead (the chat's engine menu,
 * [app.m1k3.ai.domain.ai.BigEngineChoice]; every build since 2026-12-10). The saved pick is
 * read here, so the brain stays "Big" everywhere else. An eval run ignores it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 — the debug engine pick is
 * resolved here (Kev: "add a debug selector menu so I can easily switch").
 * Confidence 0.7 until both LiteRT rows have answered on the Pixel from the
 * menu. Prior: Unknown (this function was unsigned).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the saved pick is read through `BrainConfig`,
 * and the engine built here at launch lives in `LiveBrain`, not in a singleton of its own. The
 * chat's view model is handed the live brain; an eval run is built an engine of its own (it used
 * to share the app's one engine, which the driver hid by stopping the app before every cell).
 * Open: the eval's engine is not released when the run ends; the driver stops the app.
 */
private fun engineForModel(
    context: Context,
    model: LlmModel,
    overrideModelPath: String?,
    miniBrain: MiniBrain,
    prefs: PreferencesStoreInterface,
): BaseLlmEngine {
    val picked =
        if (app.m1k3.ai.assistant.eval.EvalAudition.running) {
            app.m1k3.ai.domain.ai.BigEngineChoice
                .Resolved(model, liteRtOnGpu = null)
        } else {
            app.m1k3.ai.domain.ai.BigEngineChoice.resolve(
                model = model,
                choice =
                    app.m1k3.ai.domain.ai
                        .PrefsBrainConfigStore(prefs)
                        .read()
                        .bigEngine,
                liteRtFileOnDevice = liteRtFileOnDevice(context),
            )
        }
    return if (model == LlmModel.Qwen35_0B8 && miniBrain is MiniBrain.SystemModel) {
        GeminiNanoEngine(context)
    } else if (picked.model.runtime == app.m1k3.ai.domain.ai.LlmRuntime.LITERT_LM) {
        // A pick made in the engine menu names its backend; an eval audition
        // names it through LiteRtBackendOverride, and CPU is the default.
        val backend =
            when (picked.liteRtOnGpu) {
                true -> app.m1k3.ai.assistant.ai.litert.LiteRtBackend.GPU
                false -> app.m1k3.ai.assistant.ai.litert.LiteRtBackend.CPU
                null -> app.m1k3.ai.assistant.ai.litert.LiteRtBackendOverride.preferred ?: app.m1k3.ai.assistant.ai.litert.LiteRtBackend.CPU
            }
        app.m1k3.ai.assistant.ai.litert.LiteRtLmEngine(
            model = picked.model,
            modelsDir = java.io.File(context.filesDir, "models"),
            // Its own folder: the compiled-model caches it writes can be large.
            cacheDir = java.io.File(context.cacheDir, "litertlm").apply { mkdirs() },
            tuning =
                app.m1k3.ai.domain.ai.InferenceTuning.resolve(
                    app.m1k3.ai.domain.platform.DeviceTier.fromRamGB(deviceRamGb(context)),
                    picked.model,
                ),
            backend = backend,
            // [overrideModelPath] belongs to the model that was asked for. When the
            // engine pick swapped Big's GGUF for the LiteRT file, it is the wrong file.
            overrideModelPath = overrideModelPath.takeIf { picked.model == model },
            // LiteRT looks and listens through its own file (Kev, 2026-12-07: "let's do lookthrough
            // on LiteRT"). It may, here; the encoders themselves load at the first look, so a
            // chat that never shows it anything runs as the text-only eval runs do (2026-12-09:
            // on the Pixel's GPU they cost a text answer about 1.5 s to a first word and
            // 500–635 MB). Never during an eval run: a run shows it nothing.
            media = !app.m1k3.ai.assistant.eval.EvalAudition.running,
        )
    } else {
        LlamaCppEngine(context, model, overrideModelPath = overrideModelPath)
    }
}

/** Whether Big's LiteRT model file is in the app's models folder, whole: a file cut short reads as not there, and the row fetches it. */
private fun liteRtFileOnDevice(context: Context): Boolean =
    java.io.File(java.io.File(context.filesDir, "models"), LlmModel.Gemma4_E2B_LiteRt.filename).let {
        it.exists() && LlmModel.Gemma4_E2B_LiteRt.isWholeFile(it.length())
    }

/**
 * The engine menu's rows for this device. Settings reads it too (the brain rows' model names).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 — every build has the rows now (Kev: "I think we need
 * LiteRT as standard"), so the `isDevBuild` helper that sat above this, and its note (signed
 * 2026-12-06, reviewed 12-07: the rows were a developer's build's until LiteRT had answered under
 * R8), are gone. The chip under Big still names the engine that answers.
 */
internal fun bigEngineMenu(context: Context): List<app.m1k3.ai.domain.ai.BigEngineChoice.Option> =
    app.m1k3.ai.domain.ai.BigEngineChoice
        .menu(liteRtFileOnDevice = liteRtFileOnDevice(context))

/** Whole gigabytes of RAM, counted the way [LlamaCppEngine] counts them. */
internal fun deviceRamGb(context: android.content.Context): Int {
    val info = android.app.ActivityManager.MemoryInfo()
    (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(info)
    return (info.totalMem / (1024 * 1024 * 1024)).toInt()
}
