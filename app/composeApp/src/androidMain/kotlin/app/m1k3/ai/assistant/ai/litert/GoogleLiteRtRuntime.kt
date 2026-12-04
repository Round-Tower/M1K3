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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
 */
@OptIn(ExperimentalApi::class)
object GoogleLiteRtRuntime : LiteRtRuntime {
    override fun load(
        modelPath: String,
        backend: LiteRtBackend,
        cacheDir: String,
        maxContextTokens: Int,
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
                    maxNumTokens = maxContextTokens,
                    cacheDir = cacheDir,
                ),
            )
        engine.initialize()
        return Loaded(engine)
    }

    @OptIn(ExperimentalApi::class)
    private class Loaded(
        private val engine: Engine,
    ) : LiteRtLoadedModel {
        @Volatile
        private var current: Conversation? = null

        override suspend fun answer(
            request: LiteRtRequest,
            onText: (String) -> Unit,
        ): LiteRtBenchmark? {
            val split = request.split
            val conversation =
                engine.createConversation(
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
                )
            current = conversation
            try {
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { runCatching { conversation.cancelProcess() } }
                    conversation.sendMessageAsync(
                        Message.user(split.message),
                        object : MessageCallback {
                            override fun onMessage(message: Message) {
                                val text =
                                    message.contents.contents
                                        .filterIsInstance<Content.Text>()
                                        .joinToString("") { it.text }
                                if (text.isNotEmpty()) onText(text)
                            }

                            override fun onDone() {
                                if (continuation.isActive) continuation.resume(Unit)
                            }

                            override fun onError(throwable: Throwable) {
                                // A stop is reported as an error; what streamed stands.
                                if (!continuation.isActive) return
                                if (stopped) continuation.resume(Unit) else continuation.resumeWithException(throwable)
                            }
                        },
                        emptyMap(),
                        RepetitionPenaltyConfig(repetitionPenalty = request.repetitionPenalty),
                    )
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
                current = null
                stopped = false
                runCatching { conversation.close() }
            }
        }

        @Volatile
        private var stopped = false

        override fun cancel() {
            val conversation = current ?: return
            stopped = true
            runCatching { conversation.cancelProcess() }
        }

        override fun close() {
            cancel()
            runCatching { engine.close() }
        }
    }
}
