package com.rkeelan.cairn.phone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rkeelan.cairn.core.Account
import com.rkeelan.cairn.core.Amount
import com.rkeelan.cairn.core.Arrangement
import com.rkeelan.cairn.core.Item
import com.rkeelan.cairn.core.ListRepository
import com.rkeelan.cairn.core.Order
import com.rkeelan.cairn.core.Problem
import com.rkeelan.cairn.core.RemoteList
import com.rkeelan.cairn.core.Server
import com.rkeelan.cairn.core.ServerException
import com.rkeelan.cairn.core.Settings
import com.rkeelan.cairn.core.ShoppingList
import com.rkeelan.cairn.core.StoreFilter
import com.rkeelan.cairn.core.Sync
import com.rkeelan.cairn.core.arranged
import com.rkeelan.cairn.core.storeKey
import com.rkeelan.cairn.core.storeOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

/** What the app shows. */
sealed interface UiState {
    /** Nothing yet: the saved session and the saved list are still being read. */
    data object Starting : UiState

    data class SignedOut(val signingIn: Boolean) : UiState

    /** [email] is signed in but belongs to no list and may not start one. */
    data class NotInvited(val email: String) : UiState

    /**
     * The list, with [arrangement] laying its items out as [settings] say. [members] are the people it is shared with, and [problem] says why
     * the copy may be behind the server's, if it may be. [email] is empty for the moment after the app starts when the list is on screen and the
     * saved session is still being read. [addingAt] is the store that items added now go to, or null for none.
     */
    data class Ready(
        val email: String,
        val list: ShoppingList,
        val arrangement: Arrangement,
        val settings: Settings,
        val members: List<String>,
        val problem: Problem?,
        val addingAt: String? = null,
        val listId: String? = null,
        val lists: List<RemoteList> = emptyList(),
    ) : UiState
}

/** Something that went wrong, for a screen to say once. */
enum class Notice { SIGN_IN_FAILED, NO_CONNECTION, NOT_AN_EMAIL, CREATE_NOT_ALLOWED, FAILED }

/** The state behind every screen, and what the screens can do to it. */
class CairnViewModel(private val repository: ListRepository, private val server: Server, private val settingsStore: SettingsStore, private val sync: Sync) :
    ViewModel() {
    private val signingIn = MutableStateFlow(false)
    private val said = MutableStateFlow<Notice?>(null)
    private val boughtShown = MutableStateFlow(Arrangement.BOUGHT_PAGE)

    // The store items are added at, which starts as the one store whose items the list shows, if it shows only one's.
    private val addingAt = MutableStateFlow(storeShownBy(settingsStore.settings.value.shown))

    private data class Creation(val email: String, val title: String, val id: String)

    private var pendingCreation: Creation? = null
    private val makingList = MutableStateFlow(false)
    val creating: StateFlow<Boolean> = makingList.asStateFlow()
    private val createFailed = MutableStateFlow<Notice?>(null)
    val creationError: StateFlow<Notice?> = createFailed.asStateFlow()

    private class Status(val problem: Problem?, val signingIn: Boolean, val boughtShown: Int, val addingAt: String?)

    private val status = combine(repository.problem, signingIn, boughtShown, addingAt, ::Status)

    private val active = repository.cache.map { it.copy(copies = mapOf(it.activeId to it.active)) }.distinctUntilChanged()

    val state: StateFlow<UiState> = combine(server.account, active, settingsStore.settings, status) { account, cache, settings, status ->
        fun ready(email: String): UiState.Ready {
            val list = cache.active
            return UiState.Ready(
                email,
                list,
                list.arranged(settings, status.boughtShown),
                settings,
                cache.members,
                status.problem,
                status.addingAt,
                cache.activeId,
                cache.lists,
            )
        }
        when (account) {
            Account.Unknown -> if (cache.activeId != null) ready(email = "") else UiState.Starting

            Account.SignedOut -> UiState.SignedOut(status.signingIn)

            is Account.SignedIn -> when {
                cache.email != null && cache.email != account.email -> UiState.Starting
                status.problem == Problem.NOT_INVITED -> UiState.NotInvited(account.email)
                else -> ready(account.email)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), UiState.Starting)

    /** What went wrong most recently, until [dismissNotice]. */
    val notice: StateFlow<Notice?> = said.asStateFlow()

    fun dismissNotice() {
        said.value = null
    }

    /**
     * Adds [name], with [amount] if it is not none, at the store picked for adding, if one is. With none picked, an item added before comes back at
     * the store it had.
     */
    fun add(name: String, amount: Amount = Amount.NONE) {
        val store = addingAt.value
        edit { add(name, it, amount, store) }
    }

    /** Picks [store] for the items added from now on, until another is picked, or none if it is null. */
    fun addAt(store: String?) {
        addingAt.value = storeOf(store)
    }

    fun setTicked(key: String, ticked: Boolean) = edit { if (ticked) tick(key, it) else untick(key, it) }

    fun remove(key: String) = edit { remove(key, it) }

    /** Undoes the taking of [taken] off the list. They are the items as they were before. */
    fun restore(taken: List<Item>) = edit { restore(taken, it) }

    /** Gives the needed item with this [key] a new [name], [amount] and [store], which is null for none. */
    fun edit(key: String, name: String, amount: String, store: String?) = edit { edit(key, name, Amount.parse(amount), it, store) }

    /** Shows another page of bought items, as the list is scrolled towards its end. */
    fun showMoreBought() {
        boughtShown.value += Arrangement.BOUGHT_PAGE
    }

    fun setOrder(order: Order) = changeSettings { copy(order = order) }

    /** Shows only the items [filter] lets through, on the phone and the watch, and picks the one store it shows, or none, for adding. */
    fun show(filter: StoreFilter) {
        changeSettings { copy(shown = filter) }
        addingAt.value = storeShownBy(filter)
    }

    /** Adds [store] to those an item can be bought at. */
    fun addStore(store: String) = changeSettings { withStore(store) }

    /** Takes [store] out of those offered for an item, and out of being picked for adding. Items already there keep it. */
    fun removeStore(store: String) {
        changeSettings { withoutStore(store) }
        if (addingAt.value?.let(::storeKey) == storeKey(store)) addingAt.value = null
    }

    /** Moves [store] one place earlier, which is where the list arranged by store shows its items. */
    fun moveStoreEarlier(store: String) = changeSettings { withStoreEarlier(store) }

    fun selectList(id: String) {
        boughtShown.value = Arrangement.BOUGHT_PAGE
        viewModelScope.launch {
            repository.select(id)
            sync.request()
        }
    }

    fun clearCreationError() {
        createFailed.value = null
    }

    fun createList(name: String) {
        val account = server.account.value as? Account.SignedIn ?: return
        val title = name.trim()
        if (title.isEmpty() || makingList.value) return
        val request = pendingCreation?.takeIf { it.email == account.email && it.title == title }
            ?: Creation(account.email, title, UUID.randomUUID().toString())
        pendingCreation = request
        createFailed.value = null
        makingList.value = true
        viewModelScope.launch {
            try {
                repository.create(request.id, title)
                pendingCreation = null
                boughtShown.value = Arrangement.BOUGHT_PAGE
            } catch (e: ServerException) {
                createFailed.value = when (e) {
                    is ServerException.Unreachable -> Notice.NO_CONNECTION
                    is ServerException.NotInvited -> Notice.CREATE_NOT_ALLOWED
                    else -> Notice.FAILED
                }
            } finally {
                makingList.value = false
            }
        }
    }

    fun addMember(email: String) {
        val id = (state.value as? UiState.Ready)?.listId ?: return
        attempt { repository.addMember(email, id) }
    }

    fun removeMember(email: String) {
        val id = (state.value as? UiState.Ready)?.listId ?: return
        attempt { repository.removeMember(email, id) }
    }

    /** Asks the server again, as after an account has been invited. */
    fun refresh() = sync.request(findList = true)

    fun signOut() = attempt { repository.signOut() }

    fun signInWithPassword(email: String, password: String) = signIn { server.signInWithPassword(email, password) }

    /** Signs in with the token [token] obtains, which is where the user chooses a Google account. */
    fun signInWithGoogle(token: suspend () -> GoogleToken) = signIn {
        val google = token()
        server.signInWithGoogle(google.idToken, google.nonce)
    }

    private fun signIn(with: suspend () -> Unit) {
        if (signingIn.value) return
        signingIn.value = true
        viewModelScope.launch {
            try {
                with()
                repository.sync(findList = true)
            } catch (e: ServerException) {
                said.value = if (e is ServerException.Unreachable) Notice.NO_CONNECTION else Notice.SIGN_IN_FAILED
            } catch (e: GoogleSignInException) {
                if (!e.cancelled) said.value = Notice.SIGN_IN_FAILED
            } finally {
                signingIn.value = false
            }
        }
    }

    private fun changeSettings(change: Settings.() -> Settings) = settingsStore.set(settingsStore.settings.value.change())

    private fun edit(change: ShoppingList.(now: Long) -> ShoppingList) {
        val shown = state.value as? UiState.Ready ?: return
        viewModelScope.launch {
            if (shown.listId == null) repository.edit(change) else repository.editList(shown.listId, change)
            sync.request()
        }
    }

    private fun attempt(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: ServerException) {
                said.value = when (e) {
                    is ServerException.Unreachable -> Notice.NO_CONNECTION
                    is ServerException.NotAnEmail -> Notice.NOT_AN_EMAIL
                    else -> Notice.FAILED
                }
            }
        }
    }

    companion object {
        private fun storeShownBy(filter: StoreFilter): String? = (filter as? StoreFilter.At)?.store

        // Long enough to keep the state through a rotation.
        private const val STOP_AFTER_MILLIS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = this[APPLICATION_KEY] as CairnApplication
                CairnViewModel(application.repository, application.server, application.settings, application.sync)
            }
        }
    }
}
