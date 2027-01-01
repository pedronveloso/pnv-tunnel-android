package net.openconnect_vpn.android.ui.traffic

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.collections.immutable.immutableListOf
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import net.openconnect_vpn.android.data.TunnelBytes
import net.openconnect_vpn.android.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TrafficScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var allTime by mutableStateOf(AllTimeTrafficUiState())
    private var erased = 0
    private var turnedOn = 0

    private fun open() = compose.setContent {
        AppTheme {
            TrafficScreen(
                TrafficUiState.Disconnected,
                allTime,
                onBack = {},
                onKeepTotals = { turnedOn++ },
                onErase = { erased++ },
            )
        }
    }

    private val saved = AllTimeTrafficUiState(
        keeping = true,
        totals = TunnelBytes(5_000, 100),
        apps = persistentListOf(AppTrafficRow(null, immutableListOf("Browser"), TunnelBytes(5_000, 100), "a")),
    )

    @Test
    fun opensOnThisSessionAndAllTimeWorksWhileDisconnected() {
        allTime = saved
        open()
        compose.onNodeWithText("This session").assertIsSelected()
        compose.onNodeWithText("VPN disconnected").assertIsDisplayed()

        compose.onNodeWithText("All time").performClick()

        compose.onNodeWithText("All VPN sessions").assertIsDisplayed()
        compose.onNodeWithText("Browser").assertIsDisplayed()
        compose.onNodeWithText("VPN disconnected").assertDoesNotExist()
    }

    @Test
    fun switchedOffWithNothingSavedOffersToTurnOn() {
        open()
        compose.onNodeWithText("All time").performClick()

        compose.onNodeWithText("Turn on").performClick()

        assertEquals(1, turnedOn)
        compose.onNodeWithText("Erase all-time totals").assertDoesNotExist()
    }

    @Test
    fun switchedOffKeepsShowingWhatIsSaved() {
        allTime = saved.copy(keeping = false)
        open()
        compose.onNodeWithText("All time").performClick()

        compose.onNodeWithText("Not counting. These totals were saved earlier.").assertIsDisplayed()
        compose.onNodeWithText("Browser").assertIsDisplayed()
    }

    @Test
    fun erasingAsksFirst() {
        allTime = saved
        open()
        compose.onNodeWithText("All time").performClick()

        compose.onNodeWithText("Erase all-time totals").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, erased)

        compose.onNodeWithText("Erase all-time totals").performClick()
        compose.onNodeWithText("Erase").performClick()
        assertEquals(1, erased)
    }

    @Test
    fun theEraseQuestionStaysWhileTrafficGoesOn() {
        allTime = saved
        open()
        compose.onNodeWithText("All time").performClick()
        compose.onNodeWithText("Erase all-time totals").performClick()

        // enough new apps to push the button off the screen
        val more = (1..30).map { AppTrafficRow(null, immutableListOf("App $it"), TunnelBytes(10_000L + it, 0), "app$it") }
        allTime = saved.copy(apps = (saved.apps + more).toPersistentList())

        compose.onNodeWithText("Erase all-time totals?").assertIsDisplayed()
    }
}
