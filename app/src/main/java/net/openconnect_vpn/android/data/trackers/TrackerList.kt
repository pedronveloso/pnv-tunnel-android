package net.openconnect_vpn.android.data.trackers

import java.io.IOException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * One blocklist, DuckDuckGo's or HaGeZi's, with the rules DuckDuckGo ships against breakage.
 * A name is matched by itself and by each of its parent domains, the most specific entry winning.
 */
class TrackerList internal constructor(
    /** When the list was made, in milliseconds. */
    val version: Long,
    /** By domain: the company that owns it, or null for a domain the list says to leave alone. */
    private val trackers: Map<String, Tracker>,
    /** The company of each app the list knows. */
    private val appOwners: Map<String, String>,
    private val exceptions: Map<String, Set<String>>,
    private val excludedApps: Set<String>,
) {
    internal data class Tracker(val owner: String, val block: Boolean)

    val domainCount: Int = trackers.values.count { it.block }

    /** True if lookups of [host] are blocked for apps that no rule lets through. */
    fun isTracker(host: String): Boolean = entry(host)?.block == true

    /** True if one of the apps sharing a user id may reach [host] although it is a tracker. */
    fun allows(host: String, packages: Collection<String>): Boolean {
        val owner = entry(host)?.owner
        return packages.any { it in excludedApps || (owner != null && appOwners[it] == owner) } ||
            domainSuffixes(host).any { domain -> exceptions[domain]?.let { apps -> packages.any(apps::contains) } == true }
    }

    private fun entry(host: String): Tracker? = domainSuffixes(host).firstNotNullOfOrNull(trackers::get)

    companion object {
        /** Throws `JSONException` if a file is not what it should be. */
        fun parse(blocklist: String, exceptionRules: String, exclusions: String): TrackerList {
            val list = JSONObject(blocklist)
            val trackers = list.getJSONObject("trackers")
            val owners = list.getJSONObject("packageNames")
            return TrackerList(
                version = list.optLong("version"),
                trackers = trackers.keys().asSequence().associateWith { domain ->
                    val tracker = trackers.getJSONObject(domain)
                    Tracker(tracker.getJSONObject("owner").getString("name"), tracker.getString("default") == "block")
                },
                appOwners = owners.keys().asSequence().associateWith(owners::getString),
                exceptions = exceptions(exceptionRules),
                excludedApps = excluded(exclusions),
            )
        }

        /**
         * A list of one domain to a line, each standing for its subdomains too, with `#` comments, as HaGeZi
         * publishes them. The rules against breakage are DuckDuckGo's; none of its companies applies.
         * Throws `IOException` if the text is something else, or is cut short.
         */
        fun parseDomains(list: String, exceptionRules: String, exclusions: String): TrackerList {
            val header = DomainListHeader.parse(list.lineSequence())
            // without its length, a list cut short cannot be told from a whole one
            val entries = header.entries ?: throw IOException("The list does not say how long it is")
            val listed = Tracker(owner = "", block = true)
            val trackers = HashMap<String, Tracker>()
            var read = 0
            list.lineSequence().forEach { line ->
                if (line.isEmpty() || line.startsWith('#')) return@forEach
                val domain = line.trim()
                if (!domain.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) {
                    throw IOException("The list cannot be read")
                }
                if (domain.isNotEmpty()) {
                    trackers[domain.lowercase()] = listed
                    read++
                }
            }
            // lines, not names: the same name may be listed twice
            if (read < entries) throw IOException("The list is cut short")
            return TrackerList(
                version = header.modified,
                trackers = trackers,
                appOwners = emptyMap(),
                exceptions = exceptions(exceptionRules),
                excludedApps = excluded(exclusions),
            )
        }

        private fun exceptions(rules: String) = JSONObject(rules).getJSONArray("rules").objects()
            .associate { rule -> rule.getString("rule") to rule.getJSONArray("packageNames").strings().toSet() }

        private fun excluded(exclusions: String) = JSONObject(exclusions).getJSONArray("unprotectedApps").objects()
            .map { it.getString("packageName") }.toSet()

        private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

        private fun JSONArray.strings() = (0 until length()).map(::getString)
    }
}

/** What the comments at the top of a domain list say about it. Either part may be missing. */
internal data class DomainListHeader(val entries: Int?, val modified: Long) {
    companion object {
        private const val ENTRIES = "# Number of entries:"
        private const val MODIFIED = "# Last modified:"

        fun parse(lines: Sequence<String>): DomainListHeader {
            var entries: Int? = null
            var modified = 0L
            for (line in lines) {
                if (!line.startsWith('#')) break
                if (line.startsWith(ENTRIES)) entries = line.removePrefix(ENTRIES).trim().toIntOrNull()
                if (line.startsWith(MODIFIED)) modified = time(line.removePrefix(MODIFIED).trim())
            }
            return DomainListHeader(entries, modified)
        }

        private fun time(text: String): Long = try {
            SimpleDateFormat("d MMM yyyy HH:mm z", Locale.US).parse(text)?.time ?: 0
        } catch (_: ParseException) {
            0
        }
    }
}

/** "a.b.c", then "b.c", then "c". */
internal fun domainSuffixes(host: String): Sequence<String> =
    generateSequence(host) { it.substringAfter('.', "").ifEmpty { null } }
