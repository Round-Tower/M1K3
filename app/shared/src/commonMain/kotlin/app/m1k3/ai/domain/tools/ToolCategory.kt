package app.m1k3.ai.domain.tools

/**
 * Tool Category - Groups tools for organization and permission scoping
 *
 * Domain entity - Pure Kotlin, no platform dependencies.
 *
 * Categories help with:
 * - UI organization (grouping related tools)
 * - Permission scoping (certain categories may need user consent)
 * - Tool discovery (AI can browse by category)
 *
 * @property displayName Human-readable category name for UI
 */
enum class ToolCategory(val displayName: String) {
    /**
     * System controls: flashlight, volume, brightness, Do Not Disturb
     */
    SYSTEM("System Controls"),

    /**
     * App launchers: camera, browser, settings, contacts
     */
    APPS("App Launcher"),

    /**
     * Device information queries: battery, time, storage, connectivity
     */
    DEVICE_INFO("Device Info"),

    /**
     * File operations: read/write notes, access photos
     * Note: Some operations may require confirmation
     */
    FILES("File Operations"),

    /**
     * Media controls: play/pause music, take photo, record audio
     * Future expansion for multimedia tools
     */
    MEDIA("Media"),

    /**
     * Communication: send message, make call
     * Future expansion - likely requires confirmation
     */
    COMMUNICATION("Communication"),

    /**
     * Knowledge retrieval: web search, fact lookup, real-time information
     * Tools that fetch information from external sources
     */
    KNOWLEDGE("Knowledge");

    /**
     * True when a tool of this category would leave something changed: a setting, another app in
     * front, a file, something playing, a message sent. Written without an `else` so that a new
     * category has to be placed here before the code compiles. A tool that changes the phone is
     * rehearsed in an eval run, and is never offered to a brain that writes its calls as free text.
     */
    val changesThePhone: Boolean
        get() =
            when (this) {
                DEVICE_INFO, KNOWLEDGE -> false
                SYSTEM, APPS, FILES, MEDIA, COMMUNICATION -> true
            }
}
