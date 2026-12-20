package com.rkeelan.cairn.core

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The account's list catalogue, active list and local copies. Null identifies the draft before the first sync. */
data class CachedLists(
    val email: String? = null,
    val activeId: String? = null,
    val lists: List<RemoteList> = emptyList(),
    val copies: Map<String?, ShoppingList> = emptyMap(),
    val legacyId: String? = null,
) {
    val active: ShoppingList get() = copyOf(activeId)
    val members: List<String> get() = lists.firstOrNull { it.id == activeId }?.members.orEmpty()

    fun copyOf(id: String?): ShoppingList = copies[id] ?: ShoppingList()
}

/** Where a device keeps its catalogue and copies between runs. */
interface ListStore {
    suspend fun load(): CachedLists

    /** Saves the catalogue and selection atomically with the changed rows. Copies absent from [cache] are removed. */
    suspend fun save(cache: CachedLists, changed: Map<String?, Collection<Item>>)
}

/** Why the device's copy and the server's list may differ. */
enum class Problem { OFFLINE, NOT_INVITED, SIGNED_OUT, FAILED }

/** The device's copies of the shopping lists and their exchanges with the server. */
class ListRepository(
    private val store: ListStore,
    private val server: Server,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onFailure: (ServerException) -> Unit = {},
) {
    private val guard = Mutex()
    private val exchanging = Mutex()
    private val saved = MutableStateFlow<CachedLists?>(null)
    private val sharedWith = MutableStateFlow<List<String>>(emptyList())
    private val trouble = MutableStateFlow<Problem?>(null)

    val cache: Flow<CachedLists> = flow {
        guard.withLock { loaded() }
        emitAll(saved.filterNotNull())
    }
    val list: Flow<ShoppingList> = cache.map { it.active }.distinctUntilChanged()
    val listId: Flow<String?> = cache.map { it.activeId }.distinctUntilChanged()
    val members: StateFlow<List<String>> = sharedWith.asStateFlow()
    val problem: StateFlow<Problem?> = trouble.asStateFlow()

    /** Applies a change to the list the user saw, even if another list is now selected. */
    suspend fun editList(id: String?, change: ShoppingList.(now: Long) -> ShoppingList) {
        withContext(NonCancellable) {
            guard.withLock {
                val current = forAccount()
                if (id == current.activeId || current.lists.any { it.id == id }) {
                    write(current, id, current.copyOf(id).change(clock()))
                }
            }
        }
    }

    suspend fun edit(change: ShoppingList.(now: Long) -> ShoppingList) = withContext(NonCancellable) {
        guard.withLock {
            val current = forAccount()
            write(current, current.activeId, current.active.change(clock()))
        }
    }

    private suspend fun checkAccount(email: String) {
        if (signedInEmail() != email) throw ServerException.SignedOut()
    }

    /** Selects a list from the local catalogue, including while offline. */
    suspend fun select(id: String) {
        withContext(NonCancellable) {
            guard.withLock {
                val current = forAccount()
                if (current.activeId != id && current.lists.any { it.id == id }) {
                    val next = current.copy(activeId = id)
                    store.save(next, emptyMap())
                    publish(next)
                }
            }
        }
    }

    /** Creates and selects a named list. The id lets a client retry a create whose answer was lost. */
    suspend fun create(id: String, name: String) = exchanging.withLock {
        val email = signedInEmail()
        val list = server.createList(id, name)
        withContext(NonCancellable) {
            guard.withLock {
                val current = forAccount()
                checkAccount(email)
                val lists = current.lists.filterNot { it.id == id } + list
                save(current.copy(activeId = id, lists = lists))
                trouble.value = null
            }
        }
    }

    /**
     * Exchanges the active copy and any pending changes on other lists. With [findList], also refreshes the catalogue and all its copies.
     */
    suspend fun sync(findList: Boolean = false): Boolean = exchanging.withLock {
        try {
            val email = signedInEmail()
            val current = guard.withLock { forAccount() }
            val discover = findList || current.activeId == null || current.lists.isEmpty()
            var known = if (discover) refresh(email) else current
            try {
                exchange(known, email, all = findList)
            } catch (_: ServerException.NotAMember) {
                known = refresh(email)
                exchange(known, email, all = true)
            }
            trouble.value = null
            true
        } catch (e: ServerException) {
            onFailure(e)
            trouble.value = when (e) {
                is ServerException.Unreachable -> Problem.OFFLINE
                is ServerException.NotInvited -> Problem.NOT_INVITED
                is ServerException.SignedOut -> Problem.SIGNED_OUT
                else -> Problem.FAILED
            }
            false
        }
    }

    suspend fun addMember(email: String, id: String? = null) {
        server.addMember(id ?: knownListId(), email)
        sync()
    }

    suspend fun removeMember(email: String, id: String? = null) {
        server.removeMember(id ?: knownListId(), email)
        sync(findList = true)
    }

    /** Makes a last attempt to send pending edits, then forgets the signed-out account's copies. */
    suspend fun signOut() {
        sync()
        exchanging.withLock {
            try {
                server.signOut()
            } catch (_: ServerException) {
                // The session is gone from this device all the same.
            }
            withContext(NonCancellable) {
                guard.withLock {
                    save(CachedLists())
                    trouble.value = null
                }
            }
        }
    }

    private suspend fun signedInEmail(): String =
        (server.account.first { it != Account.Unknown } as? Account.SignedIn)?.email ?: throw ServerException.SignedOut()

    private suspend fun knownListId(): String = guard.withLock { forAccount().activeId } ?: throw ServerException.NotAMember()

    private suspend fun refresh(email: String): CachedLists {
        val lists = try {
            server.lists()
        } catch (e: ServerException.NotInvited) {
            withContext(NonCancellable) {
                guard.withLock {
                    val current = forAccount()
                    if (current.email == email && current.activeId != null) save(CachedLists(email))
                }
            }
            throw e
        }
        return withContext(NonCancellable) {
            guard.withLock {
                val current = forAccount()
                checkAccount(email)
                val activeId = current.activeId?.takeIf { id -> lists.any { it.id == id } } ?: lists.first().id
                val copies = current.copies.filterKeys { id -> lists.any { it.id == id } }
                val draft = current.copies[null]
                val next = current.copy(activeId = activeId, lists = lists, copies = copies)
                if (draft == null) {
                    if (next != current) save(next)
                    next
                } else {
                    next.copy(copies = copies + (activeId to draft)).also { save(it, mapOf(activeId to draft.items)) }
                }
            }
        }
    }

    private suspend fun exchange(cache: CachedLists, email: String, all: Boolean) {
        val ids = listOfNotNull(cache.activeId) + cache.lists.map { it.id }.filter { id ->
            id != cache.activeId && (all || cache.copyOf(id).unsent.isNotEmpty())
        }
        for (id in ids) {
            checkAccount(email)
            val before = guard.withLock { loaded().copyOf(id) }
            val sent = before.outgoing()
            val reply = server.sync(id, before.revision, sent)
            withContext(NonCancellable) {
                guard.withLock {
                    val current = forAccount()
                    checkAccount(email)
                    val list = current.copyOf(id)
                    val latest = current.copy(lists = current.lists.map { if (it.id == id) it.copy(members = reply.members) else it })
                    write(latest, id, list.synced(sent, reply.items, reply.revision))
                }
            }
        }
    }

    // The following methods run with the guard held.
    private suspend fun loaded(): CachedLists = saved.value ?: store.load().also(::publish)

    private suspend fun forAccount(): CachedLists {
        val current = loaded()
        val email = (server.account.value as? Account.SignedIn)?.email ?: return current
        if (current.email == email) return current
        val next = if (current.email == null) current.copy(email = email) else CachedLists(email)
        save(next)
        return next
    }

    private suspend fun write(current: CachedLists, id: String?, after: ShoppingList) {
        val before = current.copyOf(id)
        val next = if (after == before) current else current.copy(copies = current.copies + (id to after))
        if (next != saved.value) save(next, if (after == before) emptyMap() else mapOf(id to after.changedSince(before)))
    }

    private suspend fun save(cache: CachedLists, changed: Map<String?, Collection<Item>> = emptyMap()) {
        publish(cache)
        store.save(cache, changed)
    }

    private fun publish(cache: CachedLists) {
        saved.value = cache
        sharedWith.value = cache.members
    }
}
