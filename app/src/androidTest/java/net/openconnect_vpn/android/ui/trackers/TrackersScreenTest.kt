package net.openconnect_vpn.android.ui.trackers

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import kotlinx.collections.immutable.persistentListOf
import net.openconnect_vpn.android.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TrackersScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()

    private val actions = object : TrackersActions {
        override fun back() = Unit
        override fun setDuckDuckGo(on: Boolean) { calls += "duckduckgo $on" }
        override fun setHagezi(on: Boolean) { calls += "hagezi $on" }
        override fun allow(domain: String) = Unit
        override fun block(domain: String) = Unit
        override fun forget(domain: String) = Unit
        override fun keepTotals() { calls += "keep" }
        override fun eraseTotals() { calls += "erase" }
        override fun updateList() = Unit
    }

    private val state = TrackersUiState(
        duckDuckGo = true,
        total = 2,
        apps = persistentListOf(AppBlocks("a", "Session app", 2)),
        allTime = AllTimeBlocksUiState(keeping = true, total = 41, apps = persistentListOf(AppBlocks("b", "Old app", 41))),
    )

    private fun open(shown: TrackersUiState) = compose.setContent { AppTheme { TrackersScreen(shown, actions) } }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
    }

    @Test
    fun opensOnThisSessionAndShowsAllTimeWhenAsked() {
        open(state)
        compose.onNodeWithText("This session").assertIsSelected()
        scrollTo("Session app")
        compose.onNodeWithText("Old app").assertDoesNotExist()

        scrollTo("All time")
        compose.onNodeWithText("All time").performClick()

        scrollTo("Old app")
        compose.onNodeWithText("Old app").assertIsDisplayed()
        compose.onNodeWithText("Session app").assertDoesNotExist()
    }

    @Test
    fun switchedOffWithNothingSavedOffersToTurnOn() {
        open(state.copy(allTime = AllTimeBlocksUiState()))
        compose.onNodeWithText("All time").performClick()
        scrollTo("Turn on")
        compose.onNodeWithText("Turn on").performClick()

        assertEquals(listOf("keep"), calls)
    }

    @Test
    fun erasingAsksFirst() {
        open(state)
        compose.onNodeWithText("All time").performClick()
        scrollTo("Erase all-time totals")
        compose.onNodeWithText("Erase all-time totals").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), calls)

        compose.onNodeWithText("Erase all-time totals").performClick()
        compose.onNodeWithText("Erase").performClick()
        assertEquals(listOf("erase"), calls)
    }

    @Test
    fun eachListHasItsOwnSwitch() {
        open(state)
        compose.onNodeWithText("HaGeZi Multi Light").performClick()
        compose.onNodeWithText("DuckDuckGo app trackers").performClick()

        assertEquals(listOf("hagezi true", "duckduckgo false"), calls)
    }
}
