package com.rkeelan.cairn.core

/**
 * Notices when the account goes from signed in to signed out without the user signing out, and tells [onDropped] the last sign-in error before
 * it, which is the likeliest reason.
 */
class SessionWatch(private val onDropped: (reason: String) -> Unit) {
    @Volatile private var lastError: String? = null

    @Volatile private var signingOut = false

    /** An error from signing in or renewing the session. */
    fun error(message: String) {
        lastError = message
    }

    /** The user is signing out, so the next change to signed out is no loss. */
    fun signingOut() {
        signingOut = true
    }

    fun changed(previous: Account, next: Account) {
        when {
            next is Account.SignedIn && previous !is Account.SignedIn -> {
                signingOut = false
                lastError = null
            }

            previous is Account.SignedIn && next == Account.SignedOut && !signingOut -> onDropped(lastError ?: NO_ERROR)
        }
    }

    internal companion object {
        const val NO_ERROR = "No error was logged"
    }
}
