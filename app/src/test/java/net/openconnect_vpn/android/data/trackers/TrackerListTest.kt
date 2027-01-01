package net.openconnect_vpn.android.data.trackers

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun testList() = TrackerList.parse(
    """
    {"version": 5, "trackers": {
        "tracker.com": {"owner": {"name": "Tracker Inc."}, "default": "block"},
        "maps.tracker.com": {"owner": {"name": "Tracker Inc."}, "default": "ignore"}
    }, "packageNames": {"com.tracker.app": "Tracker Inc."}}
    """,
    """{"rules": [{"rule": "cdn.tracker.com", "packageNames": ["com.example.shop"]}]}""",
    """{"unprotectedApps": [{"packageName": "com.example.browser", "reason": "App loads websites"}]}""",
)

class TrackerListTest {
    private fun asset(name: String) = File("src/main/assets/trackers/$name").readText()

    @Test
    fun theBundledListCanBeRead() {
        val list = TrackerList.parse(
            asset("android-tds.json"),
            asset("app_tracker_exception_rules.json"),
            asset("app_tracker_app_exclusion_list.json"),
        )

        assertEquals(272, list.domainCount)
        assertTrue(list.isTracker("a.applovin.com"))
        assertTrue(list.isTracker("x.a.applovin.com"))
        assertFalse(list.isTracker("accounts.google.com"))
        assertTrue(list.allows("ad.doubleclick.net", listOf("com.subway.subway")))
        assertFalse(list.allows("ad.doubleclick.net", listOf("com.example.game")))
    }

    @Test
    fun domainsAreReadOutOfAddresses() {
        assertEquals("ads.example.com", normalizeDomain(" https://Ads.Example.com/path "))
        assertEquals("example.com", normalizeDomain("*.example.com"))
        assertEquals(null, normalizeDomain("com"))
        assertEquals(null, normalizeDomain("not a domain.com"))
    }

    @Test
    fun theBundledHageziListCanBeRead() {
        val list = TrackerList.parseDomains(
            asset("hagezi-light.txt"),
            asset("app_tracker_exception_rules.json"),
            asset("app_tracker_app_exclusion_list.json"),
        )

        assertEquals(102_131, list.domainCount)
        // 31 Dec 2026 23:01 UTC
        assertEquals(1_798_758_060_000, list.version)
        assertTrue(list.isTracker("x.ad.001zb.com"))
        assertFalse(list.isTracker("github.com"))
        assertFalse(list.isTracker("raw.githubusercontent.com"))
    }

    @Test(expected = IOException::class)
    fun aCutShortDomainListIsRefused() {
        TrackerList.parseDomains("# Number of entries: 2\na.com\n", """{"rules": []}""", """{"unprotectedApps": []}""")
    }

    @Test(expected = IOException::class)
    fun anErrorPageIsNotADomainList() {
        TrackerList.parseDomains("<html>Not found</html>", """{"rules": []}""", """{"unprotectedApps": []}""")
    }

    @Test
    fun aNameListedTwiceDoesNotMakeTheListLookCutShort() {
        val list = TrackerList.parseDomains(
            "# Number of entries: 2\na.com\na.com\n", """{"rules": []}""", """{"unprotectedApps": []}""",
        )

        assertEquals(1, list.domainCount)
    }

    @Test(expected = IOException::class)
    fun aListThatDoesNotSayHowLongItIsCannotBeChecked() {
        TrackerList.parseDomains("a.com\n", """{"rules": []}""", """{"unprotectedApps": []}""")
    }
}
