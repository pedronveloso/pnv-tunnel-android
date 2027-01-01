package net.openconnect_vpn.android.data.totals

import net.openconnect_vpn.android.data.TunnelBytes

/**
 * Traffic added up over every connection since [since], in milliseconds.
 *
 * An app is known by its package name, not by its user id, which Android can give to another app after an
 * uninstall. Apps sharing a user id are one entry, their package names separated by commas.
 */
data class TrafficTotals(
    val since: Long = 0,
    val apps: Map<String, TunnelBytes> = emptyMap(),
    val unattributed: TunnelBytes = TunnelBytes(),
) {
    /** Everything, so that the figures on a screen add up. */
    val total: TunnelBytes get() = apps.values.fold(unattributed, TunnelBytes::plus)

    val isEmpty: Boolean get() = total.total == 0L

    companion object {
        /** The key of an app Android gave no package for: a system user id, or an app gone by then. */
        const val UID_PREFIX = "uid:"
        const val UNKNOWN_APPS = "unknown"

        /** One line for each value, tab-separated. */
        fun format(totals: TrafficTotals): String = buildString {
            append("S\t").append(totals.since).append('\n')
            append("U\t").append(totals.unattributed.received).append('\t').append(totals.unattributed.sent).append('\n')
            totals.apps.forEach { (app, bytes) ->
                append("A\t").append(app).append('\t').append(bytes.received).append('\t').append(bytes.sent).append('\n')
            }
        }

        /** Lines that cannot be read are left out. */
        fun parse(text: String): TrafficTotals {
            var since = 0L
            var unattributed = TunnelBytes()
            val apps = mutableMapOf<String, TunnelBytes>()
            text.lineSequence().map { it.split('\t') }.forEach { parts ->
                when {
                    parts.size == 2 && parts[0] == "S" -> since = parts[1].toLongOrNull() ?: 0
                    parts.size == 3 && parts[0] == "U" -> bytes(parts[1], parts[2])?.let { unattributed = it }
                    parts.size == 4 && parts[0] == "A" -> bytes(parts[2], parts[3])?.let { apps[parts[1]] = it }
                }
            }
            return TrafficTotals(since, apps, unattributed)
        }

        private fun bytes(received: String, sent: String): TunnelBytes? {
            val down = received.toLongOrNull()
            val up = sent.toLongOrNull()
            return if (down == null || up == null || down < 0 || up < 0) null else TunnelBytes(down, up)
        }
    }
}

internal operator fun TunnelBytes.plus(other: TunnelBytes) = TunnelBytes(received + other.received, sent + other.sent)

/** What has been added since [before]. */
internal operator fun TunnelBytes.minus(before: TunnelBytes) = TunnelBytes(
    (received - before.received).coerceAtLeast(0),
    (sent - before.sent).coerceAtLeast(0),
)
