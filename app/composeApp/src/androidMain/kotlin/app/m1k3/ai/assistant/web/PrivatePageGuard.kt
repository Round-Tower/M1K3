package app.m1k3.ai.assistant.web

import app.m1k3.ai.domain.tools.web.WebAddressPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * The addresses a host name resolves to, or null when the lookup failed or
 * took longer than [TIMEOUT_MS]. A lookup cannot be interrupted, so a slow one
 * is left to finish by itself and its answer is dropped.
 */
object HostLookup {
    private const val TIMEOUT_MS = 4_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun addresses(host: String): List<String>? {
        val lookup = scope.async { runCatching { InetAddress.getAllByName(host).mapNotNull { it.hostAddress } }.getOrNull() }
        return withTimeoutOrNull(TIMEOUT_MS) { lookup.await() }
    }
}

/**
 * What one open page may load: the page itself, where it redirects or links
 * to, and everything it asks for. All of it goes through [WebAddressPolicy]
 * (https only; nothing on this device or this network, by literal or by name),
 * with each host looked up once for the life of the page.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Prior: none (new file).
 */
class PrivatePageGuard(
    private val resolve: suspend (String) -> List<String>? = HostLookup::addresses,
) {
    /** Host to verdict. A host that passed is not looked up again; the https rule is still applied each time. */
    private val verdicts = ConcurrentHashMap<String, Boolean>()

    suspend fun allows(url: String): Boolean {
        if (!url.trim().startsWith("https://", ignoreCase = true)) return false
        val host = WebAddressPolicy.host(url) ?: return false
        verdicts[host]?.let { return it }
        val open = WebAddressPolicy.decide(url, WebAddressPolicy.Asked.USER_TAP, resolve) is WebAddressPolicy.Decision.Open
        verdicts[host] = open
        return open
    }

    /** For WebView's request callback, which runs off the main thread and waits for an answer. */
    fun allowsSubresource(url: String): Boolean =
        when (WebAddressPolicy.subresource(url)) {
            WebAddressPolicy.Fetch.NOTHING_TO_CHECK -> true
            WebAddressPolicy.Fetch.BLOCK -> false
            WebAddressPolicy.Fetch.CHECK -> runBlocking { allows(url) }
        }
}
