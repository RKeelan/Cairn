package com.rkeelan.cairn.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Renews a sign-in session one call at a time. Each call to the server first calls [beforeCall], which renews the session when it is [due], and a
 * call that finds a renewal under way waits for it rather than starting another.
 *
 * Supabase replaces the refresh token at each renewal, and revokes the whole session when a replaced token is used again after its replacement
 * has been. Calls that each renew the session at once can do that, so the session must be renewed by one call at a time.
 */
class Renewal(private val due: () -> Boolean, private val renew: suspend () -> Unit) {
    private val lock = Mutex()

    suspend fun beforeCall() {
        if (!due()) return
        lock.withLock { if (due()) renew() }
    }
}
