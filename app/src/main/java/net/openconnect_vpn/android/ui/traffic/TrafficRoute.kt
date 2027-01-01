package net.openconnect_vpn.android.ui.traffic

import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.openconnect_vpn.android.data.VpnRepository
import net.openconnect_vpn.android.data.totals.TrafficTotalsStore

@Composable
fun TrafficRoute(repository: VpnRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val packages = context.packageManager
    val store = remember(context) { TrafficTotalsStore.get(context) }
    val states = remember(repository, packages) {
        val labelsByUid = mutableMapOf<Int, ImmutableList<String>>()
        repository.tunnelTraffic.map { snapshot ->
            if (snapshot == null) labelsByUid.clear()
            val missing = snapshot?.byApp?.apps?.keys.orEmpty() - labelsByUid.keys
            if (missing.isNotEmpty()) {
                labelsByUid.putAll(withContext(Dispatchers.IO) { missing.associateWith(packages::trafficAppLabels) })
            }
            trafficUiState(snapshot, labelsByUid)
        }
    }
    // The repository reads the activity's service binding on Main. Keep slow
    // package lookups on IO in a separate stage.
    val state by states.collectAsStateWithLifecycle(TrafficUiState.Disconnected)

    val keeping by store.keeping.collectAsStateWithLifecycle()
    val totals by store.totals.collectAsStateWithLifecycle()
    var labels by remember { mutableStateOf(persistentMapOf<String, String>().toImmutableMap()) }
    val names = totals.apps.keys.flatMap(::packagesOf).toSet()
    LaunchedEffect(names) {
        labels = withContext(Dispatchers.IO) { names.associateWith(packages::label).toImmutableMap() }
    }

    TrafficScreen(
        state = state,
        allTime = allTimeTrafficUiState(keeping, totals, labels),
        onBack = onBack,
        onKeepTotals = { store.setKeeping(true) },
        onErase = store::erase,
    )
}

private fun PackageManager.trafficAppLabels(uid: Int): ImmutableList<String> =
    getPackagesForUid(uid).orEmpty().sorted().map(::label).toImmutableList()

private fun PackageManager.label(name: String): String = try {
    getApplicationInfo(name, 0).loadLabel(this).toString().ifBlank { name }
} catch (_: PackageManager.NameNotFoundException) {
    name
}
