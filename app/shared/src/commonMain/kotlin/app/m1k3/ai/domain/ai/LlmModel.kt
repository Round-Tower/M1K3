package app.m1k3.ai.domain.ai

import app.m1k3.ai.domain.chat.format.ChatFormat

/**
 * One exact file: the repository commit it is fetched at, its size in bytes and its SHA-256. A
 * file fetched from a moving `main` with only a size floor can be swapped under the app; a pinned
 * one that does not match is thrown away, never loaded.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07. Prior: none. Confidence 0.8 (the security review
 * of #958 named the unpinned LiteRT fetch; the GGUF tiers are still unpinned, carried).
 */
data class ModelPin(
    val revision: String,
    val bytes: Long,
    val sha256: String,
)

/**
 * LlmModel - Available on-device LLM models
 *
 * Domain entity - Pure Kotlin, no platform dependencies.
 *
 * Represents GGUF models that can be loaded via llama.cpp (Ma).
 * Each model specifies its filename, chat format, and parameters.
 *
 * **Usage:**
 * ```kotlin
 * val model = LlmModel.FalconH1_90M
 * val engine = LlamaCppEngine(context, model)
 * ```
 *
 * @param id Unique identifier
 * @param displayName Human-readable name for UI
 * @param filename GGUF model filename (in assets/models/)
 * @param parameterCount Approximate parameter count
 * @param chatFormat The chat template format for this model
 */
sealed class LlmModel(
    val id: String,
    val displayName: String,
    val filename: String,
    val parameterCount: Long,
    val chatFormat: ChatFormat,
    val minRamGB: Int = 0,
    /** Minimum valid file size in MB — guards against truncated/corrupt downloads */
    val minFileSizeMb: Int = 50,
    /**
     * Upper bound on context window this model can meaningfully exploit on-device,
     * capped by KV-cache memory cost. InferenceTuning applies the device-tier ceiling
     * on top of this, so a Flagship still honours the per-model limit.
     */
    val maxContextTokens: Int = 4096,
    /** Which inference runtime reads this model's file. */
    val runtime: LlmRuntime = LlmRuntime.LLAMA_CPP,
    /** The one exact file this model is, when it is pinned; null fetches whatever `main` holds. */
    val pin: ModelPin? = null,
    /**
     * An unpinned file's size in bytes as its download address reported it, for what a person is
     * TOLD before they fetch it. Never a check ([isWholeFile] holds an unpinned file to its floor
     * only), and `main` can move under it: re-read it when the file is re-pinned or re-uploaded.
     */
    val listedBytes: Long? = null,
) {
    /**
     * The size of this model's file: the pin's when pinned, the listed one otherwise, and the
     * floor when neither is known (the reference models nothing offers).
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: Unknown (the class is older and unsigned;
     * this property and [listedBytes] are the contribution). Confidence 0.8.
     * Context: the screens showed [minFileSizeMb] as the download's size, so Mini read "~450 MB"
     * for a 533 MB file and Lil "~1.1 GB" for 1.28 GB.
     */
    val fileBytes: Long get() = pin?.bytes ?: listedBytes ?: (minFileSizeMb.toLong() * 1024 * 1024)

    /** [fileBytes] in decimal megabytes, as a store or a download screen counts them. */
    val downloadMb: Int get() = ((fileBytes + 500_000) / 1_000_000).toInt()

    /** The repository revision the file is fetched at. */
    val downloadRevision: String get() = pin?.revision ?: "main"

    /**
     * Whether a file of [bytes] on the phone can be this model's whole file. Pinned: exactly the
     * pinned size, so a download cut short is refused before a load is tried. Unpinned: the floor.
     */
    fun isWholeFile(bytes: Long): Boolean = pin?.let { bytes == it.bytes } ?: (bytes >= minFileSizeMb.toLong() * 1024 * 1024)

    /**
     * Qwen3.5 2B — Lil M1K3 (public, no HF gating)
     *
     * March 2026. Natively multimodal. Qwen3.5-2B ≈ Qwen2.5-7B quality.
     * ChatML format. Q4_K_M, 1.28 GB (see [listedBytes]). 4–8GB RAM.
     * HuggingFace: unsloth/Qwen3.5-2B-GGUF
     */
    data object Qwen35_2B : LlmModel(
        id = "qwen3.5-2b",
        displayName = "Qwen3.5 (2B)",
        filename = "Qwen3.5-2B-Q4_K_M.gguf",
        parameterCount = 2_000_000_000L,
        chatFormat = ChatFormat.ChatML,
        minRamGB = 2,
        minFileSizeMb = 1100,
        listedBytes = 1_280_835_840L, // a HEAD on the download address, 2026-12-11
    )

    /**
     * Qwen3 1.7B — kept for reference (superseded by Qwen3.5-2B)
     * @see Qwen35_2B for the active Lil M1K3 model
     */
    data object Qwen3_1B7 : LlmModel(
        id = "qwen3-1.7b",
        displayName = "Qwen3 (1.7B)",
        filename = "Qwen_Qwen3-1.7B-Q4_K_M.gguf",
        parameterCount = 1_700_000_000L,
        chatFormat = ChatFormat.ChatML,
        minRamGB = 2,
    )

    /**
     * Qwen3.5 0.8B — Mini M1K3 (public, no HF gating)
     *
     * March 2026. Natively multimodal (text + image + video weights).
     * Best sub-1B model available. ChatML format. Q4_K_M, 533 MB (see [listedBytes]).
     * HuggingFace: unsloth/Qwen3.5-0.8B-GGUF
     */
    data object Qwen35_0B8 : LlmModel(
        id = "qwen3.5-0.8b",
        displayName = "Qwen3.5 (0.8B)",
        filename = "Qwen3.5-0.8B-Q4_K_M.gguf",
        parameterCount = 800_000_000L,
        chatFormat = ChatFormat.ChatML,
        minFileSizeMb = 450,
        listedBytes = 532_517_120L, // a HEAD on the download address, 2026-12-11
        // Tiny KV per-token cost lets Mini exploit a longer window when RAM allows.
        maxContextTokens = 8192,
    )

    /**
     * Qwen3 0.6B — kept for reference (superseded by Qwen3.5-0.8B)
     * @see Qwen35_0B8 for the active Mini M1K3 model
     */
    data object Qwen3_0B6 : LlmModel(
        id = "qwen3-0.6b",
        displayName = "Qwen3 (0.6B)",
        filename = "Qwen_Qwen3-0.6B-Q4_K_M.gguf",
        parameterCount = 600_000_000L,
        chatFormat = ChatFormat.ChatML,
    )

    /**
     * Qwen2.5 1.5B — kept for reference (superseded by Qwen3-1.7B)
     * @see Qwen3_1B7 for the active Lil M1K3 model
     */
    data object Qwen25_1B5 : LlmModel(
        id = "qwen2.5-1.5b",
        displayName = "Qwen 2.5 (1.5B)",
        filename = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
        parameterCount = 1_500_000_000L,
        chatFormat = ChatFormat.ChatML,
        minRamGB = 2,
    )

    /**
     * SmolLM2 360M — kept for reference (superseded by Qwen3-0.6B)
     * @see Qwen3_0B6 for the active Mini M1K3 model
     */
    data object SmolLM2_360M : LlmModel(
        id = "smollm2-360m",
        displayName = "SmolLM2 (360M)",
        filename = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
        parameterCount = 360_000_000L,
        chatFormat = ChatFormat.ChatML,
    )

    /**
     * Gemma 3 1B — kept for reference (requires HF auth, not used in tiers)
     * @see Qwen25_1B5 for the active Lil M1K3 model
     */
    data object Gemma3_1B : LlmModel(
        id = "gemma-3-1b",
        displayName = "Gemma 3 (1B)",
        filename = "gemma-3-1b-it-Q4_K_M.gguf",
        parameterCount = 1_000_000_000L,
        chatFormat = ChatFormat.Gemma3,
        minRamGB = 2,
    )

    /**
     * Gemma 3 270M — kept for reference (requires HF auth, not used in tiers)
     * @see SmolLM2_360M for the active Mini M1K3 model
     */
    data object Gemma3_270M : LlmModel(
        id = "gemma-3-270m",
        displayName = "Gemma 3 (270M)",
        filename = "gemma-3-270m-it-UD-IQ3_XXS.gguf",
        parameterCount = 270_000_000L,
        chatFormat = ChatFormat.Gemma3,
    )

    /**
     * Falcon-H1 Tiny 90M - TII's Mamba2/Attention hybrid
     *
     * Ultra-lightweight model with novel hybrid architecture.
     * Uses Q8_0 quantization (~98MB) for best quality testing.
     */
    data object FalconH1_90M : LlmModel(
        id = "falcon-h1-90m",
        displayName = "Falcon-H1 (90M)",
        filename = "Falcon-H1-Tiny-90M-Instruct-Q8_0.gguf",
        parameterCount = 90_000_000L,
        chatFormat = ChatFormat.FalconH1,
    )

    /**
     * Gemma 4 E2B - Google's efficient on-device model
     *
     * 2.3B effective params (5.1B total with Per-Layer Embeddings).
     * Multimodal (text+image+audio), 128K context, function calling.
     * Requires 8GB+ RAM at 4-bit quantization.
     */
    data object Gemma4_E2B : LlmModel(
        id = "gemma-4-e2b",
        displayName = "Gemma 4 (2.3B)",
        filename = "gemma-4-E2B-it-Q4_K_M.gguf",
        parameterCount = 2_300_000_000L,
        chatFormat = ChatFormat.Gemma4,
        minRamGB = 6,
        minFileSizeMb = 2800,
        listedBytes = 3_106_738_272L, // a HEAD on the download address, 2026-12-11
    )

    /**
     * Big's weights in Google's LiteRT-LM format: the same Gemma 4 E2B, read by
     * a different runtime. Not a tier: it is in [auditions], not [all], so no
     * brain picker, download list or RAM rule can reach it. It runs when the eval
     * harness names it, and when Big's engine menu picks LiteRT ([BigEngineChoice],
     * every build since 2026-12-10), which fetches this file; it is also what a new
     * Big fetches ([BigEngineChoice.setUp]). [findById] finds it, so the download
     * worker and the file's own checks work; no screen lists or deletes it yet
     * (carried: ADR 0008's 2026-12-10 review). See docs/adr/0008-litert-lm-second-engine.md.
     */
    data object Gemma4_E2B_LiteRt : LlmModel(
        id = "gemma-4-e2b-litert",
        displayName = "Gemma 4 (2.3B, LiteRT)",
        filename = "gemma-4-E2B-it.litertlm",
        parameterCount = 2_300_000_000L,
        chatFormat = ChatFormat.Gemma4,
        minRamGB = 6,
        minFileSizeMb = 2300,
        runtime = LlmRuntime.LITERT_LM,
        // Read from Hugging Face's API and a HEAD on the pinned address, 2026-12-07.
        pin =
            ModelPin(
                revision = "2e12bfd869b2962984f97a1f2a26807316d534cc",
                bytes = 2_588_147_712L,
                sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            ),
    )

    companion object {
        /**
         * Default model - Gemma 3 1B (downloaded on first launch)
         */
        /** Default — Lil M1K3, Qwen3.5-2B (public, no HF gating) */
        val default: LlmModel get() = Qwen35_2B

        /**
         * Get all active models (excludes gated Gemma variants and superseded models)
         */
        fun all(): List<LlmModel> =
            listOf(
                Qwen35_2B,
                Qwen35_0B8,
                FalconH1_90M,
                Gemma4_E2B,
            )

        /** Models that are not a tier. Never in a brain picker; Big's engine menu reaches the LiteRT one ([BigEngineChoice]). */
        fun auditions(): List<LlmModel> = listOf(Gemma4_E2B_LiteRt)

        /** Every model with a file to fetch, a tier's or not: what a download, a lookup by id or a cancel must cover. */
        fun withFiles(): List<LlmModel> = all() + auditions()

        /** Any model with a file, a tier's or not: Big's LiteRT file is fetched and checked by its id (2026-12-10). */
        fun findById(id: String): LlmModel? = withFiles().find { it.id == id }

        /**
         * Find model by filename
         *
         * @return Model if found, null otherwise
         */
        fun findByFilename(filename: String): LlmModel? = all().find { it.filename == filename }

        /**
         * Get models available for a given device RAM
         *
         * Filters out models that require more RAM than available.
         *
         * @param deviceRamGB Device RAM in gigabytes
         * @return List of models that can run on this device
         */
        fun availableFor(deviceRamGB: Int): List<LlmModel> = all().filter { it.minRamGB <= deviceRamGB }
    }
}

/** The inference runtime a model file is written for. */
enum class LlmRuntime {
    /** GGUF through Ma, our llama.cpp bridge: every shipped tier. */
    LLAMA_CPP,

    /** `.litertlm` through Google's LiteRT-LM. Auditions only. */
    LITERT_LM,
}
