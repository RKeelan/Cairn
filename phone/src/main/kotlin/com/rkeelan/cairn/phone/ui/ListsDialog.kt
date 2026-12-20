package com.rkeelan.cairn.phone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.rkeelan.cairn.phone.Notice
import com.rkeelan.cairn.phone.R
import com.rkeelan.cairn.phone.UiState

@Composable
fun ListsDialog(
    state: UiState.Ready,
    creating: Boolean,
    error: Notice?,
    onNameChanged: () -> Unit,
    onSelect: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        title = { Text(stringResource(if (adding) R.string.new_list else R.string.lists)) },
        text = {
            if (adding) {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it.take(100)
                            onNameChanged()
                        },
                        label = { Text(stringResource(R.string.list_name)) },
                        enabled = !creating,
                        singleLine = true,
                        isError = error != null,
                    )
                    if (error != null) Text(stringResource(error.message), color = MaterialTheme.colorScheme.error)
                }
            } else {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(state.lists, key = { it.id }) { list ->
                        val selected = list.id == state.listId
                        Row(
                            Modifier.fillParentMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(list.id) },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
                            Text(list.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (adding) {
                TextButton(enabled = name.isNotBlank() && !creating, onClick = { onCreate(name) }) {
                    Text(stringResource(if (creating) R.string.creating_list else R.string.create_list))
                }
            } else {
                TextButton(onClick = { adding = true }) { Text(stringResource(R.string.new_list)) }
            }
        },
        dismissButton = {
            TextButton(enabled = !creating, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
