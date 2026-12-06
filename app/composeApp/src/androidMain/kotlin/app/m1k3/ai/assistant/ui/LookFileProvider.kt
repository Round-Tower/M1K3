package app.m1k3.ai.assistant.ui

import androidx.core.content.FileProvider

/**
 * Lends the camera one empty file in cache/look to write a photo into (the Look panel). Its own
 * class because the log's FileProvider already holds that name in the manifest; it can see
 * cache/look and nothing else, and the photo is deleted as soon as it has been read.
 * Kev + claude-fable-5.2, 2026-12-06. Prior: none (new file). Confidence 0.7.
 */
class LookFileProvider : FileProvider()
