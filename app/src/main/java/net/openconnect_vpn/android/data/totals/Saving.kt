package net.openconnect_vpn.android.data.totals

import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import timber.log.Timber

/** The shared preferences holding the switches for the all-time totals. */
internal object TotalsPrefs {
    const val NAME = "totals"
    const val TRAFFIC = "traffic"
    const val TRACKERS = "trackers"
}

/** A setting that is on or off, and off until it is set. */
internal interface StoredSwitch {
    var on: Boolean
}

internal fun SharedPreferences.storedSwitch(key: String): StoredSwitch = object : StoredSwitch {
    override var on: Boolean
        get() = getBoolean(key, false)
        set(value) = edit { putBoolean(key, value) }
}

/** Replaces the file as a whole, so that a reader never sees half of it. False if it could not be saved. */
internal fun File.replaceText(text: String): Boolean = try {
    val temporary = File(parentFile, "$name.tmp")
    temporary.writeText(text)
    temporary.renameTo(this).also { if (!it) Timber.tag(TAG).w("Cannot save %s", name) }
} catch (e: IOException) {
    Timber.tag(TAG).w(e, "Cannot save %s", name)
    false
}

private const val TAG = "Totals"
