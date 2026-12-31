package app.m1k3.ai.domain.care

import platform.Foundation.NSLocale
import platform.Foundation.countryCode
import platform.Foundation.currentLocale

internal actual fun careRegex(pattern: String): Regex = Regex(pattern)

actual fun phoneRegion(): String? = NSLocale.currentLocale.countryCode
