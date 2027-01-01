package net.openconnect_vpn.android.data

/** The keys of the app's own preferences, the default ones, which are not tied to a profile. */
object AppSettings {
    const val PAUSE_ON_SCREEN_OFF = "screenoff"
    const val RECONNECT_ON_NETWORK_CHANGE = "netchangereconnect"
    const val VERBOSE_LOG = "trace_log"

    /** The profile of the latest connection. */
    const val LAST_PROFILE = "service_mUUID"

    /** The profile that is connected, until it is disconnected. */
    const val BOOT_PROFILE = "onBootProfile"
}
