package com.copy.account.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.copy.account.R
import com.copy.account.security.isMasterPasswordValid
import com.copy.account.ui.components.PasswordField
import com.copy.account.ui.components.TextActionButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ExportPasswordDialog(
    exporter: BackupExporter,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_upgrade_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.export_upgrade_hint), style = MaterialTheme.typography.bodySmall)
                PasswordField(stringResource(R.string.unlock_password_label), password, { password = it; error = "" }, showPasswordToggle = true)
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextActionButton(stringResource(R.string.export_upgrade_verify), onClick = {
                if (!isMasterPasswordValid(password)) {
                    error = context.getString(R.string.master_password_rule_hint)
                } else {
                    scope.launch {
                        val result = withContext(Dispatchers.Default) { exporter.prepareExport(password) }
                        if (result.isSuccess) {
                            password = ""
                            onVerified()
                        } else {
                            error = result.exceptionOrNull()?.message ?: context.getString(R.string.export_upgrade_password_error)
                        }
                    }
                }
            }, textColor = MaterialTheme.colorScheme.primary)
        },
        dismissButton = {
            TextActionButton(stringResource(R.string.action_cancel), onClick = onDismiss, textColor = MaterialTheme.colorScheme.primary)
        }
    )
}
