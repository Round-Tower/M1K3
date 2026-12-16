package app.m1k3.ai.domain.ai

/**
 * An engine that can say how many tokens its last prompt came to, and how many its window holds.
 * Nothing in the app budgets the whole prompt (notes, history, memories and a web block are each
 * capped on their own), so the turn's log line carries these two numbers: whether a budget is
 * needed is then read from real turns, not guessed.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: Kev: "context improvements". Challenger: measure before building a budgeter. On the
 * m1k3_dev emulator a plain turn was 160 to 500 tokens of a 3,072 to 4,096 window.
 * Confidence: 0.8 (two numbers the runtime already had).
 */
interface PromptMeter {
    /** The last prompt's size in tokens, as the runtime counted it; null before the first answer. */
    val lastPromptTokens: Int?

    /** The window the brain was loaded with, in tokens. */
    val windowTokens: Int?
}
