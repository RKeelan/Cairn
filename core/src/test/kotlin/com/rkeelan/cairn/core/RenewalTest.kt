package com.rkeelan.cairn.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RenewalTest {
    private var expired = true
    private var renewals = 0

    private val renewal = Renewal(due = { expired }) {
        renewals++
        // A renewal takes a round trip, during which other calls arrive.
        delay(200)
        expired = false
    }

    @Test
    fun callsMadeTogetherWithAnExpiredSessionRenewItOnce() = runTest {
        (1..5).map { async { renewal.beforeCall() } }.awaitAll()

        assertEquals(1, renewals)
    }

    @Test
    fun aSessionThatIsNotDueIsLeftAlone() = runTest {
        expired = false

        renewal.beforeCall()

        assertEquals(0, renewals)
    }

    @Test
    fun aSessionIsRenewedAgainEachTimeItIsDue() = runTest {
        renewal.beforeCall()
        expired = true
        renewal.beforeCall()

        assertEquals(2, renewals)
    }

    @Test
    fun aFailedRenewalLeavesTheNextCallToTryAgain() = runTest {
        var fail = true
        val flaky = Renewal(due = { expired }) {
            renewals++
            if (fail) error("No connection")
            expired = false
        }

        runCatching { flaky.beforeCall() }
        fail = false
        flaky.beforeCall()

        assertEquals(2, renewals)
    }
}
