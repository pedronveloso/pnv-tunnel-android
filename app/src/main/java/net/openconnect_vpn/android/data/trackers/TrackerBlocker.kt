package net.openconnect_vpn.android.data.trackers

import java.net.InetAddress
import net.openconnect_vpn.android.data.DirectDomains

/** The user's own choices. */
data class TrackerSettings(
    val duckDuckGo: Boolean = false,
    /** Domains never blocked, with their subdomains. */
    val allowed: Set<String> = emptySet(),
    /** Domains blocked for every app, with their subdomains. */
    val blocked: Set<String> = emptySet(),
    val hagezi: Boolean = false,
) {
    /** Blocking runs while either list is on. */
    val enabled: Boolean get() = duckDuckGo || hagezi
}

/** The apps behind a lookup. [exempt] for this app and for what came with the system. */
internal data class LookupOwner(val packages: List<String>, val exempt: Boolean)

/**
 * Looks at the DNS packets of one connection and answers the lookups of trackers itself.
 * Called on the connection's thread, one packet at a time.
 */
internal class TrackerBlocker(
    private val settings: () -> TrackerSettings,
    /** The lists switched on. A name is blocked if any of them has it. */
    private val lists: (TrackerSettings) -> List<TrackerList>,
    /** Null when Android cannot say who asked. */
    private val owner: (Headers) -> LookupOwner?,
    private val record: (BlockedLookup) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Told when the connection's tunnel is set up. */
    private val onTunnel: () -> Unit = {},
) {
    @Volatile
    private var servers: Set<InetAddress> = emptySet()

    @Volatile
    private var searchDomains: List<String> = emptyList()

    /** The DNS servers and search domains of the tunnel now being set up. */
    fun setTunnel(dnsServers: List<String>, searchDomain: String?) {
        servers = dnsServers.mapNotNull { server ->
            DirectDomains.literal(server.trim())?.let(InetAddress::getByAddress)
        }.toSet()
        searchDomains = searchDomain.orEmpty().lowercase().split(' ', ',').filter { it.isNotEmpty() }
        onTunnel()
    }

    /**
     * Null leaves [packet] as it is. An empty array drops it. Otherwise, for an outgoing query this is the
     * answer to give the app in place of sending it, and for an incoming one the answer to deliver.
     */
    fun handle(packet: ByteArray, outgoing: Boolean): ByteArray? {
        val choices = settings()
        if (!choices.enabled) return null
        return if (outgoing) handleQuery(packet, choices) else handleResponse(packet, choices)
    }

    private fun handleQuery(packet: ByteArray, choices: TrackerSettings): ByteArray? {
        val headers = DnsPackets.headers(packet) ?: return null
        // Private DNS set to automatic encrypts lookups if the tunnel's server offers it. Without an answer it does not.
        if (DnsPackets.isDnsOverTls(headers)) {
            return if (headers.destination.address in servers) ByteArray(0) else null
        }
        val question = DnsPackets.query(packet) ?: return null
        val name = question.name
        if (isWorkName(name) || domainSuffixes(name).any(choices.allowed::contains)) return null

        val userBlocked = domainSuffixes(name).any(choices.blocked::contains)
        val listing = if (userBlocked) emptyList() else lists(choices).filter { it.isTracker(name) }
        if (!userBlocked && listing.isEmpty()) return null

        val app = owner(question.headers)
        // the rules against breakage are for the lists: what the user blocks is blocked for every app
        if (!userBlocked && app != null && (app.exempt || listing.all { it.allows(name, app.packages) })) return null
        record(BlockedLookup(clock(), app?.packages?.firstOrNull().orEmpty(), name))
        return DnsPackets.blockedReply(packet, question)
    }

    /** An answer let through for one app must not reach another from Android's cache. */
    private fun handleResponse(packet: ByteArray, choices: TrackerSettings): ByteArray? {
        val question = DnsPackets.response(packet) ?: return null
        val name = question.name
        if (isWorkName(name) || domainSuffixes(name).any(choices.allowed::contains)) return null
        if (lists(choices).none { it.isTracker(name) }) return null
        return DnsPackets.withoutCaching(packet, question)
    }

    private fun isWorkName(name: String) = searchDomains.any { name == it || name.endsWith(".$it") }
}

/** A domain as typed or pasted, possibly inside an address. Null if there is none in it. */
internal fun normalizeDomain(text: String): String? {
    val host = text.trim().lowercase()
        .substringAfter("://").substringBefore('/').substringBefore(':')
        .removePrefix("*.").trim('.')
    val labels = host.split('.')
    val valid = host.length <= 253 && labels.size > 1 &&
        labels.all { label -> label.length in 1..63 && label.all { it.isLetterOrDigit() || it == '-' || it == '_' } }
    return host.takeIf { valid }
}
