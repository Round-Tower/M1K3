package app.m1k3.ai.assistant.platform

import kotlinx.coroutines.flow.Flow

/**
 * PreferencesStoreInterface.
 *
 * @deprecated Use app.m1k3.ai.domain.platform.PreferencesStoreInterface instead.
 * This typealias exists for backward compatibility.
 */
typealias PreferencesStoreInterface = app.m1k3.ai.domain.platform.PreferencesStoreInterface

/**
 * PreferencesStore - Platform abstraction for key-value preferences.
 *
 * Provides reactive preferences access for feature flags and settings.
 * All operations are thread-safe.
 *
 * **Usage:**
 * ```kotlin
 * val prefs = PreferencesStore(context)  // Android
 *
 * // Sync access
 * val isEnabled = prefs.getBoolean("rag_enabled", true)
 * prefs.setBoolean("rag_enabled", false)
 *
 * // Reactive access
 * prefs.observeBoolean("rag_enabled", true).collect { enabled ->
 *     // React to changes
 * }
 * ```
 */
expect class PreferencesStore : PreferencesStoreInterface {
    // ===== Boolean =====

    /**
     * Get a boolean preference.
     *
     * @param key Preference key
     * @param default Default value if not set
     * @return Current value or default
     */
    override fun getBoolean(
        key: String,
        default: Boolean,
    ): Boolean

    /**
     * Set a boolean preference.
     *
     * @param key Preference key
     * @param value Value to store
     */
    override fun setBoolean(
        key: String,
        value: Boolean,
    )

    /**
     * Observe a boolean preference as a Flow.
     *
     * @param key Preference key
     * @param default Default value if not set
     * @return Flow that emits when preference changes
     */
    override fun observeBoolean(
        key: String,
        default: Boolean,
    ): Flow<Boolean>

    // ===== String =====

    /**
     * Get a string preference.
     *
     * @param key Preference key
     * @param default Default value if not set
     * @return Current value or default
     */
    override fun getString(
        key: String,
        default: String?,
    ): String?

    /**
     * Set a string preference.
     *
     * @param key Preference key
     * @param value Value to store (null removes the preference)
     */
    override fun setString(
        key: String,
        value: String?,
    )

    // ===== Int =====

    /**
     * Get an integer preference.
     *
     * @param key Preference key
     * @param default Default value if not set
     * @return Current value or default
     */
    override fun getInt(
        key: String,
        default: Int,
    ): Int

    /**
     * Set an integer preference.
     *
     * @param key Preference key
     * @param value Value to store
     */
    override fun setInt(
        key: String,
        value: Int,
    )

    // ===== Operations =====

    /**
     * Check if a preference exists.
     *
     * @param key Preference key
     * @return true if preference exists
     */
    override fun contains(key: String): Boolean

    /**
     * Remove a preference.
     *
     * @param key Preference key
     */
    override fun remove(key: String)

    /**
     * Clear all preferences.
     */
    override fun clear()
}
