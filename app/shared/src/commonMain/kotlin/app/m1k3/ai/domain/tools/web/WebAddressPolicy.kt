package app.m1k3.ai.domain.tools.web

/**
 * Which web addresses M1K3 may open or read, and why not when it may not.
 * The Mac app's rules (`WebURLPolicy`, `VoicePageOpenPolicy`): a page opens
 * only because a person asked for it, never because the model wrote an
 * address; and never an address on this device or this network, by literal or
 * by a name that resolves into one. Android adds: https only.
 *
 * The host is read strictly. A URL that two parsers could read two ways (a
 * user name before the host, a backslash, a percent-escape or a non-ASCII
 * letter in the host) has no host here, and so is refused.
 *
 * Not covered: a name that resolves to a public address when checked and to a
 * private one a moment later (the page's own lookup is separate from ours).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75. The address
 * ranges are the Mac's; the strict host reader and "https only" are mine.
 * Prior: none (new file).
 */
object WebAddressPolicy {
    /** Why an address is being opened. */
    enum class Asked {
        /** A person tapped a source under an answer. */
        USER_TAP,

        /** The model produced the address and nobody tapped anything. */
        MODEL_OUTPUT,
    }

    enum class Refusal(
        /** What the person is told. */
        val line: String,
    ) {
        NOT_ASKED_FOR("M1K3 only opens a page when you ask for it."),
        NOT_A_WEB_PAGE("That is not a web page M1K3 can open."),
        PRIVATE_ADDRESS("That address is on this device or this network, so M1K3 will not open it."),
    }

    sealed interface Decision {
        data class Open(
            val url: String,
        ) : Decision

        data class Refused(
            val reason: Refusal,
        ) : Decision
    }

    /**
     * [resolve] gives the addresses a host name resolves to, or null when the
     * lookup failed. A failed or empty lookup refuses: an unknown is not a yes.
     */
    suspend fun decide(
        url: String,
        asked: Asked,
        resolve: suspend (String) -> List<String>?,
    ): Decision {
        if (asked == Asked.MODEL_OUTPUT) return Decision.Refused(Refusal.NOT_ASKED_FOR)
        val address = url.trim()
        val host = if (address.startsWith("https://", ignoreCase = true)) host(address) else null
        host ?: return Decision.Refused(Refusal.NOT_A_WEB_PAGE)
        if (isLocalOrPrivate(address)) return Decision.Refused(Refusal.PRIVATE_ADDRESS)
        if (!isLiteral(host)) {
            val answers = resolve(host)
            if (answers.isNullOrEmpty() || answers.any(::isPrivateAddress)) return Decision.Refused(Refusal.PRIVATE_ADDRESS)
        }
        return Decision.Open(address)
    }

    /** What to do with something a page asks for (an image, a script, a frame). */
    enum class Fetch {
        /** Made inside the page, nothing is fetched: `data:`, `blob:`, `about:`. */
        NOTHING_TO_CHECK,

        /** An https address: allowed if [decide] would open it. */
        CHECK,

        /** Everything else: `http:`, `file:`, `content:`, `intent:`, an app's own scheme. */
        BLOCK,
    }

    fun subresource(url: String): Fetch {
        val scheme = url.trim().substringBefore(':', missingDelimiterValue = "").lowercase()
        return when (scheme) {
            "data", "blob", "about" -> Fetch.NOTHING_TO_CHECK
            "https" -> Fetch.CHECK
            else -> Fetch.BLOCK
        }
    }

    /** True for an address with no readable host, a local name, or a private literal. */
    fun isLocalOrPrivate(url: String): Boolean {
        val host = host(url) ?: return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        return isLiteral(host) && isPrivateAddress(host)
    }

    /**
     * The host of an `http(s)://` address, lower-cased, without port, brackets
     * or trailing dots; null when there is none or it is not plainly readable.
     */
    fun host(url: String): String? {
        val address = url.trim()
        val schemeEnd = address.indexOf("://")
        if (schemeEnd <= 0) return null
        if (address.any { it <= ' ' || it == '\\' || it.code == 0x7F }) return null
        val authority = address.substring(schemeEnd + 3).takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.isEmpty() || '@' in authority) return null
        val raw =
            if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close < 0) return null
                val after = authority.substring(close + 1)
                if (after.isNotEmpty() && !isPort(after)) return null
                authority.substring(1, close).lowercase().also { inner ->
                    if (inner.isEmpty() || inner.any { it !in "0123456789abcdef:." }) return null
                }
            } else {
                val name = authority.substringBefore(':')
                if (':' in authority && !isPort(authority.substring(name.length))) return null
                name.lowercase().trimEnd('.').also { plain ->
                    if (plain.isEmpty() || plain.any { it !in 'a'..'z' && it !in '0'..'9' && it != '.' && it != '-' }) return null
                }
            }
        return raw
    }

    private fun isPort(text: String): Boolean = text.startsWith(":") && text.length in 1..6 && text.drop(1).all(Char::isDigit)

    private fun isLiteral(host: String): Boolean = ':' in host || ipv4(host) != null

    /** [address] is an IP literal as a resolver prints it (IPv4, IPv6, IPv4-mapped IPv6, with or without a zone). */
    fun isPrivateAddress(address: String): Boolean {
        val literal = address.lowercase().substringBefore('%')
        if (literal.isEmpty()) return false
        if (literal.startsWith("::ffff:")) ipv4(literal.removePrefix("::ffff:"))?.let { return isPrivateIpv4(it) }
        ipv4(literal)?.let { return isPrivateIpv4(it) }
        return isPrivateIpv6(literal)
    }

    private fun isPrivateIpv4(ip: Long): Boolean {
        val a = ((ip shr 24) and 0xFF).toInt()
        val b = ((ip shr 16) and 0xFF).toInt()
        return when {
            a == 0 -> true // 0.0.0.0/8
            a == 10 -> true // 10.0.0.0/8
            a == 127 -> true // loopback
            a == 169 && b == 254 -> true // link-local, cloud metadata
            a == 172 && b in 16..31 -> true // 172.16.0.0/12
            a == 192 && b == 168 -> true // 192.168.0.0/16
            a == 100 && b in 64..127 -> true // carrier-grade NAT, overlays like Tailscale
            a in 224..239 -> true // multicast
            a >= 240 -> true // reserved, broadcast
            else -> false
        }
    }

    private fun isPrivateIpv6(host: String): Boolean =
        host == "::1" || host == "::" ||
            host.startsWith("fe8") || host.startsWith("fe9") || host.startsWith("fea") || host.startsWith("feb") ||
            host.startsWith("fc") || host.startsWith("fd")

    /**
     * An IPv4 address the way `inet_aton` reads it: one to four parts, each
     * decimal, octal (leading 0) or hex (leading 0x), the last part filling
     * whatever bytes are left. `127.1` and `2130706433` are both 127.0.0.1.
     */
    private fun ipv4(text: String): Long? {
        val parts = text.split('.')
        if (parts.size !in 1..4) return null
        val values = parts.map { part(it) ?: return null }
        val leading = values.dropLast(1)
        if (leading.any { it > 0xFF }) return null
        val last = values.last()
        val lastBits = 8 * (4 - leading.size)
        if (last >= (1L shl lastBits)) return null
        var ip = 0L
        leading.forEachIndexed { index, value -> ip = ip or (value shl (8 * (3 - index))) }
        return ip or last
    }

    private fun part(text: String): Long? =
        when {
            text.isEmpty() || text.length > 12 -> null
            text.startsWith("0x") || text.startsWith("0X") -> text.drop(2).takeIf { it.isNotEmpty() }?.toLongOrNull(16)
            text.length > 1 && text.startsWith("0") -> text.toLongOrNull(8)
            text.all(Char::isDigit) -> text.toLongOrNull()
            else -> null
        }
}
