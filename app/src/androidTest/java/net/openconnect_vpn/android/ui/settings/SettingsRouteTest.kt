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

    private val prefs = PreferenceManager.getDefaultSharedPreferences(
        ApplicationProvider.getApplicationContext<Context>(),
    )

    @Before
    @After
    fun reset() {
        prefs.edit().remove("screenoff").commit()
    }

    private fun open() = compose.setContent { AppTheme { SettingsRoute(onClose = {}) } }

    @Test
    fun aSwitchIsSaved() {
        open()
        compose.onNodeWithText("Pause when asleep").assertIsOff().performClick().assertIsOn()

        assertEquals(true, prefs.getBoolean("screenoff", false))
    }

    @Test
    fun totalsAreOffUntilSwitchedOnAndStayOn() {
        val totals = ApplicationProvider.getApplicationContext<Context>()
        val traffic = TrafficTotalsStore.get(totals)
        val trackers = TrackerStore.get(totals)
        traffic.setKeeping(false)
        trackers.setKeepingTotals(false)
        open()

        listOf("Keep traffic totals", "Keep tracker blocking totals").forEach { title ->
            compose.onNodeWithText(title).performScrollTo().assertIsOff().performClick().assertIsOn()
        }

        assertEquals(true, traffic.keeping.value)
        assertEquals(true, trackers.keepingTotals.value)
        val saved = totals.getSharedPreferences("totals", Context.MODE_PRIVATE)
        assertEquals(true, saved.getBoolean("traffic", false) && saved.getBoolean("trackers", false))
        traffic.setKeeping(false)
        trackers.setKeepingTotals(false)
    }
}
