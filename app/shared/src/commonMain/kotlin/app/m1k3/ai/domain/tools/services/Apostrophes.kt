package app.m1k3.ai.domain.tools.services

/**
 * Every apostrophe a keyboard types: the straight one and the two curly ones. Written as escapes on purpose.
 * [ToolFilter] kept its own copy as the characters themselves, and something flattened them to three straight
 * ones: "what’s" typed on a phone was then read as "what" and "s". One pattern now, for [ToolFilter], [ToolAsk]
 * and [ClockAsk]; ToolFilterTest holds a curly apostrophe to the straight one's reading.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; the pattern is ToolAsk's and ClockAsk's).
 * Confidence: 0.9.
 */
internal val APOSTROPHES = Regex("['\u2019\u2018]")
