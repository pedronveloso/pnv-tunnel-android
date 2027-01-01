package net.openconnect_vpn.android.ui.trackers

import net.openconnect_vpn.android.data.trackers.BlockedLookup
import net.openconnect_vpn.android.data.trackers.TrackerCounts
import net.openconnect_vpn.android.data.trackers.TrackerSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackersUiStateTest {
    @Test
    fun appsAreNamedAndTheMostBlockedComesFirst() {
        val state = trackersUiState(
            TrackerSettings(duckDuckGo = true, allowed = setOf("allowed.com")),
            TrackerCounts(
                total = 4,
                byApp = mapOf("" to 1L, "com.example.game" to 3L),
                recent = listOf(
                    BlockedLookup(2, "com.example.game", "tracker.com"),
                    BlockedLookup(1, "", "ads.allowed.com"),
                ),
            ),
            mapOf("com.example.game" to "Game"),
        )

        assertEquals(listOf("Game", null), state.apps.map { it.label })
        // a name allowed since it was blocked has nothing left to offer
        assertEquals(listOf("tracker.com"), state.recent.map { it.domain })
    }

    @Test
    fun allTimeCountsAreNamedAndSorted() {
        val state = trackersUiState(
            TrackerSettings(),
            TrackerCounts(),
            mapOf("b" to "B"),
            allTime = TrackerCounts(total = 3, byApp = mapOf("a" to 1L, "b" to 2L), since = 5),
            keeping = true,
        )

        assertEquals(0, state.total)
        assertEquals(listOf("B", "a"), state.allTime.apps.map { it.label })
        assertEquals(3, state.allTime.total)
        assertEquals(5, state.allTime.since)
    }
}
