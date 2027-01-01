package net.openconnect_vpn.android.data.trackers

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.os.Process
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

/** What the screen shows about the list in use. */
data class TrackerListInfo(val domains: Int, val version: Long, val downloaded: Boolean)

/**
 * The tracker blocking settings, counts and list, one for the whole app: the connection writes the counts
 * and the screen reads them. Everything stays on the device; the list is only fetched by [update].
 */
class TrackerStore private constructor(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("trackers", Context.MODE_PRIVATE)
    private val listFile = File(context.filesDir, "tracker-list.json")
    private val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "Tracker counts") }
    private val counters = TrackerCounters(
        file = File(context.noBackupFilesDir, "tracker-totals.tsv"),
        legacyFile = File(context.filesDir, "tracker-counts.tsv"),
        switch = context.getSharedPreferences("totals", Context.MODE_PRIVATE).storedSwitch("trackers"),
        later = { writer.schedule(it, WRITE_DELAY_S, TimeUnit.SECONDS) },
    )

    private val mutableSettings = MutableStateFlow(readSettings())
    val settings: StateFlow<TrackerSettings> = mutableSettings.asStateFlow()

    /** The counts of the current connection, or of the last one. */
    val counts: StateFlow<TrackerCounts> get() = counters.session

    val allTime: StateFlow<TrackerCounts> get() = counters.allTime

    /** The user switched the all-time counts on. */
    val keepingTotals: StateFlow<Boolean> get() = counters.keeping

    @Volatile
    private var list: TrackerList? = null

    fun setEnabled(on: Boolean) = save { putBoolean(ENABLED, on) }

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

    /** Slow the first time: call off the main thread. */
    fun listInfo(): TrackerListInfo? = currentList()?.let { TrackerListInfo(it.domainCount, it.version, listFile.exists()) }

    /**
     * Fetches the current list from DuckDuckGo and uses it from now on. The one in use stays if this fails.
     * Blocks: call off the main thread.
     */
    @Throws(IOException::class)
    fun update() {
        val connection = URL(LIST_URL).openConnection() as HttpsURLConnection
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
            parse(text)
        } catch (e: JSONException) {
            throw IOException("The list cannot be read", e)
        }
        // an empty or cut down list would silently turn blocking off
        if (fetched.domainCount < MIN_DOMAINS) throw IOException("The list is too short")
        // a file of its own: the screen can be left and opened again while an update runs
        val temporary = File.createTempFile("tracker-list", ".tmp", context.filesDir)
        temporary.writeText(text)
        replaceList(temporary, fetched)
    }

    /* Under the same lock as currentList(), which might otherwise put back the list it was reading. */
    @Synchronized
    private fun replaceList(downloaded: File, fetched: TrackerList) {
        if (!downloaded.renameTo(listFile)) throw IOException("The list cannot be saved")
        list = fetched
    }

    /** The blocker of one connection. Java would otherwise see an internal function under a mangled name. */
    @JvmName("blocker")
    internal fun blocker(): TrackerBlocker {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val owners = ConcurrentHashMap<Int, LookupOwner>()
        // read it now rather than at the first lookup of the connection
        writer.execute { currentList() }
        val session = counters.newSession()
        return TrackerBlocker(
            settings = { settings.value },
            list = ::currentList,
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

    @Synchronized
    private fun currentList(): TrackerList? {
        list?.let { return it }
        if (listFile.exists()) {
            try {
                return parse(listFile.readText()).also { list = it }
            } catch (e: IOException) {
                Timber.tag(TAG).w(e, "Cannot read the downloaded list")
            } catch (e: JSONException) {
                Timber.tag(TAG).w(e, "Cannot read the downloaded list")
            }
            listFile.delete()
        }
        return try {
            parse(asset("android-tds.json")).also { list = it }
        } catch (e: IOException) {
            Timber.tag(TAG).e(e, "Cannot read the bundled list")
            null
        } catch (e: JSONException) {
            Timber.tag(TAG).e(e, "Cannot read the bundled list")
            null
        }
    }

    private fun parse(blocklist: String) = TrackerList.parse(
        blocklist,
        asset("app_tracker_exception_rules.json"),
        asset("app_tracker_app_exclusion_list.json"),
    )

    private fun asset(name: String) = context.assets.open("trackers/$name").use { it.readBytes().decodeToString() }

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
        enabled = prefs.getBoolean(ENABLED, false),
        allowed = prefs.getStringSet(ALLOWED, null).orEmpty().toSet(),
        blocked = prefs.getStringSet(BLOCKED, null).orEmpty().toSet(),
    )

    companion object {
        const val LIST_URL = "https://staticcdn.duckduckgo.com/trackerblocking/appTP/2.1/android-tds.json"
        private const val TAG = "Trackers"
        private const val ENABLED = "enabled"
        private const val ALLOWED = "allowed"
        private const val BLOCKED = "blocked"
        private const val RESOLVER_UID = 1051
        private const val TIMEOUT_MS = 20_000
        private const val MAX_LIST_BYTES = 8 * 1024 * 1024
        private const val MIN_DOMAINS = 100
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
