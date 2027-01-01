package net.openconnect_vpn.android.data.trackers

import java.io.File
import net.openconnect_vpn.android.data.totals.StoredSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrackerCountersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Switch(override var on: Boolean = false) : StoredSwitch

    private val switch = Switch()
    private val saves = ArrayDeque<Runnable>()
    private val file by lazy { File(folder.root, "totals.tsv") }
    private val legacy by lazy { File(folder.root, "counts.tsv") }

    private fun counters() = TrackerCounters(file, legacy, switch, saves::addLast) { 1_000 }

    private fun lookup(domain: String = "tracker.com", time: Long = 0) = BlockedLookup(time, "app", domain)

    @Test
    fun whileOffOnlyTheSessionIsCountedAndNothingIsWritten() {
        val counters = counters()
        counters.newSession().record(lookup())

        assertEquals(1, counters.session.value.total)
        assertEquals(TrackerCounts(), counters.allTime.value)
        assertTrue(saves.isEmpty())
        counters.flush()
        assertFalse(file.exists())
    }

    @Test
    fun totalsAddUpAcrossConnectionsAndARestartAndRepeatsCountOnce() {
        switch.on = true
        val counters = counters()
        val first = counters.newSession()
        first.record(lookup())
        first.record(lookup(time = 5))
        assertEquals(1, saves.size)
        counters.newSession().record(lookup())

        assertEquals(1, counters.session.value.total)
        assertEquals(2, counters.allTime.value.total)
        assertEquals(mapOf("app" to 2L), counters.allTime.value.byApp)
        assertEquals(1_000, counters.allTime.value.since)
        counters.flush()
        assertEquals(counters.allTime.value, counters().allTime.value)
    }

    @Test
    fun anAttemptThatNeverConnectsLeavesTheLastCounts() {
        val counters = counters()
        counters.newSession().record(lookup())
        val next = counters.newSession()
        assertEquals(1, counters.session.value.total)

        next.start()
        assertEquals(0, counters.session.value.total)
    }

    @Test
    fun anOlderConnectionDoesNotShowInTheNewOne() {
        switch.on = true
        val counters = counters()
        val old = counters.newSession().apply { start() }
        counters.newSession().start()
        old.record(lookup())

        assertEquals(0, counters.session.value.total)
        assertEquals(1, counters.allTime.value.total)
    }

    @Test
    fun erasingLeavesTheSession() {
        switch.on = true
        val counters = counters()
        counters.newSession().record(lookup())
        counters.erase()
        counters.flush()

        assertEquals(TrackerCounts(), counters.allTime.value)
        assertFalse(file.exists())
        assertEquals(1, counters.session.value.total)
    }

    @Test
    fun switchingOffSavesWhatWasCounted() {
        switch.on = true
        val counters = counters()
        val session = counters.newSession()
        session.record(lookup())
        counters.setKeeping(false)
        session.record(lookup("other.com"))

        assertEquals(1, counters().allTime.value.total)
    }

    @Test
    fun countsOfAnEarlierVersionBecomeTotalsOnce() {
        legacy.writeText("T\t3\nA\tapp\t3\nR\t9\tapp\ttracker.com\n")
        val counters = counters()

        assertTrue(counters.keeping.value)
        assertEquals(TrackerCounts(3, mapOf("app" to 3L)), counters.allTime.value)
        assertFalse(legacy.exists())

        counters.setKeeping(false)
        assertFalse(counters().keeping.value)
        assertEquals(3, counters().allTime.value.total)
    }

    @Test
    fun anEmptyOldFileLeavesTheSwitchOff() {
        legacy.writeText("T\t0\n")

        assertFalse(counters().keeping.value)
        assertFalse(legacy.exists())
        assertFalse(file.exists())
    }
}
