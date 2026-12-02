package org.persiansms.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp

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
    filled: Boolean = false,
    compactSearch: Boolean = false,
    trailingIcon: (@Composable (insertText: (String) -> Unit) -> Unit)? = null,
) {
    var editing by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    val current = if (value == editing.text) editing else
        TextFieldValue(value, TextRange(value.length))
    SideEffect {
        if (current != editing) editing = current
    }

    val baseStyle = MaterialTheme.typography.bodyLarge
    val style = baseStyle.copy(
        textDirection = when {
            kind == InputKind.Phone -> TextDirection.Ltr
            kind == InputKind.Search && current.text.isNotBlank() -> TextDirection.ContentOrLtr
            else -> baseStyle.textDirection
        },
        textAlign = if (kind == InputKind.Phone) TextAlign.Left else TextAlign.Start,
    )
    val options = when (kind) {
        InputKind.Phone -> KeyboardOptions(keyboardType = KeyboardType.Phone)
        InputKind.Search -> KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search)
        InputKind.Message -> KeyboardOptions(keyboardType = KeyboardType.Text)
    }
    val edit: (TextFieldValue) -> Unit = { next ->
        editing = next
        if (next.text != value) onValueChange(next.text)
    }
    if (compactSearch) {
        val colors = MaterialTheme.colorScheme
        BasicTextField(
            value = current,
            onValueChange = edit,
            modifier = modifier.semantics { contentDescription = label },
            enabled = enabled,
            textStyle = style.copy(color = colors.onSurface),
            keyboardOptions = options,
            singleLine = true,
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { input ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = Space.touch)
                        .background(colors.surfaceContainerHigh, CircleShape)
                        .padding(horizontal = Space.medium, vertical = Space.small),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (current.text.isEmpty()) {
                        Text(label, style = style, color = colors.onSurfaceVariant, maxLines = 1)
                    }
                    Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) {
                        input()
                    }
                }
            },
        )
        return
    }
    if (filled) {
        val colors = MaterialTheme.colorScheme
        val icon: (@Composable () -> Unit)? = trailingIcon?.let { content ->
            {
                content { inserted ->
                    if (enabled) {
                        val field = editing
                        val start = field.selection.min
                        val text = field.text.replaceRange(start, field.selection.max, inserted)
                        edit(TextFieldValue(text, TextRange(start + inserted.length)))
                    }
                }
            }
        }
        TextField(
            value = current,
            onValueChange = edit,
            modifier = modifier.semantics { contentDescription = label },
            placeholder = { Text(label, maxLines = 1) },
            trailingIcon = icon,
            enabled = enabled,
            textStyle = style,
            keyboardOptions = options,
            singleLine = kind != InputKind.Message,
            minLines = minLines,
            maxLines = maxLines,
            shape = RoundedCornerShape(20.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.surfaceContainerHigh,
                unfocusedContainerColor = colors.surfaceContainer,
                disabledContainerColor = colors.surfaceContainerLow,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
        return
    }
    OutlinedTextField(
        value = current,
        onValueChange = edit,
        label = { Text(label) },
        modifier = modifier,
        enabled = enabled,
        textStyle = style,
        keyboardOptions = options,
        singleLine = kind != InputKind.Message,
        minLines = minLines,
        maxLines = maxLines,
    )
}
