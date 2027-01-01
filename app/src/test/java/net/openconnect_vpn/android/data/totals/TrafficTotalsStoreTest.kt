package net.openconnect_vpn.android.data.totals

import java.io.File
import java.nio.ByteBuffer
import net.openconnect_vpn.android.data.TunnelBytes
import net.openconnect_vpn.android.data.TunnelTrafficSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrafficTotalsStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Switch(override var on: Boolean = false) : StoredSwitch

    private val switch = Switch()
    private val lookups = ArrayDeque<Runnable>()
    private val saves = ArrayDeque<Runnable>()
    private var uid = 10100
    private var names = mapOf(10100 to "com.example.browser")
    private val file by lazy { File(folder.root, "traffic.tsv") }
    private val store by lazy { newStore() }

    private fun newStore() = TrafficTotalsStore(file, switch, { names[it] ?: TrafficTotals.UNKNOWN_APPS }, saves::addLast, { 1_000 })

    private fun session() = TunnelTrafficSession({ lookups.addLast(it) }, { uid }, { 0 })

    private fun TunnelTrafficSession.packet(bytes: Int, outgoing: Boolean = false, port: Int = 5000) {
        val record = ByteBuffer.allocate(44).apply {
            putInt(bytes)
            put(4)
            put(6)
            put(if (outgoing) 1 else 0)
            put(0)
            putShort(port.toShort())
            putShort(443)
            putLong(0x0a00000200000000L)
            putLong(0)
            putLong(0x0a00000300000000L)
            putLong(0)
            flip()
        }
        accept(record, 1)
    }

    private fun resolve() {
        while (lookups.isNotEmpty()) lookups.removeFirst().run()
    }

    private fun save() {
        while (saves.isNotEmpty()) saves.removeFirst().run()
    }

    @Test
    fun nothingIsCountedOrWrittenWhileOff() {
        val session = session()
        val recorder = store.record(session)
        session.packet(100)
        resolve()
        assertTrue(saves.isEmpty())
        recorder.finish()

        assertTrue(store.totals.value.isEmpty)
        assertFalse(file.exists())
    }

    @Test
    fun oneSaveIsScheduledForABurstAndTotalsSurviveARestart() {
        switch.on = true
        val session = session()
        store.record(session)
        session.packet(100)
        session.packet(40, outgoing = true)
        resolve()
        assertEquals(1, saves.size)
        save()

        assertEquals(mapOf("com.example.browser" to TunnelBytes(100, 40)), store.totals.value.apps)
        assertEquals(1_000, store.totals.value.since)
        assertEquals(store.totals.value, newStore().totals.value)
    }

    @Test
    fun connectionsAddUp() {
        switch.on = true
        repeat(2) {
            val session = session()
            val recorder = store.record(session)
            session.packet(100)
            resolve()
            recorder.finish()
            session.close()
        }

        assertEquals(TunnelBytes(200, 0), store.totals.value.total)
    }

    @Test
    fun bytesAwaitingTheirAppAreCountedOnce() {
        switch.on = true
        val session = session()
        store.record(session)
        session.packet(100)
        // the owner is not known yet
        save()
        assertTrue(store.totals.value.isEmpty)
        resolve()
        session.packet(1)
        save()

        assertEquals(TunnelBytes(101, 0), store.totals.value.total)
        assertEquals(TunnelBytes(), store.totals.value.unattributed)
    }

    @Test
    fun theLastFiguresIncludeBytesStillWithoutAnApp() {
        switch.on = true
        val session = session()
        val recorder = store.record(session)
        session.packet(100)
        recorder.finish()

        assertEquals(TunnelBytes(100, 0), store.totals.value.unattributed)
    }

    @Test
    fun switchingOnCountsOnlyWhatFollowsAndOffKeepsIt() {
        val session = session()
        val recorder = store.record(session)
        session.packet(100)
        resolve()
        store.setKeeping(true)
        session.packet(10)
        save()
        assertEquals(TunnelBytes(10, 0), store.totals.value.total)

        session.packet(5)
        store.setKeeping(false)
        session.packet(1_000)
        recorder.finish()

        assertEquals(TunnelBytes(15, 0), store.totals.value.total)
        assertEquals(TunnelBytes(15, 0), newStore().totals.value.total)
    }

    @Test
    fun erasingMidConnectionStartsFromZero() {
        switch.on = true
        val session = session()
        val recorder = store.record(session)
        session.packet(100)
        resolve()
        store.erase()
        assertTrue(store.totals.value.isEmpty)
        assertFalse(file.exists())

        session.packet(7)
        recorder.finish()
        assertEquals(TunnelBytes(7, 0), store.totals.value.total)
    }

    @Test
    fun anUninstalledAppKeepsTheNameItHadWhenFirstSeen() {
        switch.on = true
        val session = session()
        store.record(session)
        session.packet(100)
        resolve()
        save()
        names = emptyMap()
        session.packet(100)
        save()

        assertEquals(mapOf("com.example.browser" to TunnelBytes(200, 0)), store.totals.value.apps)
    }

    @Test
    fun aDamagedFileGivesWhatCanBeRead() {
        file.writeText("nonsense\nS\tx\nA\tapp\t-1\t2\nA\tok\t3\t4\n")

        assertEquals(mapOf("ok" to TunnelBytes(3, 4)), store.totals.value.apps)
    }

    @Test
    fun aSaveStillWaitingWhenTheConnectionEndsAddsNothing() {
        switch.on = true
        val session = session()
        val recorder = store.record(session)
        session.packet(100)
        recorder.finish()
        // the owner is named, and the save comes round, before the session is closed
        resolve()
        save()

        assertEquals(TunnelBytes(100, 0), store.totals.value.total)
    }
}
