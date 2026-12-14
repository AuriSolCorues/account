package com.copy.account.page

import android.content.Intent
import android.os.SystemClock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import com.copy.account.BuildConfig
import com.copy.account.R
import com.copy.account.runtime.launchExtensionSettings
import com.copy.account.security.ExportPasswordRequiredException
import androidx.compose.ui.res.stringResource
import com.copy.account.ui.components.AppListScreen
import com.copy.account.ui.components.ExportConfirmDialog
import com.copy.account.ui.components.SettingsRow
import com.copy.account.ui.theme.AccountTheme
import kotlinx.coroutines.delay

@Composable
internal fun SettingsScreen(
    quickBackup: com.copy.account.page.BackupExporter,
    onOpenSecurity: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenSync: () -> Unit = {},
    onOpenLogs: () -> Unit,
    extensionLaunch: Intent?,
    onOpenAbout: () -> Unit,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val syncInstalled = remember(context) {
        runCatching { context.packageManager.getPackageInfo("com.copy.account.sync", 0) }.isSuccess
    }
    var busy by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf("") }
    var resultIsError by remember { mutableStateOf(false) }
    var showExportConfirm by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }

    fun exportBackup() {
        resultMessage = ""
        busy = true
        quickBackup.exportEncrypted { result ->
            busy = false
            val error = result.exceptionOrNull()
            if (result.isSuccess) {
                resultMessage = context.getString(R.string.settings_export_done, result.getOrThrow())
                resultIsError = false
            } else if (error is ExportPasswordRequiredException) {
                showPasswordDialog = true
            } else {
                resultMessage = error?.message ?: context.getString(R.string.settings_export_error_default)
                resultIsError = true
            }
        }
    }

    AppListScreen(stringResource(R.string.settings_title), onBack) {
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsRow(
                    stringResource(R.string.settings_quick_backup),
                    when {
                        busy -> stringResource(R.string.settings_backup_busy)
                        resultMessage.isBlank() -> stringResource(R.string.settings_backup_idle)
                        else -> if (resultIsError) stringResource(R.string.settings_export_failed) else stringResource(R.string.settings_export_ok)
                    },
                    onClick = {
                        if (!busy && resultMessage.isBlank()) {
                            showExportConfirm = true
                        }
                    }
                )
                if (resultMessage.isNotBlank()) {
                    Text(
                        resultMessage,
                        color = if (resultIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 16.dp, top = 2.dp)
                    )
                }
            }
        }
        item { SettingsRow(stringResource(R.string.settings_security), stringResource(R.string.action_open), onClick = onOpenSecurity) }
        item { SettingsRow(stringResource(R.string.settings_appearance), stringResource(R.string.action_open), onClick = onOpenAppearance) }
        item { SettingsRow(stringResource(R.string.settings_backup_data), stringResource(R.string.action_open), onClick = onOpenBackup) }
        if (syncInstalled) {
            item { SettingsRow(stringResource(R.string.sync_page_title), stringResource(R.string.action_open), onClick = onOpenSync) }
        }
        if (extensionLaunch != null) {
            item {
                SettingsRow(stringResource(R.string.settings_extension), stringResource(R.string.action_open), onClick = { launchExtensionSettings(context) })
            }
        }
        item { SettingsRow(stringResource(R.string.settings_logs), stringResource(R.string.action_open), onClick = onOpenLogs) }
        item { SettingsRow(stringResource(R.string.settings_about), BuildConfig.VERSION_NAME, onClick = onOpenAbout) }
    }
    LaunchedEffect(resultMessage) {
        if (resultMessage.isNotBlank()) {
            delay(BACKUP_FEEDBACK_MILLIS)
            resultMessage = ""
        }
    }
    if (showExportConfirm) ExportConfirmDialog(
        onConfirm = {
            showExportConfirm = false
            exportBackup()
        },
        onDismiss = { showExportConfirm = false }
    )
    if (showPasswordDialog) ExportPasswordDialog(
        exporter = quickBackup,
        onDismiss = { showPasswordDialog = false },
        onVerified = {
            showPasswordDialog = false
            exportBackup()
        }
    )
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    AccountTheme(darkTheme = BuildConfig.DEFAULT_THEME_MODE == "system") {
        SettingsScreen(
            quickBackup = object : com.copy.account.page.BackupExporter {
                override fun exportEncrypted(onDone: (Result<String>) -> Unit) = onDone(Result.success("account-preview.acc"))
                override fun exportPlaintext(onDone: (Result<String>) -> Unit) = onDone(Result.success("account-plain-preview.json"))
                override fun prepareExport(password: String) = Result.success(Unit)
            },
            onOpenSecurity = {},
            onOpenAppearance = {},
            onOpenBackup = {},
            extensionLaunch = null,
            onOpenLogs = {},
            onOpenAbout = {},
            onBack = {}
        )
    }
}
