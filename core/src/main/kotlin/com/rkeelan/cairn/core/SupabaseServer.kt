package com.rkeelan.cairn.core

import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.logging.LogLevel
import io.github.jan.supabase.logging.SupabaseLoggingProcessor
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * The Supabase project that holds the lists, at [url], reached with its publishable [key].
 *
 * The project's database does the work: `supabase/migrations` defines the tables and the functions called here. A session is kept on the device
 * and refreshed as needed, unless [rememberSession] is false, as it is in tests. [onSessionDropped] hears of each time the session is lost without the
 * user signing out, with the likeliest reason.
 */
class SupabaseServer(url: String, key: String, rememberSession: Boolean = true, onSessionDropped: (reason: String) -> Unit = {}) : Server {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val watch = SessionWatch(onSessionDropped)

    // Internal so that the integration tests can expire the session.
    internal val client = createSupabaseClient(url, key) {
        // The client clears the session itself when a renewal it starts is refused, and logs why only as an error.
        val platform = defaultLoggingFactory
        defaultLoggingFactory = { level -> WatchingErrors(platform(level), watch) }
        install(Auth) {
            // A sync in the background needs the session as much as one on screen does.
            enableLifecycleCallbacks = false
            if (!rememberSession) sessionManager = MemorySessionManager()
        }
        install(Postgrest)
        install(Realtime)
    }

    override val account: StateFlow<Account> = client.auth.sessionStatus
        .runningFold(Account.Unknown as Account) { previous, status ->
            val next = when (status) {
                SessionStatus.Initializing -> Account.Unknown

                is SessionStatus.NotAuthenticated -> Account.SignedOut

                is SessionStatus.Authenticated -> status.session.user?.email?.let { Account.SignedIn(it.lowercase()) } ?: Account.SignedOut

                // A session that could not be renewed, as when there is no connection, is still a session. The client reports no user for it, so
                // the account is the one it was, or the one in the session the device keeps.
                is SessionStatus.RefreshFailure -> previous as? Account.SignedIn ?: storedAccount()
            }
            next.also { watch.changed(previous, it) }
        }
        .stateIn(scope, SharingStarted.Eagerly, Account.Unknown)

    private suspend fun storedAccount(): Account = try {
        client.auth.sessionManager.loadSession().user?.email?.let { Account.SignedIn(it.lowercase()) } ?: Account.Unknown
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Account.Unknown
    }

    // The client renews the session on a timer, which stops while the phone sleeps, and each call that finds the session expired renews it too, all
    // at once. Renewing it here first, one call at a time, leaves the client's calls a session that has not expired.
    private val renewal = Renewal(
        due = { client.auth.currentSessionOrNull()?.let { it.expiresAt - RENEW_BEFORE_EXPIRY <= Clock.System.now() } ?: false },
    ) {
        try {
            client.auth.refreshCurrentSession()
        } catch (e: RestException) {
            // Supabase refused the refresh token, as it does once it has revoked the session, so the session is over.
            if (e.statusCode in REFUSED) {
                watch.error("Renewal refused with ${e.statusCode}: ${e.message}")
                client.auth.clearSession()
            }
            throw e
        }
    }

    override suspend fun signInWithGoogle(idToken: String, nonce: String) {
        calling {
            client.auth.signInWith(IDToken) {
                this.idToken = idToken
                this.nonce = nonce
                provider = Google
            }
        }
    }

    /** Makes the account first if there is none. The apps sign in with a password only to a local stack, and with Google to a hosted project. */
    override suspend fun signInWithPassword(email: String, password: String) {
        calling {
            try {
                client.auth.signInWith(Email) {
                    this.email = email
                    this.password = password
                }
            } catch (_: AuthRestException) {
                client.auth.signUpWith(Email) {
                    this.email = email
                    this.password = password
                }
            }
        }
    }

    override suspend fun lists(): List<RemoteList> = calling { client.postgrest.rpc("my_lists").decodeList<RemoteList>() }

    override suspend fun createList(id: String, name: String): RemoteList = calling {
        val parameters = buildJsonObject {
            put("list_id", id)
            put("list_name", name)
        }
        client.postgrest.rpc("create_list", parameters).decodeList<RemoteList>().single()
    }

    override suspend fun sync(listId: String, since: Long, changes: List<Item>): SyncReply = calling {
        val parameters = buildJsonObject {
            put("list", listId)
            put("since", since)
            put("changes", wholeItems.encodeToJsonElement(changes))
        }
        client.postgrest.rpc("sync", parameters).decodeAs<SyncReply>()
    }

    override suspend fun addMember(listId: String, email: String) {
        calling {
            client.postgrest.rpc(
                "add_member",
                buildJsonObject {
                    put("list", listId)
                    put("member", email)
                },
            )
        }
    }

    override suspend fun removeMember(listId: String, email: String) {
        calling {
            client.postgrest.rpc(
                "remove_member",
                buildJsonObject {
                    put("list", listId)
                    put("member", email)
                },
            )
        }
    }

    /**
     * Emits when Realtime reports that the list's revision has changed, and when the subscription comes back after a break, since changes made
     * during the break went unreported.
     */
    override fun changes(listId: String): Flow<Unit> = flow {
        val channel = client.channel("list-$listId")
        val revisions = channel.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
            table = "lists"
            filter("id", FilterOperator.EQ, listId)
        }
        val resubscriptions = channel.status.filter { it == RealtimeChannel.Status.SUBSCRIBED }.drop(1)
        try {
            renewal.beforeCall()
            channel.subscribe()
            emitAll(merge(revisions.map { }, resubscriptions.map { }))
        } finally {
            withContext(NonCancellable) { client.realtime.removeChannel(channel) }
        }
    }.retry { cause ->
        // Realtime could not be reached. Whatever is missed meanwhile, the next sync brings.
        (cause is IOException || cause is RestException).also { if (it) delay(RETRY_AFTER) }
    }

    override suspend fun signOut() {
        watch.signingOut()
        calling { client.auth.signOut() }
    }

    private suspend fun <T> calling(call: suspend () -> T): T = try {
        renewal.beforeCall()
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: PostgrestRestException) {
        throw when {
            e.code == NOT_INVITED -> ServerException.NotInvited()
            e.code == NOT_A_MEMBER -> ServerException.NotAMember()
            e.code == NOT_AN_EMAIL -> ServerException.NotAnEmail()
            e.statusCode == UNAUTHORIZED -> ServerException.SignedOut(e)
            else -> ServerException.Failed(e)
        }
    } catch (e: AuthRestException) {
        throw ServerException.Refused(e)
    } catch (e: RestException) {
        throw if (e.statusCode == UNAUTHORIZED) ServerException.SignedOut(e) else ServerException.Failed(e)
    } catch (e: IOException) {
        throw ServerException.Unreachable(e)
    }

    private companion object {
        // The SQLSTATEs the functions in supabase/migrations raise.
        const val NOT_INVITED = "CA001"
        const val NOT_A_MEMBER = "CA002"
        const val NOT_AN_EMAIL = "CA003"

        const val UNAUTHORIZED = 401

        // What Supabase answers a refresh token it has revoked or does not know.
        val REFUSED = setOf(400, UNAUTHORIZED)

        // Long enough that a call's session does not expire on its way to the server.
        val RENEW_BEFORE_EXPIRY = 30.seconds

        // Writes every field of an item, a missing quantity or unit included, which Json leaves out by default.
        val wholeItems = Json { encodeDefaults = true }

        val RETRY_AFTER = 10.seconds
    }
}

/** Passes the client's logs to [platform], and the sign-in errors among them to [watch] too. */
private class WatchingErrors(private val platform: SupabaseLoggingProcessor, private val watch: SessionWatch) : SupabaseLoggingProcessor {
    override fun isEnabled(level: LogLevel) = level == LogLevel.ERROR || platform.isEnabled(level)

    override fun processLog(level: LogLevel, tag: String, throwable: Throwable?, message: String) {
        if (level == LogLevel.ERROR && tag.startsWith(Auth.LOGGING_TAG)) watch.error(listOfNotNull(message, throwable?.message).joinToString(": "))
        if (platform.isEnabled(level)) platform.processLog(level, tag, throwable, message)
    }
}
