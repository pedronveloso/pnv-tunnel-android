package net.openconnect_vpn.android.ui.trackers

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.openconnect_vpn.android.data.trackers.TrackerCounts
import net.openconnect_vpn.android.data.trackers.TrackerLists
import net.openconnect_vpn.android.data.trackers.TrackerSettings
import net.openconnect_vpn.android.data.trackers.domainSuffixes

/** [label] is null when the app is not known. */
@Immutable
data class AppBlocks(val packageName: String, val label: String?, val count: Long)

@Immutable
data class RecentBlock(val domain: String, val packageName: String, val label: String?, val time: Long)

sealed interface ListUpdate {
    data object Idle : ListUpdate
    data object Running : ListUpdate
    data object Done : ListUpdate
    data class Failed(val reason: String) : ListUpdate
}

/** The counts added up over every connection. */
@Immutable
data class AllTimeBlocksUiState(
    /** The user switched the totals on. */
    val keeping: Boolean = false,
    val since: Long = 0,
    val total: Long = 0,
    /** The most blocked first. */
    val apps: ImmutableList<AppBlocks> = persistentListOf(),
)

@Immutable
data class TrackersUiState(
    val duckDuckGo: Boolean = false,
    val hagezi: Boolean = false,
    /** Lookups are encrypted to a server the user named, so there is nothing to filter. */
    val privateDns: Boolean = false,
    /** Blocked in the current connection, or the last one. */
    val total: Long = 0,
    /** The most blocked first. */
    val apps: ImmutableList<AppBlocks> = persistentListOf(),
    val recent: ImmutableList<RecentBlock> = persistentListOf(),
    val allTime: AllTimeBlocksUiState = AllTimeBlocksUiState(),
    val allowed: ImmutableList<String> = persistentListOf(),
    val blocked: ImmutableList<String> = persistentListOf(),
    val lists: TrackerLists = TrackerLists(),
    val update: ListUpdate = ListUpdate.Idle,
)

/** [labels] is what each package is called; a package without one is shown by its own name. */
internal fun trackersUiState(
    settings: TrackerSettings,
    counts: TrackerCounts,
    labels: Map<String, String>,
    allTime: TrackerCounts = TrackerCounts(),
    keeping: Boolean = false,
): TrackersUiState {
    fun label(packageName: String) = packageName.ifEmpty { null }?.let { labels[it] ?: it }
    fun apps(byApp: Map<String, Long>) = byApp.entries
        .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
        .map { AppBlocks(it.key, label(it.key), it.value) }
        .toImmutableList()
    return TrackersUiState(
        duckDuckGo = settings.duckDuckGo,
        hagezi = settings.hagezi,
        total = counts.total,
        apps = apps(counts.byApp),
        recent = counts.recent
            // a name allowed since it was blocked has nothing left to offer
            .filter { lookup -> domainSuffixes(lookup.domain).none(settings.allowed::contains) }
            .map { RecentBlock(it.domain, it.packageName, label(it.packageName), it.time) }
            .toImmutableList(),
        allTime = AllTimeBlocksUiState(keeping, allTime.since, allTime.total, apps(allTime.byApp)),
        allowed = settings.allowed.sorted().toImmutableList(),
        blocked = settings.blocked.sorted().toImmutableList(),
    )
}
