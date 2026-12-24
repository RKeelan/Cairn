package com.rkeelan.cairn.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.rkeelan.cairn.core.Amount
import com.rkeelan.cairn.core.Item
import com.rkeelan.cairn.core.MAX_NAME_LENGTH
import com.rkeelan.cairn.core.Problem
import com.rkeelan.cairn.core.ShoppingList
import com.rkeelan.cairn.core.Status
import com.rkeelan.cairn.core.StoreFilter
import com.rkeelan.cairn.core.keyOf
import com.rkeelan.cairn.core.storeKey
import com.rkeelan.cairn.phone.R
import com.rkeelan.cairn.phone.UiState
import kotlinx.coroutines.launch

// The most an amount can take to type, such as "2 1/2 " and a unit of the longest length.
private const val MAX_AMOUNT_LENGTH = 30

/**
 * The list: the items still needed, then those bought, the most recently ticked first, with a bar at the bottom for adding to it. A tap ticks an
 * item off or back on, a swipe removes it, and a long press opens a dialog that edits its name, amount and store, or removes it. Whatever is removed
 * can be put back from the snackbar that says so. Once an item has a store, a row of chips under the title shows only one store's items, and new
 * items go to that store. The bar at the bottom also picks the store that new items go to.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    state: UiState.Ready,
    snackbars: SnackbarHostState,
    onAdd: (name: String, amount: Amount) -> Unit,
    onTick: (key: String, ticked: Boolean) -> Unit,
    onRemove: (key: String) -> Unit,
    onRestore: (List<Item>) -> Unit,
    onEdit: (key: String, name: String, amount: String, store: String?) -> Unit,
    onShow: (StoreFilter) -> Unit,
    onAddAt: (store: String?) -> Unit,
    onMoreBought: () -> Unit,
    onMembers: () -> Unit,
    onLists: () -> Unit,
    onSettings: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val interactions = LocalInteractions.current
    val rows = rememberLazyListState()
    var editing by remember { mutableStateOf<Item?>(null) }
    var added by remember { mutableStateOf<String?>(null) }

    // Takes an item off the list, says so in place of whatever the snackbar was saying, and puts it back if asked to.
    fun remove(item: Item) {
        onRemove(item.key)
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val answer = snackbars.showSnackbar(
                resources.getString(R.string.removed, item.name),
                actionLabel = resources.getString(R.string.undo),
                duration = SnackbarDuration.Short,
            )
            if (answer == SnackbarResult.ActionPerformed) onRestore(listOf(item))
        }
    }

    // Brings an item just added into view, once the list has it.
    LaunchedEffect(added, state.arrangement) {
        val index = added?.let(state.arrangement::rowOf) ?: -1
        if (index >= 0) {
            rows.animateScrollToItem(index)
            added = null
        }
    }

    Scaffold(
        topBar = {
            Column {
                val updates = LocalUpdates.current
                TopAppBar(
                    title = { Text(state.lists.firstOrNull { it.id == state.listId }?.name ?: stringResource(R.string.list_title), maxLines = 1) },
                    actions = {
                        updates.phone?.let { TextButton(onClick = it) { Text(stringResource(R.string.update)) } }
                        updates.watch?.let { TextButton(onClick = it) { Text(stringResource(R.string.update_watch)) } }
                        Menu(onMembers, onSettings, onLists, state.lists.isNotEmpty())
                    },
                )
                SyncNote(state.problem, state.list.unsent.size)
                StoreChips(state, onShow)
            }
        },
        bottomBar = {
            AddBar(
                list = state.list,
                store = state.addingAt,
                stores = remember(state.list, state.settings, state.addingAt) { state.settings.storesByUse(state.list, state.addingAt) },
                onPick = onAddAt,
                onAdd = { name, amount ->
                    onAdd(name, amount)
                    added = keyOf(name)
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbars) },
    ) { padding ->
        if (state.arrangement.isEmpty) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.nothing_to_buy), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        // Each row names its store, unless the chosen chip or a heading over it already does. The bought items have no store headings.
        val namesStores = state.settings.shown !is StoreFilter.At
        val row: @Composable (Item, Modifier) -> Unit = { item, modifier ->
            ItemRow(
                item = item,
                store = item.store.takeIf { namesStores && (!state.arrangement.byStore || item.status == Status.BOUGHT) },
                modifier = modifier,
                onTick = {
                    interactions.start("tick")
                    onTick(item.key, it)
                },
                onRemove = { remove(item) },
                onEdit = { editing = item },
            )
        }
        LazyColumn(state = rows, modifier = Modifier.fillMaxSize(), contentPadding = padding) {
            if (state.arrangement.byStore) {
                state.arrangement.groups.forEach { group ->
                    item(key = "store:${group.store}") { Heading(group.store ?: stringResource(R.string.no_store), Modifier.animateItem()) }
                    items(group.items, key = { "item:${it.key}" }) { row(it, Modifier.animateItem()) }
                }
            } else {
                items(state.arrangement.needed, key = { "item:${it.key}" }) { row(it, Modifier.animateItem()) }
            }
            if (state.arrangement.bought.isNotEmpty()) {
                item(key = "bought") { Heading(stringResource(R.string.bought), Modifier.animateItem()) }
                items(state.arrangement.bought, key = { "item:${it.key}" }) { row(it, Modifier.animateItem()) }
            }
            if (state.arrangement.moreBought) {
                // Composed only as the list is scrolled near its end, which is when the next page of bought items is wanted.
                item(key = "more") { LaunchedEffect(state.arrangement.bought.size) { onMoreBought() } }
            }
        }
    }

    editing?.let { item ->
        EditDialog(
            item = item,
            stores = state.settings.storeChoices(item.store),
            onSave = { name, quantity, store ->
                onEdit(item.key, name, quantity, store)
                editing = null
            },
            onRemove = {
                // The item may have changed since the dialog opened, and Undo puts back what was taken.
                remove(state.list[item.key] ?: item)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun Menu(onMembers: () -> Unit, onSettings: () -> Unit, onLists: () -> Unit, canShowLists: Boolean) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.more)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (canShowLists) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.lists)) },
                onClick = {
                    open = false
                    onLists()
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.members)) },
            onClick = {
                open = false
                onMembers()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.settings)) },
            onClick = {
                open = false
                onSettings()
            },
        )
    }
}

/** Says why the list may be behind the server's, when it may be. */
@Composable
private fun SyncNote(problem: Problem?, unsent: Int) {
    val words = when (problem) {
        null, Problem.NOT_INVITED -> return
        Problem.OFFLINE -> if (unsent > 0) pluralStringResource(R.plurals.offline_with_changes, unsent, unsent) else stringResource(R.string.offline)
        Problem.SIGNED_OUT, Problem.FAILED -> stringResource(R.string.sync_failed)
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_cloud_off), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ItemRow(item: Item, store: String?, onTick: (Boolean) -> Unit, onRemove: () -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val ticked = item.status == Status.BOUGHT
    // The list keeps a row's state under the item's key, so an item put back by Undo would return already swiped away, and be removed again.
    // A new state for each change to the item starts it settled.
    val swipe = key(item.changedAt) { rememberSwipeToDismissBoxState() }
    val remove = stringResource(R.string.remove)
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            // Nothing shows behind a row at rest, whose rounded corners would let it.
            if (swipe.dismissDirection != SwipeToDismissBoxValue.Settled) {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                    contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        },
        // A swipe is out of reach of a screen reader, which offers this in its place.
        modifier = modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction(remove) {
                    onRemove()
                    true
                },
            )
        },
        onDismiss = { onRemove() },
    ) {
        ListItem(
            checked = ticked,
            onCheckedChange = onTick,
            leadingContent = { Checkbox(checked = ticked, onCheckedChange = null) },
            trailingContent = item.amount.toString().takeIf(String::isNotEmpty)?.let { amount -> { Text(amount, style = MaterialTheme.typography.bodyLarge) } },
            supportingContent = store?.let { { Text(it) } },
            onLongClick = onEdit,
            onLongClickLabel = stringResource(R.string.edit),
        ) {
            Text(
                text = item.name,
                textDecoration = if (ticked) TextDecoration.LineThrough else null,
                color = if (ticked) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
            )
        }
    }
}

/** A heading over part of the list: the bought items, or a store's. */
@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * Where an item is typed and added, perhaps with an amount after its name, as in "bread 2 loaves" (see [Amount.split]). While something is typed,
 * the bar offers the items bought before that match its name, each to be added with the typed amount. The keyboard stays up after an item is
 * added, ready for the next.
 *
 * Items are added at [store], if there is one, which the bar names. While the name has the focus, a row of chips just above it offers
 * [stores], in the order given: a tap picks one, and a tap on the one picked picks none. The pick stays for the items after, so that a run of one store's
 * items takes one tap.
 */
@Composable
private fun AddBar(list: ShoppingList, store: String?, stores: List<String>, onPick: (String?) -> Unit, onAdd: (name: String, amount: Amount) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val (typedName, typedAmount) = remember(typed) { Amount.split(typed) }
    val suggestions = remember(list, typedName) { list.suggestions(typedName) }
    val interactions = LocalInteractions.current
    val add = { name: String ->
        if (name.isNotBlank()) {
            onAdd(name, typedAmount)
            typed = ""
        }
    }
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding().imePadding()) {
            if (suggestions.isNotEmpty()) {
                LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions, key = { it }) { name ->
                        SuggestionChip(onClick = {
                            interactions.start("add")
                            add(name)
                        }, label = { Text(name) })
                    }
                }
            }
            if (focused && stores.isNotEmpty()) StoresToAddAt(store, stores, onPick)
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(MAX_NAME_LENGTH) },
                    modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                    placeholder = { Text(store?.let { stringResource(R.string.add_item_at, it) } ?: stringResource(R.string.add_item)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add(typedName) }),
                )
                FilledIconButton(onClick = {
                    interactions.start("add")
                    add(typedName)
                }, enabled = typed.isNotBlank()) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.add))
                }
            }
        }
    }
}

/** Chips for each of [stores], with [picked] selected, that pick the store items are added at, or none when the picked one is tapped again. */
@Composable
private fun StoresToAddAt(picked: String?, stores: List<String>, onPick: (String?) -> Unit) {
    val interactions = LocalInteractions.current
    // The row opens with the picked store in view, though it be far along.
    val row = rememberLazyListState(initialFirstVisibleItemIndex = stores.indexOfFirst { storeKey(it) == picked?.let(::storeKey) }.coerceAtLeast(0))
    LazyRow(
        state = row,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(stores, key = { it }) { store ->
            val selected = picked?.let(::storeKey) == storeKey(store)
            FilterChip(
                selected = selected,
                onClick = {
                    interactions.start("pick")
                    onPick(if (selected) null else store)
                },
                label = { Text(store) },
            )
        }
    }
}

/**
 * Changes an item's name, amount and store. The store is picked from [stores], or left as none, rather than typed, so that the items at one store
 * all name it the same way. A button apart from the others takes the item off the list.
 */
@Composable
private fun EditDialog(
    item: Item,
    stores: List<String>,
    onSave: (name: String, amount: String, store: String?) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable(item.key) { mutableStateOf(item.name) }
    var quantity by rememberSaveable(item.key) { mutableStateOf(item.amount.toString()) }
    var store by rememberSaveable(item.key) { mutableStateOf(item.store) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            // The buttons take a second line where large text leaves too little room for one.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onRemove, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.remove))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { onSave(name, quantity, store) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) }
                }
            }
        },
        title = { Text(stringResource(R.string.edit_item)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_NAME_LENGTH) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    value = quantity,
                    onValueChange = { quantity = it.take(MAX_AMOUNT_LENGTH) },
                    label = { Text(stringResource(R.string.amount)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onSave(name, quantity, store) }),
                )
                StorePicker(store, stores, onPick = { store = it })
            }
        },
    )
}

/** A button that names the [chosen] store, or says there is none, and opens a menu of [stores] to choose from, with no store first. */
@Composable
private fun StorePicker(chosen: String?, stores: List<String>, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.store), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(chosen ?: stringResource(R.string.no_store), modifier = Modifier.weight(1f))
                Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                (listOf<String?>(null) + stores).forEach { store ->
                    DropdownMenuItem(
                        text = { Text(store ?: stringResource(R.string.no_store)) },
                        onClick = {
                            open = false
                            onPick(store)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Chips that show the items at every store, at one store, or at none. They appear once an item on the list has a store, or while the list shows
 * only some items, so that a list that never uses stores never shows them.
 */
@Composable
private fun StoreChips(state: UiState.Ready, onShow: (StoreFilter) -> Unit) {
    val shown = state.settings.shown
    val inUse = remember(state.list) { (state.list.needed + state.list.bought).any { it.store != null } }
    if (!inUse && shown == StoreFilter.Every) return
    val stores = remember(state.list, state.settings) { state.settings.storesToShow(state.list) }
    val interactions = LocalInteractions.current
    val choices = listOf<StoreFilter>(StoreFilter.Every) + stores.map(StoreFilter::At) + StoreFilter.Unassigned
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(choices, key = { it.toString() }) { choice ->
            FilterChip(
                selected = choice == shown,
                onClick = {
                    interactions.start("store")
                    onShow(choice)
                },
                label = {
                    Text(
                        when (choice) {
                            StoreFilter.Every -> stringResource(R.string.all_stores)
                            StoreFilter.Unassigned -> stringResource(R.string.no_store)
                            is StoreFilter.At -> choice.store
                        },
                    )
                },
            )
        }
    }
}
