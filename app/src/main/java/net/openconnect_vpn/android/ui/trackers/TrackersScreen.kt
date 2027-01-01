package net.openconnect_vpn.android.ui.trackers

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import net.openconnect_vpn.android.R
import net.openconnect_vpn.android.data.trackers.TrackerListInfo
import net.openconnect_vpn.android.data.trackers.TrackerLists
import net.openconnect_vpn.android.data.trackers.normalizeDomain
import net.openconnect_vpn.android.ui.components.ActionRow
import net.openconnect_vpn.android.ui.components.AllTimeStatus
import net.openconnect_vpn.android.ui.components.EraseTotalsButton
import net.openconnect_vpn.android.ui.components.EraseTotalsDialog
import net.openconnect_vpn.android.ui.components.Period
import net.openconnect_vpn.android.ui.components.PeriodSelector
import net.openconnect_vpn.android.ui.components.RowContentPadding
import net.openconnect_vpn.android.ui.components.rowColors
import net.openconnect_vpn.android.ui.components.SectionCard
import net.openconnect_vpn.android.ui.components.SwitchRow
import net.openconnect_vpn.android.ui.theme.AppPreviews
import net.openconnect_vpn.android.ui.theme.AppTheme

interface TrackersActions {
    fun back()
    fun setDuckDuckGo(on: Boolean)
    fun setHagezi(on: Boolean)
    fun allow(domain: String)
    fun block(domain: String)
    fun forget(domain: String)
    fun keepTotals()
    fun eraseTotals()
    fun updateList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackersScreen(
    state: TrackersUiState,
    actions: TrackersActions,
    modifier: Modifier = Modifier,
    initialPeriod: Period = Period.SESSION,
) {
    var period by rememberSaveable { mutableStateOf(initialPeriod) }
    var erasing by rememberSaveable { mutableStateOf(false) }
    if (erasing) {
        EraseTotalsDialog(
            stringResource(R.string.totals_erase_trackers),
            actions::eraseTotals,
            onDismiss = { erasing = false },
        )
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trackers_title)) },
                navigationIcon = {
                    IconButton(onClick = actions::back) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "switches") {
                SectionCard(title = stringResource(R.string.trackers_switch)) {
                    Text(
                        stringResource(R.string.trackers_switch_summary),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                    )
                    SwitchRow(
                        title = stringResource(R.string.trackers_duckduckgo),
                        supportingText = stringResource(R.string.trackers_duckduckgo_summary),
                        checked = state.duckDuckGo,
                        onCheckedChange = actions::setDuckDuckGo,
                    )
                    SwitchRow(
                        title = stringResource(R.string.trackers_hagezi),
                        supportingText = stringResource(R.string.trackers_hagezi_summary),
                        checked = state.hagezi,
                        onCheckedChange = actions::setHagezi,
                    )
                }
            }
            if ((state.duckDuckGo || state.hagezi) && state.privateDns) {
                item(key = "private dns") {
                    Text(
                        stringResource(R.string.trackers_private_dns),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item(key = "period") { PeriodSelector(period, onSelect = { period = it }) }
            when (period) {
                Period.SESSION -> session(state, actions)
                Period.ALL_TIME -> allTime(state.allTime, actions, onErase = { erasing = true })
            }
            item(key = "rules") { Rules(state.allowed, state.blocked, actions) }
            item(key = "lists") { ListCard(state.lists, state.update, onUpdate = actions::updateList) }
        }
    }
}

private fun LazyListScope.session(state: TrackersUiState, actions: TrackersActions) {
    item(key = "count") { BlockedCount(state.total) }
    if (state.apps.isNotEmpty()) {
        item(key = "apps") { AppCounts(state.apps) }
    }
    if (state.recent.isNotEmpty()) {
        item(key = "recent") { Recent(state.recent, onAllow = actions::allow) }
    }
}

private fun LazyListScope.allTime(state: AllTimeBlocksUiState, actions: TrackersActions, onErase: () -> Unit) {
    val hasData = state.total > 0
    item(key = "status") { AllTimeStatus(state.keeping, hasData, state.since, onTurnOn = actions::keepTotals) }
    if (!hasData) return
    item(key = "total") { BlockedCount(state.total) }
    item(key = "total apps") { AppCounts(state.apps) }
    item(key = "erase") { EraseTotalsButton(onErase) }
}

@Composable
private fun BlockedCount(total: Long, modifier: Modifier = Modifier) {
    SectionCard(modifier, title = stringResource(R.string.trackers_blocked_title)) {
        InfoRow(title = NumberFormat.getIntegerInstance().format(total))
    }
}

@Composable
private fun AppCounts(apps: ImmutableList<AppBlocks>, modifier: Modifier = Modifier) {
    SectionCard(modifier, title = stringResource(R.string.trackers_by_app)) {
        apps.forEach { app ->
            InfoRow(title = app.label ?: stringResource(R.string.trackers_unknown_app)) {
                Text(NumberFormat.getIntegerInstance().format(app.count))
            }
        }
    }
}

@Composable
private fun Recent(recent: ImmutableList<RecentBlock>, onAllow: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    SectionCard(modifier, title = stringResource(R.string.trackers_recent)) {
        recent.forEach { lookup ->
            InfoRow(
                title = lookup.domain,
                supportingText = stringResource(
                    R.string.two_details,
                    lookup.label ?: stringResource(R.string.trackers_unknown_app),
                    DateUtils.formatDateTime(context, lookup.time, DateUtils.FORMAT_SHOW_TIME),
                ),
            ) {
                TextButton(onClick = { onAllow(lookup.domain) }) { Text(stringResource(R.string.trackers_allow)) }
            }
        }
    }
}

@Composable
private fun Rules(
    allowed: ImmutableList<String>,
    blocked: ImmutableList<String>,
    actions: TrackersActions,
    modifier: Modifier = Modifier,
) {
    var adding by rememberSaveable { mutableStateOf<Boolean?>(null) }
    SectionCard(modifier, title = stringResource(R.string.trackers_rules)) {
        ActionRow(title = stringResource(R.string.trackers_add_allowed), onClick = { adding = true })
        allowed.forEach { domain -> Rule(domain, R.string.trackers_always_allowed, actions::forget) }
        ActionRow(title = stringResource(R.string.trackers_add_blocked), onClick = { adding = false })
        blocked.forEach { domain -> Rule(domain, R.string.trackers_always_blocked, actions::forget) }
        adding?.let { allow ->
            DomainDialog(
                title = stringResource(if (allow) R.string.trackers_add_allowed else R.string.trackers_add_blocked),
                onDismiss = { adding = null },
                onAdd = { domain ->
                    adding = null
                    if (allow) actions.allow(domain) else actions.block(domain)
                },
            )
        }
    }
}

/** A row that only shows something; its button, if any, is the thing to press. */
@Composable
private fun InfoRow(
    title: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    content: @Composable (() -> Unit)? = null,
) {
    ListItem(
        supportingContent = supportingText?.let { { Text(it) } },
        trailingContent = content,
        colors = rowColors(),
        contentPadding = RowContentPadding,
        modifier = modifier,
    ) { Text(title) }
}

@Composable
private fun Rule(domain: String, kind: Int, onRemove: (String) -> Unit, modifier: Modifier = Modifier) {
    InfoRow(title = domain, modifier = modifier, supportingText = stringResource(kind)) {
        TextButton(onClick = { onRemove(domain) }) { Text(stringResource(R.string.remove)) }
    }
}

@Composable
private fun DomainDialog(title: String, onDismiss: () -> Unit, onAdd: (String) -> Unit, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.trackers_domain)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(enabled = normalizeDomain(text) != null, onClick = { onAdd(text) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ListCard(lists: TrackerLists, update: ListUpdate, onUpdate: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(modifier, title = stringResource(R.string.trackers_lists)) {
        lists.duckDuckGo?.let { ListRow(stringResource(R.string.trackers_duckduckgo), it) }
        lists.hagezi?.let { ListRow(stringResource(R.string.trackers_hagezi), it) }
        ActionRow(
            title = stringResource(R.string.trackers_update),
            supportingText = when (update) {
                ListUpdate.Idle -> null
                ListUpdate.Running -> stringResource(R.string.trackers_updating)
                ListUpdate.Done -> stringResource(R.string.trackers_updated)
                is ListUpdate.Failed -> stringResource(R.string.trackers_update_failed, update.reason)
            },
            enabled = update != ListUpdate.Running,
            onClick = onUpdate,
        )
    }
}

@Composable
private fun ListRow(name: String, list: TrackerListInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val from = stringResource(
        if (list.downloaded) R.string.trackers_list_downloaded else R.string.trackers_list_bundled,
        DateUtils.formatDateTime(context, list.version, DateUtils.FORMAT_SHOW_YEAR),
    )
    InfoRow(
        title = name,
        modifier = modifier,
        supportingText = stringResource(
            R.string.two_details,
            stringResource(R.string.trackers_list_domains, list.domains),
            from,
        ),
    )
}

private object NoTrackersActions : TrackersActions {
    override fun back() = Unit
    override fun setDuckDuckGo(on: Boolean) = Unit
    override fun setHagezi(on: Boolean) = Unit
    override fun allow(domain: String) = Unit
    override fun block(domain: String) = Unit
    override fun forget(domain: String) = Unit
    override fun keepTotals() = Unit
    override fun eraseTotals() = Unit
    override fun updateList() = Unit
}

@AppPreviews
@Composable
private fun TrackersScreenPreview() {
    AppTheme {
        TrackersScreen(
            TrackersUiState(
                duckDuckGo = true,
                total = 1_284,
                apps = persistentListOf(AppBlocks("com.example.news", "News", 912), AppBlocks("", null, 3)),
                recent = persistentListOf(RecentBlock("a.applovin.com", "com.example.game", "Game", 0)),
                allowed = persistentListOf("example.com"),
                lists = TrackerLists(
                    TrackerListInfo(272, 1_688_648_647_512, downloaded = false),
                    TrackerListInfo(102_131, 1_798_758_060_000, downloaded = true),
                ),
            ),
            NoTrackersActions,
        )
    }
}
