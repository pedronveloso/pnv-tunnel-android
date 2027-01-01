package net.openconnect_vpn.android.data.trackers

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.openconnect_vpn.android.data.totals.StoredSwitch
import net.openconnect_vpn.android.data.totals.replaceText

/**
 * The counts of blocked lookups: those of the current or last connection, in memory only, and the all-time
 * ones, which are counted and written only while the user has them switched on.
 */
internal class TrackerCounters(
    private val file: File,
    /** Where the counts were saved before there was a switch for it. */
    legacyFile: File,
    private val switch: StoredSwitch,
    /** Runs a task a little later. */
    private val later: (Runnable) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** The counts of one connection, which nothing an older one still does can change. */
    inner class Session internal constructor() {
        private val stats = TrackerStats()
        private var started = false

        /** The tunnel is up: from now on the screen shows this connection. Safe to call again. */
        fun start() = synchronized(this@TrackerCounters) {
            if (!started) {
                started = true
                current = this
                mutableSession.value = stats.snapshot()
            }
        }

        fun record(lookup: BlockedLookup): Unit = synchronized(this@TrackerCounters) {
            start()
            if (!stats.record(lookup)) return
            if (current === this) mutableSession.value = stats.snapshot()
            if (keeping.value) addToAllTime(lookup.packageName)
        }
    }

    private var current: Session? = null
    private val pending = AtomicBoolean()

    init {
        migrate(legacyFile)
    }

    private val mutableKeeping = MutableStateFlow(switch.on)
    val keeping: StateFlow<Boolean> = mutableKeeping.asStateFlow()

    private val mutableSession = MutableStateFlow(TrackerCounts())
    val session: StateFlow<TrackerCounts> = mutableSession.asStateFlow()

    private val mutableAllTime = MutableStateFlow(TrackerStats.parse(runCatching { file.readText() }.getOrDefault("")))
    val allTime: StateFlow<TrackerCounts> = mutableAllTime.asStateFlow()

    fun newSession() = Session()

    /** Switching off keeps what is saved. */
    @Synchronized
    fun setKeeping(on: Boolean) {
        flush()
        switch.on = on
        mutableKeeping.value = on
    }

    @Synchronized
    fun erase() {
        pending.set(false)
        mutableAllTime.value = TrackerCounts()
        file.delete()
    }

    /** Writes what has not been written yet. */
    @Synchronized
    fun flush() {
        if (pending.getAndSet(false)) file.replaceText(TrackerStats.format(allTime.value))
    }

    internal fun addToAllTime(packageName: String) {
        val before = allTime.value
        mutableAllTime.value = TrackerCounts(
            total = before.total + 1,
            byApp = before.byApp + (packageName to (before.byApp[packageName] ?: 0) + 1),
            since = if (before.total == 0L) clock() else before.since,
        )
        // lookups come in bursts: write once for each burst
        if (pending.compareAndSet(false, true)) later(::flush)
    }

    /*
     * Counts saved by an earlier version become the all-time ones, and their switch is turned on, so that
     * they go on as before. The old file goes only once the new one is there.
     */
    private fun migrate(legacyFile: File) {
        if (!legacyFile.exists()) return
        if (!file.exists()) {
            val old = TrackerStats.parse(runCatching { legacyFile.readText() }.getOrDefault(""))
            if (old.total == 0L) {
                legacyFile.delete()
                return
            }
            if (!file.replaceText(TrackerStats.format(TrackerCounts(old.total, old.byApp)))) return
        }
        switch.on = true
        legacyFile.delete()
    }
}
