package net.openconnect_vpn.android.data.totals

import android.annotation.SuppressLint
import android.content.Context
import android.os.Process
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.openconnect_vpn.android.data.TunnelBytes
import net.openconnect_vpn.android.data.TunnelTrafficSession

/**
 * The all-time traffic totals, one for the whole app: connections add to them and the screens read them.
 * Nothing is counted or written unless the user switched it on. Everything stays on the device.
 */
class TrafficTotalsStore internal constructor(
    private val file: File,
    private val switch: StoredSwitch,
    /** The key of the app behind a user id. */
    private val appKey: (Int) -> String,
    /** Runs a task a little later. */
    private val later: (Runnable) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** What one connection adds. Its bytes are counted once, as they appear in [traffic]. */
    inner class Recorder internal constructor(private val traffic: TunnelTrafficSession) {
        private val keys = mutableMapOf<Int, String>()
        private val taken = mutableMapOf<Int, TunnelBytes>()
        private var takenUnattributed = TunnelBytes()
        private val pending = AtomicBoolean()
        private var finished = false

        /* packets come many to a second: save once for each burst */
        internal fun packets() {
            if (keeping.value && pending.compareAndSet(false, true)) {
                later {
                    pending.set(false)
                    collect()
                }
            }
        }

        /** Takes what was counted since the last call, and saves it if totals are kept. */
        internal fun collect(settledOnly: Boolean = true): Unit = synchronized(this@TrafficTotalsStore) {
            // a save may still be waiting when the connection ends: the last figures are already in
            if (finished) return
            val now = (if (settledOnly) traffic.settledSnapshot() else traffic.snapshot()) ?: return
            val added = mutableMapOf<String, TunnelBytes>()
            now.apps.forEach { (uid, bytes) ->
                // looked up when first seen, while the app is most likely still installed
                val key = keys.getOrPut(uid) { appKey(uid) }
                val more = bytes - (taken.put(uid, bytes) ?: TunnelBytes())
                if (more.total > 0) added[key] = (added[key] ?: TunnelBytes()) + more
            }
            val unattributed = now.unattributed - takenUnattributed
            takenUnattributed = now.unattributed
            if (keeping.value) add(added, unattributed)
        }

        /** Takes the last figures. Call before [traffic] is closed. */
        fun finish(): Unit = synchronized(this@TrafficTotalsStore) {
            traffic.onTraffic = null
            collect(settledOnly = false)
            finished = true
            recorders.remove(this)
        }
    }

    private val recorders = mutableSetOf<Recorder>()

    private val mutableKeeping = MutableStateFlow(switch.on)
    val keeping: StateFlow<Boolean> = mutableKeeping.asStateFlow()

    private val mutableTotals =
        MutableStateFlow(TrafficTotals.parse(runCatching { file.readText() }.getOrDefault("")))
    val totals: StateFlow<TrafficTotals> = mutableTotals.asStateFlow()

    @Synchronized
    fun record(traffic: TunnelTrafficSession): Recorder {
        val recorder = Recorder(traffic)
        recorders += recorder
        traffic.onTraffic = recorder::packets
        return recorder
    }

    /** Only what passes while this is on is counted. Switching it off keeps what is saved. */
    @Synchronized
    fun setKeeping(on: Boolean) {
        settle()
        switch.on = on
        mutableKeeping.value = on
    }

    @Synchronized
    fun erase() {
        settle()
        mutableTotals.value = TrafficTotals()
        file.delete()
    }

    /* what running connections counted so far belongs to the time before the change */
    private fun settle() = recorders.forEach { it.collect() }

    internal fun add(apps: Map<String, TunnelBytes>, unattributed: TunnelBytes) {
        if (apps.isEmpty() && unattributed.total == 0L) return
        val before = totals.value
        val after = TrafficTotals(
            since = if (before.since == 0L) clock() else before.since,
            apps = before.apps + apps.mapValues { (key, bytes) -> (before.apps[key] ?: TunnelBytes()) + bytes },
            unattributed = before.unattributed + unattributed,
        )
        mutableTotals.value = after
        file.replaceText(TrafficTotals.format(after))
    }

    companion object {
        private const val WRITE_DELAY_S = 5L

        // holds nothing of the context but a package manager of the application
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: TrafficTotalsStore? = null

        @JvmStatic
        fun get(context: Context): TrafficTotalsStore = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        internal fun create(context: Context): TrafficTotalsStore {
            val writer = Executors.newSingleThreadScheduledExecutor { Thread(it, "Traffic totals") }
            val packages = context.packageManager
            return TrafficTotalsStore(
                file = File(context.noBackupFilesDir, "traffic-totals.tsv"),
                switch = context.getSharedPreferences(TotalsPrefs.NAME, Context.MODE_PRIVATE)
                    .storedSwitch(TotalsPrefs.TRAFFIC),
                appKey = { uid ->
                    val names = packages.getPackagesForUid(uid)?.sorted().orEmpty()
                    when {
                        names.isNotEmpty() -> names.joinToString(",")
                        uid < Process.FIRST_APPLICATION_UID -> TrafficTotals.UID_PREFIX + uid
                        else -> TrafficTotals.UNKNOWN_APPS
                    }
                },
                later = { writer.schedule(it, WRITE_DELAY_S, TimeUnit.SECONDS) },
            )
        }
    }
}
