package net.openconnect_vpn.android.data.trackers

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.Process
import net.openconnect_vpn.android.data.totals.TotalsPrefs
import net.openconnect_vpn.android.data.totals.storedSwitch
import timber.log.Timber
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONException

/** What the screen shows about a list in use. */
data class TrackerListInfo(val domains: Int, val version: Long, val downloaded: Boolean)

data class TrackerLists(val duckDuckGo: TrackerListInfo? = null, val hagezi: TrackerListInfo? = null)

/**
 * The tracker blocking settings, counts and lists, one for the whole app: the connection writes the counts
 * and the screen reads them. Everything stays on the device; the lists are only fetched by [update].
 */
class TrackerStore private constructor(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "Tracker counts") }
    private val counters = TrackerCounters(
        file = File(context.noBackupFilesDir, "tracker-totals.tsv"),
        legacyFile = File(context.filesDir, "tracker-counts.tsv"),
        switch = context.getSharedPreferences(TotalsPrefs.NAME, Context.MODE_PRIVATE)
            .storedSwitch(TotalsPrefs.TRACKERS),
        later = { writer.schedule(it, WRITE_DELAY_S, TimeUnit.SECONDS) },
    )

    private val mutableSettings = MutableStateFlow(readSettings())
    val settings: StateFlow<TrackerSettings> = mutableSettings.asStateFlow()

    /** The counts of the current connection, or of the last one. */
    val counts: StateFlow<TrackerCounts> get() = counters.session

    val allTime: StateFlow<TrackerCounts> get() = counters.allTime

    /** The user switched the all-time counts on. */
    val keepingTotals: StateFlow<Boolean> get() = counters.keeping

    /** A list in use: the downloaded file if there is one, or else the one built into the app. */
    private inner class Source(
        val name: String,
        val url: String,
        val asset: String,
        fileName: String,
        val minDomains: Int,
        val parse: (String) -> TrackerList,
    ) {
        val file = File(context.filesDir, fileName)

        @Volatile
        private var list: TrackerList? = null

        /** Slow the first time: call off the main thread. */
        @Synchronized
        fun current(): TrackerList? {
            list?.let { return it }
            if (file.exists()) {
                try {
                    return parse(file.readText()).also { list = it }
                } catch (e: IOException) {
                    Timber.tag(TAG).w(e, "Cannot read the downloaded %s list", name)
                } catch (e: JSONException) {
                    Timber.tag(TAG).w(e, "Cannot read the downloaded %s list", name)
                }
                file.delete()
            }
            return try {
                parse(asset(asset)).also { list = it }
            } catch (e: IOException) {
                Timber.tag(TAG).e(e, "Cannot read the bundled %s list", name)
                null
            } catch (e: JSONException) {
                Timber.tag(TAG).e(e, "Cannot read the bundled %s list", name)
                null
            }
        }

        /* Under the same lock as current(), which might otherwise put back the list it was reading. */
        @Synchronized
        fun replace(downloaded: File, fetched: TrackerList) {
            if (!downloaded.renameTo(file)) throw IOException("The list cannot be saved")
            list = fetched
        }

        /** Frees the memory of a list that has been switched off. */
        @Synchronized
        fun unload() {
            list = null
        }
    }

    private val duckDuckGo = Source(
        "DuckDuckGo", DUCKDUCKGO_URL, "android-tds.json", "tracker-list.json", MIN_DOMAINS,
    ) { TrackerList.parse(it, asset(EXCEPTIONS), asset(EXCLUSIONS)) }

    private val hagezi = Source(
        "HaGeZi", HAGEZI_URL, "hagezi-light.txt", "hagezi-list.txt", MIN_HAGEZI_DOMAINS,
    ) { TrackerList.parseDomains(it, asset(EXCEPTIONS), asset(EXCLUSIONS)) }

    fun setDuckDuckGo(on: Boolean) = switch(duckDuckGo, DUCKDUCKGO, on)

    fun setHagezi(on: Boolean) = switch(hagezi, HAGEZI, on)

    private fun switch(source: Source, key: String, on: Boolean) {
        save { putBoolean(key, on) }
        // loaded now rather than at the first lookup it is needed for
        writer.execute { if (on) source.current() else source.unload() }
    }

    /** Adds [domain] to the domains always allowed, taking it off the blocked ones. */
    fun allow(domain: String) = choose(domain, ALLOWED, BLOCKED)

    fun block(domain: String) = choose(domain, BLOCKED, ALLOWED)

    /** Takes [domain] off both of the user's lists. */
    fun forget(domain: String) = save {
        putStringSet(ALLOWED, settings.value.allowed - domain)
        putStringSet(BLOCKED, settings.value.blocked - domain)
    }

    fun setKeepingTotals(on: Boolean) = counters.setKeeping(on)

    fun eraseTotals() = counters.erase()

    /** Saves what was counted a moment ago, as a connection ends. */
    fun flush() = counters.flush()

    /** Reads files: call off the main thread. */
    fun listInfo() = TrackerLists(duckDuckGo.current()?.let { info(duckDuckGo, it.domainCount, it.version) }, hageziInfo())

    /* the top of the file says enough: the whole list need not be read while it is off */
    private fun hageziInfo(): TrackerListInfo? = try {
        val header = if (hagezi.file.exists()) {
            hagezi.file.bufferedReader().use { DomainListHeader.parse(it.lineSequence()) }
        } else {
            context.assets.open("trackers/${hagezi.asset}").bufferedReader()
                .use { DomainListHeader.parse(it.lineSequence()) }
        }
        header.entries?.let { info(hagezi, it, header.modified) }
    } catch (e: IOException) {
        Timber.tag(TAG).w(e, "Cannot read the HaGeZi list")
        null
    }

    private fun info(source: Source, domains: Int, version: Long) =
        TrackerListInfo(domains, version, source.file.exists())

    /**
     * Fetches the current lists and uses them from now on. Each is on its own: the one in use stays if its
     * download fails. Blocks: call off the main thread.
     */
    @Throws(IOException::class)
    fun update() {
        val failures = listOf(duckDuckGo, hagezi).mapNotNull { source ->
            try {
                update(source)
                null
            } catch (e: IOException) {
                Timber.tag(TAG).w(e, "Cannot update the %s list", source.name)
                "${source.name}: ${e.localizedMessage ?: e.javaClass.simpleName}"
            }
        }
        // a switched off list need not stay in memory
        if (!settings.value.hagezi) hagezi.unload()
        if (failures.isNotEmpty()) throw IOException(failures.joinToString("; "))
    }

    private fun update(source: Source) {
        val connection = URL(source.url).openConnection() as HttpsURLConnection
        val text = try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode != HttpsURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input ->
                // InputStream.readNBytes needs API 33
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    bytes.write(buffer, 0, read)
                    if (bytes.size() > MAX_LIST_BYTES) throw IOException("The list is too large")
                }
                bytes.toByteArray().decodeToString()
            }
        } finally {
            connection.disconnect()
        }
        val fetched = try {
            source.parse(text)
        } catch (e: JSONException) {
            throw IOException("The list cannot be read", e)
        }
        // an empty or cut down list would silently turn blocking off
        if (fetched.domainCount < source.minDomains) throw IOException("The list is too short")
        // a file of its own: the screen can be left and opened again while an update runs
        val temporary = File.createTempFile("tracker-list", ".tmp", context.filesDir)
        temporary.writeText(text)
        source.replace(temporary, fetched)
    }

    /** The blocker of one connection. Java would otherwise see an internal function under a mangled name. */
    @JvmName("blocker")
    internal fun blocker(): TrackerBlocker {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val owners = ConcurrentHashMap<Int, LookupOwner>()
        // read them now rather than at the first lookup of the connection
        writer.execute { lists(settings.value) }
        val session = counters.newSession()
        return TrackerBlocker(
            settings = { settings.value },
            lists = ::lists,
            owner = { headers ->
                val uid = try {
                    connectivity?.getConnectionOwnerUid(headers.protocol, headers.source, headers.destination)
                } catch (_: RuntimeException) {
                    // the VPN may have just been revoked or replaced
                    null
                }
                uid?.let { owners[it] ?: lookupOwner(it)?.also { found -> owners[uid] = found } }
            },
            record = session::record,
            onTunnel = session::start,
        )
    }

    private fun lists(choices: TrackerSettings) = listOfNotNull(
        if (choices.duckDuckGo) duckDuckGo.current() else null,
        if (choices.hagezi) hagezi.current() else null,
    )

    private fun lookupOwner(uid: Int): LookupOwner? {
        // no owner, root and the resolver itself say nothing about which app asked
        if (uid == Process.INVALID_UID || uid == Process.ROOT_UID || uid == RESOLVER_UID) return null
        val packages = context.packageManager.getPackagesForUid(uid)?.sorted().orEmpty()
        // as DuckDuckGo does: what came with the system is left alone, as blocking it tends to break the phone
        val system = uid < Process.FIRST_APPLICATION_UID ||
            packages.any { name ->
                runCatching { context.packageManager.getApplicationInfo(name, 0).flags }
                    .getOrDefault(0) and ApplicationInfo.FLAG_SYSTEM != 0
            }
        return LookupOwner(packages, exempt = system || context.packageName in packages)
    }

    internal fun asset(name: String) = context.assets.open("trackers/$name").use { it.readBytes().decodeToString() }

    private fun choose(domain: String, into: String, outOf: String) {
        val name = normalizeDomain(domain) ?: return
        save {
            putStringSet(into, prefs.getStringSet(into, null).orEmpty() + name)
            putStringSet(outOf, prefs.getStringSet(outOf, null).orEmpty() - name)
        }
    }

    private fun save(changes: SharedPreferences.Editor.() -> Unit) {
        prefs.edit(action = changes)
        mutableSettings.value = readSettings()
    }

    private fun readSettings() = TrackerSettings(
        duckDuckGo = prefs.getBoolean(DUCKDUCKGO, false),
        allowed = prefs.getStringSet(ALLOWED, null).orEmpty().toSet(),
        blocked = prefs.getStringSet(BLOCKED, null).orEmpty().toSet(),
        hagezi = prefs.getBoolean(HAGEZI, false),
    )

    companion object {
        const val DUCKDUCKGO_URL = "https://staticcdn.duckduckgo.com/trackerblocking/appTP/2.1/android-tds.json"
        const val HAGEZI_URL =
            "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt"
        private const val TAG = "Trackers"
        private const val PREFS = "trackers"
        // the key from when there was one list
        private const val DUCKDUCKGO = "enabled"
        private const val HAGEZI = "hagezi"
        private const val EXCEPTIONS = "app_tracker_exception_rules.json"
        private const val EXCLUSIONS = "app_tracker_app_exclusion_list.json"
        private const val ALLOWED = "allowed"
        private const val BLOCKED = "blocked"
        private const val RESOLVER_UID = 1051
        private const val TIMEOUT_MS = 20_000
        private const val MAX_LIST_BYTES = 8 * 1024 * 1024
        private const val MIN_DOMAINS = 100
        private const val MIN_HAGEZI_DOMAINS = 10_000
        private const val WRITE_DELAY_S = 5L

        // holds the application context only
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: TrackerStore? = null

        @JvmStatic
        fun get(context: Context): TrackerStore = instance ?: synchronized(this) {
            instance ?: TrackerStore(context.applicationContext).also { instance = it }
        }
    }
}
