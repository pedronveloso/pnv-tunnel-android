package net.openconnect_vpn.android.data

import org.infradead.libopenconnect.LibOpenConnect
import org.infradead.libopenconnect.LibOpenConnect.AuthForm
import org.infradead.libopenconnect.LibOpenConnect.FormOpt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoStepLoginTest {
    private fun opt(type: Int, name: String, flags: Long = 0) = FormOpt().also {
        it.type = type
        it.name = name
        it.flags = flags
    }

    private fun form(vararg opts: FormOpt, error: String? = null) = AuthForm().also {
        it.opts = ArrayList(opts.toList())
        it.error = error
    }

    private val username = opt(LibOpenConnect.OC_FORM_OPT_TEXT, "username")
    private val password = opt(LibOpenConnect.OC_FORM_OPT_PASSWORD, "password")

    @Test
    fun usernameAloneIsAFirstStep() {
        assertTrue(TwoStepLogin.asksOnlyForUsername(form(username)))
        assertFalse(TwoStepLogin.asksOnlyForUsername(form(username, password)))
    }

    @Test
    fun passwordAloneMayBeAnswered() {
        assertTrue(TwoStepLogin.asksOnlyForPassword(form(password)))
    }

    @Test
    fun ignoredFieldsDoNotCount() {
        val ignored = opt(LibOpenConnect.OC_FORM_OPT_TEXT, "token", LibOpenConnect.OC_FORM_OPT_IGNORE.toLong())

        assertTrue(TwoStepLogin.asksOnlyForPassword(form(password, ignored)))
    }

    @Test
    fun aCodeOrChallengeGoesToTheUser() {
        val code = opt(LibOpenConnect.OC_FORM_OPT_PASSWORD, "secondary_password")

        assertFalse(TwoStepLogin.asksOnlyForPassword(form(code)))
        assertFalse(TwoStepLogin.asksOnlyForPassword(form(password, code)))
        assertFalse(TwoStepLogin.asksOnlyForPassword(form(opt(LibOpenConnect.OC_FORM_OPT_TEXT, "password"))))
    }

    @Test
    fun aComplaintGoesToTheUser() {
        assertFalse(TwoStepLogin.asksOnlyForPassword(form(password, error = "Login failed.")))
    }

    @Test
    fun findsThePasswordAnEarlierVersionSaved() {
        val prefs = mapOf(
            "${SignInKeys.FORM_PREFIX}aaa-u1" to "jane",
            "${SignInKeys.FORM_PREFIX}bbb-p1" to "secret",
            "${SignInKeys.FORM_PREFIX}bbb-${SignInKeys.SAVE_PASSWORD}" to "true",
            ProfileSettings.NAME to "Work",
        )

        assertEquals("${SignInKeys.FORM_PREFIX}bbb-p1", TwoStepLogin.savedPasswordKey(prefs))
    }

    @Test
    fun doesNotGuessBetweenTwoSavedForms() {
        val prefs = mapOf(
            "${SignInKeys.FORM_PREFIX}bbb-p1" to "secret",
            "${SignInKeys.FORM_PREFIX}bbb-${SignInKeys.SAVE_PASSWORD}" to "true",
            "${SignInKeys.FORM_PREFIX}ccc-p2" to "123456",
            "${SignInKeys.FORM_PREFIX}ccc-${SignInKeys.SAVE_PASSWORD}" to "true",
        )

        assertNull(TwoStepLogin.savedPasswordKey(prefs))
    }

    @Test
    fun heldPasswordIsUsedOnce() {
        val login = TwoStepLogin()
        login.hold("secret", true)
        assertEquals("secret", login.heldPassword)

        login.forget()

        assertNull(login.heldPassword)
    }
}
