package net.openconnect_vpn.android.ui.components

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.openconnect_vpn.android.R
import net.openconnect_vpn.android.ui.theme.AppPreviews
import net.openconnect_vpn.android.ui.theme.AppTheme

/** What the figures on a screen cover. */
enum class Period { SESSION, ALL_TIME }

@Composable
fun PeriodSelector(selected: Period, onSelect: (Period) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        Period.entries.forEachIndexed { index, period ->
            SegmentedButton(
                selected = period == selected,
                onClick = { onSelect(period) },
                shape = SegmentedButtonDefaults.itemShape(index, Period.entries.size),
            ) {
                Text(stringResource(if (period == Period.SESSION) R.string.period_session else R.string.period_all_time))
            }
        }
    }
}

/**
 * What stands above all-time figures: since when they count, or that nothing is being counted and how to
 * change that.
 */
@Composable
fun AllTimeStatus(
    keeping: Boolean,
    hasData: Boolean,
    since: Long,
    onTurnOn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasData && since > 0) {
            Text(
                stringResource(
                    R.string.totals_since,
                    DateUtils.formatDateTime(context, since, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!keeping) {
            Text(
                stringResource(if (hasData) R.string.totals_paused else R.string.totals_off),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onTurnOn) { Text(stringResource(R.string.turn_on)) }
        } else if (!hasData) {
            Text(stringResource(R.string.totals_empty), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun EraseTotalsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier) { Text(stringResource(R.string.totals_erase)) }
}

/** Asks before saved totals are erased. Keep it outside lazy lists, whose items come and go. */
@Composable
fun EraseTotalsDialog(message: String, onErase: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.totals_erase_title)) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onErase()
                },
            ) { Text(stringResource(R.string.totals_erase_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@AppPreviews
@Composable
private fun TotalsPreview() {
    AppTheme {
        Surface {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PeriodSelector(Period.ALL_TIME, onSelect = {})
                AllTimeStatus(keeping = false, hasData = true, since = 1_798_761_600_000, onTurnOn = {})
                EraseTotalsButton(onClick = {})
            }
        }
    }
}
