package com.jeffarese.rexmobile.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.coerceIn
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue

private const val LABEL_LIMIT = 128

@Composable
internal fun RenameDialog(title: String, initialName: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    val name = rememberRenameName(initialName)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { RenameField(name, onRename) },
        confirmButton = { TextButton(onClick = { onRename(name.value.text) }) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun rememberRenameName(initialName: String): MutableState<TextFieldValue> =
    rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val name = initialName.substring(0, labelEnd(initialName))
        mutableStateOf(TextFieldValue(name, selection = TextRange(0, name.length)))
    }

@Composable
internal fun RenameField(name: MutableState<TextFieldValue>, onRename: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    OutlinedTextField(
        value = name.value,
        onValueChange = { edited ->
            val text = edited.text
            val end = labelEnd(text)
            name.value = if (end == text.length) edited
                else TextFieldValue(text.substring(0, end), edited.selection.coerceIn(0, end))
        },
        modifier = Modifier.focusRequester(focus),
        label = { Text("Name") },
        supportingText = { Text("Leave blank to restore the default.") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onRename(name.value.text) }),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

private fun labelEnd(text: String): Int =
    if (text.codePointCount(0, text.length) <= LABEL_LIMIT) text.length else text.offsetByCodePoints(0, LABEL_LIMIT)
