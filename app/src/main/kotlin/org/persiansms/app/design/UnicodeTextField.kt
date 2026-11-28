package org.persiansms.app.design

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection

internal enum class InputKind { Message, Search, Phone }

@Composable
internal fun UnicodeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    kind: InputKind = InputKind.Message,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    enabled: Boolean = true,
) {
    var editing by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    val current = if (value == editing.text) editing else
        TextFieldValue(value, TextRange(value.length))
    SideEffect {
        if (current != editing) editing = current
    }

    val style = MaterialTheme.typography.bodyLarge
    OutlinedTextField(
        value = current,
        onValueChange = { next ->
            editing = next
            if (next.text != value) onValueChange(next.text)
        },
        label = { Text(label) },
        modifier = modifier,
        enabled = enabled,
        textStyle = style.copy(
            textDirection = if (kind == InputKind.Phone) TextDirection.Ltr else style.textDirection,
            textAlign = TextAlign.Start,
        ),
        keyboardOptions = when (kind) {
            InputKind.Phone -> KeyboardOptions(keyboardType = KeyboardType.Phone)
            InputKind.Search -> KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search)
            InputKind.Message -> KeyboardOptions(keyboardType = KeyboardType.Text)
        },
        singleLine = kind != InputKind.Message,
        minLines = minLines,
        maxLines = maxLines,
    )
}
