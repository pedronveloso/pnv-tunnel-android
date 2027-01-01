package net.openconnect_vpn.android.data

/** The keys under which a profile's preferences remember signing in. [ProfileServers] scopes them by server. */
object SignInKeys {
    const val FORM_PREFIX = "FORMDATA-"
    const val CERTIFICATE_PREFIX = "ACCEPTED-CERT-"

    /** Comes before the other keys for a server other than the first one signed in to. */
    const val ENDPOINT_PREFIX = "ENDPOINT-"
    const val AUTH_GROUP = "authgroup"

    /** The key that holds the password of the server's password form. */
    const val PASSWORD_FIELD = "password_field"

    /** The prefix of that form's keys. */
    const val PASSWORD_FORM = "password_field_save"

    /** Follows a form's prefix: whether to save its password. */
    const val SAVE_PASSWORD = "savePass"
}
