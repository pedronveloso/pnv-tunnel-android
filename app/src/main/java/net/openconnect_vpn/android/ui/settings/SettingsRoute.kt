package net.openconnect_vpn.android.ui.settings

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.preference.PreferenceManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.openconnect_vpn.android.core.DeviceStateReceiver
import net.openconnect_vpn.android.core.OpenVpnService
import net.openconnect_vpn.android.data.AppSettings
import net.openconnect_vpn.android.data.totals.TrafficTotalsStore
import net.openconnect_vpn.android.data.trackers.TrackerStore

@Composable
fun SettingsRoute(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var state by remember { mutableStateOf(read(context, prefs)) }
    val trafficTotals = remember(context) { TrafficTotalsStore.get(context) }
    val keepTrafficTotals by trafficTotals.keeping.collectAsStateWithLifecycle()
    val trackers = remember(context) { TrackerStore.get(context) }
    val keepTrackerTotals by trackers.keepingTotals.collectAsStateWithLifecycle()

    // the system's notification settings may have changed while we were away
    LifecycleResumeEffect(Unit) {
        state = read(context, prefs)
        onPauseOrDispose {}
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        state = read(context, prefs)
        // denied without a dialog: Android only lets its settings app change it now
        if (!granted &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false
        ) {
            context.openNotificationSettings()
        }
    }

    val actions = remember(context, prefs, permission, trafficTotals, trackers, onClose) {
        val readState = { read(context, prefs) }
        val openNotificationSettings = context::openNotificationSettings
        object : SettingsActions {
            override fun back() = onClose()

            override fun setKeepTrafficTotals(on: Boolean) = trafficTotals.setKeeping(on)

            override fun setKeepTrackerTotals(on: Boolean) = trackers.setKeepingTotals(on)

            override fun setReconnectOnNetworkChange(on: Boolean) = setForSession(AppSettings.RECONNECT_ON_NETWORK_CHANGE, on)

            override fun setPauseWhenScreenOff(on: Boolean) = setForSession(AppSettings.PAUSE_ON_SCREEN_OFF, on)

            override fun setVerboseLog(on: Boolean) = setForSession(AppSettings.VERBOSE_LOG, on)

            override fun setStatusNotification(on: Boolean) {
                prefs.edit { putBoolean(OpenVpnService.PREF_STATUS_NOTIFICATION, on) }
                state = readState()
                if (on && state.notificationsBlocked) allowNotifications()
            }

            /** A running connection is told to read these again. */
            private fun setForSession(key: String, on: Boolean) {
                prefs.edit(commit = true) { putBoolean(key, on) }
                state = readState()
                context.sendBroadcast(
                    Intent(DeviceStateReceiver.PREF_CHANGED).setPackage(context.packageName),
                    Manifest.permission.ACCESS_NETWORK_STATE,
                )
            }

            private fun allowNotifications() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings()
                }
            }
        }
    }
    val shown = state.copy(keepTrafficTotals = keepTrafficTotals, keepTrackerTotals = keepTrackerTotals)
    SettingsScreen(shown, actions, modifier)
}

private fun read(context: Context, prefs: SharedPreferences): SettingsUiState {
    val defaults = SettingsUiState()
    return SettingsUiState(
        reconnectOnNetworkChange = prefs.getBoolean(AppSettings.RECONNECT_ON_NETWORK_CHANGE, defaults.reconnectOnNetworkChange),
        pauseWhenScreenOff = prefs.getBoolean(AppSettings.PAUSE_ON_SCREEN_OFF, defaults.pauseWhenScreenOff),
        statusNotification = prefs.getBoolean(OpenVpnService.PREF_STATUS_NOTIFICATION, defaults.statusNotification),
        notificationsBlocked =
        !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
        verboseLog = prefs.getBoolean(AppSettings.VERBOSE_LOG, defaults.verboseLog),
    )
}

private fun Context.openNotificationSettings() {
    startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    )
}
