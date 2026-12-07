package app.m1k3.ai.assistant.ai.litert

import co.touchlab.kermit.Logger
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.RepetitionPenaltyConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlin.coroutines.cancellation.CancellationException

private val logger = Logger.withTag("GoogleLiteRtRuntime")

/**
 * [LiteRtRuntime] on the real library (`com.google.ai.edge.litertlm`, 0.20.1).
 * The API shapes were read off the AAR's bytecode on 2026-12-04, not from
 * memory or docs: `Engine(EngineConfig)`, `createConversation(ConversationConfig)`,
 * `sendMessageAsync(Message, MessageCallback, …)`, `cancelProcess()`,
 * `getBenchmarkInfo()`.
 *
 * One conversation per answer, built from the split prompt: the app already
 * replays the history it wants in every prompt. That costs a full prefill a
 * turn; a port that shipped would keep the conversation alive between turns.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.5 until it has
 * answered on a phone. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later) — it answered on the
 * Pixel 9a (CPU, 24 fixtures; onMessage delivers pieces, not the text so far).
 * From the code review: a failed initialize closes the engine, the
 * callback-to-coroutine rules moved to [LiteRtTurn] (first of done or error
 * wins; a cancelled answer is given time to stop before close), and a stop
 * pressed while the conversation is being built is kept. Confidence 0.6: the
 * cancel path has not been exercised on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — pictures and sound (Kev: "let's do lookthrough on
 * LiteRT"). `load` takes `media`: the picture encoder rides the text backend, the sound encoder
 * stays on the CPU as the model card's example does, and one image a turn. `describe` is a turn
 * that stands alone, through the same callback rules as an answer ([converse]). Confidence 0.5:
 * it described a picture on an emulator's CPU; the GPU path has not run.
 */
@OptIn(ExperimentalApi::class)
object GoogleLiteRtRuntime : LiteRtRuntime {
    override fun load(
        modelPath: String,
        backend: LiteRtBackend,
        cacheDir: String,
        maxContextTokens: Int,
        media: Boolean,
    ): LiteRtLoadedModel {
        Engine.setNativeMinLogSeverity(LogSeverity.WARNING)
        // Off by default; without it getBenchmarkInfo has nothing to report.
        ExperimentalFlags.enableBenchmark = true
        val engine =
            Engine(
                EngineConfig(
                    modelPath = modelPath,
                    backend =
                        when (backend) {
                            LiteRtBackend.CPU -> Backend.CPU()
                            LiteRtBackend.GPU -> Backend.GPU()
                        },
                    // The encoders for pictures and sound, only when asked for. Vision rides the
                    // text backend; sound stays on CPU (the model card's own example does).
                    visionBackend =
                        if (!media) {
                            null
                        } else {
                            when (backend) {
                                LiteRtBackend.CPU -> Backend.CPU()
                                LiteRtBackend.GPU -> Backend.GPU()
                            }
                        },
                    audioBackend = if (media) Backend.CPU() else null,
                    maxNumTokens = maxContextTokens,
                    maxNumImages = if (media) 1 else null,
                    cacheDir = cacheDir,
                ),
            )
        try {
            engine.initialize()
        } catch (t: Throwable) {
            // A backend that will not start (GPU with no OpenCL) must not keep the engine's memory.
            runCatching { engine.close() }
            throw t
        }
        return Loaded(engine)
    }

    @OptIn(ExperimentalApi::class)
    private class Loaded(
        private val engine: Engine,
    ) : LiteRtLoadedModel {
        @Volatile
        private var current: Conversation? = null

        @Volatile
        private var turn: LiteRtTurn? = null

        override suspend fun answer(
            request: LiteRtRequest,
            onText: (String) -> Unit,
        ): LiteRtBenchmark? {
            val split = request.split
            return converse(
                config =
                    ConversationConfig(
                        systemInstruction = split.systemInstruction.takeIf { it.isNotBlank() }?.let { Contents.of(it) },
                        initialMessages = split.history.map { if (it.fromUser) Message.user(it.content) else Message.model(it.content) },
                        samplerConfig =
                            SamplerConfig(
                                topK = request.topK,
                                topP = request.topP.toDouble(),
                                temperature = request.temperature.toDouble(),
                            ),
                        maxOutputToken = request.maxOutputTokens,
                        thinkingConfig = ThinkingConfig(enableThinking = request.thinking),
                    ),
                message = Message.user(split.message),
                repetitionPenalty = request.repetitionPenalty,
                onText = onText,
            )
        }

        /** One picture or sound and a question, as a turn that stands alone (no persona, no history). */
        override suspend fun describe(
            media: ByteArray,
            kind: app.m1k3.ai.domain.ai.MediaKind,
            prompt: String,
            maxTokens: Int,
            onText: (String) -> Unit,
        ): LiteRtBenchmark? =
            converse(
                config =
                    ConversationConfig(
                        samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2),
                        maxOutputToken = maxTokens,
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                    ),
                message =
                    Message.user(
                        Contents.of(
                            when (kind) {
                                app.m1k3.ai.domain.ai.MediaKind.IMAGE -> Content.ImageBytes(media)
                                app.m1k3.ai.domain.ai.MediaKind.AUDIO -> Content.AudioBytes(media)
                            },
                            Content.Text(prompt),
                        ),
                    ),
                repetitionPenalty = null,
                onText = onText,
            )

        private suspend fun converse(
            config: ConversationConfig,
            message: Message,
            repetitionPenalty: Float?,
            onText: (String) -> Unit,
        ): LiteRtBenchmark? {
            // Before the conversation exists, so a stop pressed while it is being
            // built (which prefills the history) is not lost.
            val turn = LiteRtTurn(onText)
            this.turn = turn
            var conversation: Conversation? = null
            try {
                conversation = engine.createConversation(config)
                current = conversation
                if (turn.stopped) return null
                try {
                    conversation.sendMessageAsync(
                        message,
                        object : MessageCallback {
                            override fun onMessage(message: Message) {
                                turn.text(
                                    message.contents.contents
                                        .filterIsInstance<Content.Text>()
                                        .joinToString("") { it.text },
                                )
                            }

                            override fun onDone() = turn.done()

                            // A stop is reported as an error; what streamed stands.
                            override fun onError(throwable: Throwable) = turn.failed(throwable)
                        },
                        emptyMap(),
                        RepetitionPenaltyConfig(repetitionPenalty = repetitionPenalty),
                    )
                } catch (t: Throwable) {
                    turn.failed(t)
                }
                try {
                    turn.await()
                } catch (cancelled: CancellationException) {
                    runCatching { conversation.cancelProcess() }
                    throw cancelled
                }
                return runCatching { conversation.getBenchmarkInfo() }
                    .onFailure { logger.w(it) { "no benchmark info" } }
                    .getOrNull()
                    ?.let {
                        LiteRtBenchmark(
                            timeToFirstTokenSeconds = it.timeToFirstTokenInSecond,
                            prefillTokens = it.lastPrefillTokenCount,
                            decodeTokens = it.lastDecodeTokenCount,
                            prefillTokensPerSecond = it.lastPrefillTokensPerSecond,
                            decodeTokensPerSecond = it.lastDecodeTokensPerSecond,
                        )
                    }
            } finally {
                // The native side may still be decoding after a cancel: let it say it
                // has stopped before the conversation is closed under it.
                turn.settle(STOP_SETTLE_MS)
                current = null
                this.turn = null
                conversation?.let { runCatching { it.close() } }
            }
        }

        override fun cancel() {
            turn?.stop()
            current?.let { runCatching { it.cancelProcess() } }
        }

        override fun close() {
            cancel()
            runCatching { engine.close() }
        }
    }

    /** How long a cancelled answer may take to report that it has stopped, before its conversation is closed anyway. */
    private const val STOP_SETTLE_MS = 2_000L
}
