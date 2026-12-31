package app.m1k3.ai.domain.care

import java.util.Locale
import java.util.regex.Pattern

internal actual fun careRegex(pattern: String): Regex = Pattern.compile(pattern, Pattern.UNICODE_CHARACTER_CLASS).toRegex()

actual fun phoneRegion(): String? = Locale.getDefault().country.ifBlank { null }
