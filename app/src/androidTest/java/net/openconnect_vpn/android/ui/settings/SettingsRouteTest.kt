package net.openconnect_vpn.android.ui.settings

import android.content.Context
import android.preference.PreferenceManager
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import net.openconnect_vpn.android.data.AppSettings
import net.openconnect_vpn.android.data.totals.TotalsPrefs
import net.openconnect_vpn.android.data.totals.TrafficTotalsStore
import net.openconnect_vpn.android.data.trackers.TrackerStore
import net.openconnect_vpn.android.ui.theme.AppTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class SettingsRouteTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)

    @Before
    @After
    fun reset() {
        prefs.edit().remove(AppSettings.PAUSE_ON_SCREEN_OFF).commit()
    }

    private fun open() = compose.setContent { AppTheme { SettingsRoute(onClose = {}) } }

    @Test
    fun aSwitchIsSaved() {
        open()
        compose.onNodeWithText("Pause when asleep").assertIsOff().performClick().assertIsOn()

        assertEquals(true, prefs.getBoolean(AppSettings.PAUSE_ON_SCREEN_OFF, false))
    }

    @Test
    fun totalsAreOffUntilSwitchedOnAndStayOn() {
        val traffic = TrafficTotalsStore.get(context)
        val trackers = TrackerStore.get(context)
        traffic.setKeeping(false)
        trackers.setKeepingTotals(false)
        open()

        listOf("Keep traffic totals", "Keep tracker blocking totals").forEach { title ->
            compose.onNodeWithText(title).performScrollTo().assertIsOff().performClick().assertIsOn()
        }

        assertEquals(true, traffic.keeping.value)
        assertEquals(true, trackers.keepingTotals.value)
        val saved = context.getSharedPreferences(TotalsPrefs.NAME, Context.MODE_PRIVATE)
        assertEquals(true, saved.getBoolean(TotalsPrefs.TRAFFIC, false))
        assertEquals(true, saved.getBoolean(TotalsPrefs.TRACKERS, false))
        traffic.setKeeping(false)
        trackers.setKeepingTotals(false)
    }
}
