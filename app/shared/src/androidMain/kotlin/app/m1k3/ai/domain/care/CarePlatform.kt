package app.m1k3.ai.domain.care

import java.util.Locale

// Android's regex engine is ICU and reads Unicode letters without being asked; it refuses the JVM's flag for it.
internal actual fun careRegex(pattern: String): Regex = Regex(pattern)

actual fun phoneRegion(): String? = Locale.getDefault().country.ifBlank { null }
