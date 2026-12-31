package app.m1k3.ai.domain.care

/*
 * The two things [CrisisReply] asks of the platform.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.75 (the JVM's is tested; Android's is a phone check).
 * Prior: none (new file).
 */

/** A pattern read as ICU reads it, which is how the Mac reads these: `\b` and `\w` know "é" is a letter. */
internal expect fun careRegex(pattern: String): Regex

/** The country of the phone's region setting, not where the person is (the Mac does the same), or null. */
expect fun phoneRegion(): String?
