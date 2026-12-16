package com.copy.account.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.copy.account.R
import com.copy.account.ui.theme.LocalAccountThemePalette

@Composable
internal fun MutableButton(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    masked: Boolean = false,
    storedHint: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    numberOnly: Boolean = false,
    validate: ((String) -> Boolean)? = null,
    onConfirm: (String) -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(value) { mutableStateOf(value) }
    val palette = LocalAccountThemePalette.current
    if (!editing) {
        TextActionButton(label, onClick = { text = value; editing = true }, modifier = modifier)
    } else {
        val valid = validate?.invoke(text) ?: true
        Column(modifier = modifier) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = if (numberOnly) it.filter(Char::isDigit) else it },
                label = { Text(label) },
                placeholder = { if (masked && storedHint.isNotBlank() && value.isNotBlank()) Text(storedHint) else null },
                singleLine = true,
                visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                isError = !valid,
                enabled = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = palette.inputBackground,
                    unfocusedContainerColor = palette.inputBackground,
                    disabledContainerColor = palette.inputBackground,
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledLabelColor = palette.disabled,
                    disabledTextColor = palette.disabled,
                    disabledBorderColor = palette.disabled
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextActionButton(stringResource(R.string.shared_action_cancel), onClick = { editing = false }, textColor = MaterialTheme.colorScheme.onSurfaceVariant)
                TextActionButton(stringResource(R.string.shared_action_ok), onClick = { onConfirm(text); editing = false }, enabled = valid, textColor = if (valid) MaterialTheme.colorScheme.primary else palette.disabled)
            }
        }
    }
}
