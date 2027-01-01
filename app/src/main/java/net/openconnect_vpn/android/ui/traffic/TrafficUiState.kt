package net.openconnect_vpn.android.ui.traffic

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.immutableListOf
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import net.openconnect_vpn.android.data.TunnelBytes
import net.openconnect_vpn.android.data.VpnTrafficSnapshot
import net.openconnect_vpn.android.data.totals.TrafficTotals

internal sealed interface TrafficUiState {
    data object Disconnected : TrafficUiState

    sealed interface Connected : TrafficUiState {
        val totals: TunnelBytes
    }

    data class Empty(override val totals: TunnelBytes) : Connected
    data class Unavailable(override val totals: TunnelBytes) : Connected
    data class Usage(
        override val totals: TunnelBytes,
        val apps: List<AppTrafficRow>,
        val unattributed: TunnelBytes,
    ) : Connected
}

/** [uid] is null when a total is kept by package name, or for apps that are not known. */
internal data class AppTrafficRow(
    val uid: Int?,
    val packageLabels: ImmutableList<String>,
    val bytes: TunnelBytes,
    val key: String = TrafficTotals.UID_PREFIX + uid,
)

/** The traffic added up over every connection. */
@Immutable
internal data class AllTimeTrafficUiState(
    /** The user switched the totals on. */
    val keeping: Boolean = false,
    val since: Long = 0,
    val totals: TunnelBytes = TunnelBytes(),
    /** The most traffic first. */
    val apps: ImmutableList<AppTrafficRow> = persistentListOf(),
    val unattributed: TunnelBytes = TunnelBytes(),
)

internal fun trafficUiState(
    snapshot: VpnTrafficSnapshot?,
    labelsByUid: Map<Int, ImmutableList<String>>,
): TrafficUiState {
    if (snapshot == null) return TrafficUiState.Disconnected
    val byApp = snapshot.byApp
    if (byApp?.available != true) return TrafficUiState.Unavailable(snapshot.totals)
    if (byApp.apps.isEmpty() && byApp.unattributed.total == 0L) return TrafficUiState.Empty(snapshot.totals)

    val apps = byApp.apps.map { (uid, bytes) -> AppTrafficRow(uid, labelsByUid[uid] ?: immutableListOf(), bytes) }
        .sortedWith(compareByDescending<AppTrafficRow> { it.bytes.total }.thenBy { it.uid })
    return TrafficUiState.Usage(snapshot.totals, apps, byApp.unattributed)
}

/** The package names behind a key of [TrafficTotals.apps]. */
internal fun packagesOf(key: String): List<String> =
    if (key == TrafficTotals.UNKNOWN_APPS || key.startsWith(TrafficTotals.UID_PREFIX)) emptyList() else key.split(',')

/** [labels] is what each package is called; a package without one is shown by its own name. */
internal fun allTimeTrafficUiState(
    keeping: Boolean,
    totals: TrafficTotals,
    labels: ImmutableMap<String, String> = persistentMapOf(),
): AllTimeTrafficUiState = AllTimeTrafficUiState(
    keeping = keeping,
    since = totals.since,
    totals = totals.total,
    apps = totals.apps.map { (key, bytes) ->
        AppTrafficRow(
            uid = key.removePrefix(TrafficTotals.UID_PREFIX).toIntOrNull()
                .takeIf { key.startsWith(TrafficTotals.UID_PREFIX) },
            packageLabels = packagesOf(key).map { labels[it] ?: it }.toImmutableList(),
            bytes = bytes,
            key = key,
        )
    }.sortedWith(compareByDescending<AppTrafficRow> { it.bytes.total }.thenBy { it.key }).toImmutableList(),
    unattributed = totals.unattributed,
)
