package com.rkeelan.cairn.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionWatchTest {
    private val drops = mutableListOf<String>()
    private val watch = SessionWatch { drops += it }
    private val signedIn = Account.SignedIn("someone@example.com")

    @Test
    fun aSessionLostWhileSignedInIsReportedWithTheLastError() {
        watch.changed(Account.Unknown, signedIn)
        watch.error("Refresh token refused")

        watch.changed(signedIn, Account.SignedOut)

        assertEquals(listOf("Refresh token refused"), drops)
    }

    @Test
    fun aSessionLostWithNoErrorIsStillReported() {
        watch.changed(Account.Unknown, signedIn)

        watch.changed(signedIn, Account.SignedOut)

        assertEquals(listOf(SessionWatch.NO_ERROR), drops)
    }

    @Test
    fun signingOutIsNotReported() {
        watch.changed(Account.Unknown, signedIn)
        watch.signingOut()

        watch.changed(signedIn, Account.SignedOut)

        assertEquals(emptyList<String>(), drops)
    }

    @Test
    fun aDropAfterSigningOutAndInAgainIsReported() {
        watch.changed(Account.Unknown, signedIn)
        watch.signingOut()
        watch.changed(signedIn, Account.SignedOut)
        watch.changed(Account.SignedOut, signedIn)

        watch.changed(signedIn, Account.SignedOut)

        assertEquals(listOf(SessionWatch.NO_ERROR), drops)
    }

    @Test
    fun anErrorFromBeforeTheLastSignInIsNotGivenAsTheReason() {
        watch.error("Old error")
        watch.changed(Account.SignedOut, signedIn)

        watch.changed(signedIn, Account.SignedOut)

        assertEquals(listOf(SessionWatch.NO_ERROR), drops)
    }

    @Test
    fun startingSignedOutIsNotReported() {
        watch.changed(Account.Unknown, Account.SignedOut)

        assertEquals(emptyList<String>(), drops)
    }
}
