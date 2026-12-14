package com.copy.account.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.copy.account.R
import androidx.compose.ui.res.stringResource
import com.copy.account.runtime.LogEvents
import com.copy.account.runtime.LogEntry
import com.copy.account.runtime.WebDavConfigVault
import com.copy.account.runtime.kickExtensionSyncMode
import com.copy.account.runtime.readLogs
import com.copy.account.ui.components.AppListScreen
import com.copy.account.ui.components.CollapsibleSection
import com.copy.account.ui.components.TextActionButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val EXT_PACKAGE = "com.copy.account.sync"

private val DEFAULT_TEXT_KEYS = listOf(
    "page.title", "section.connection", "section.backup", "section.other",
    "action.sync_bidirectional", "action.mirror_local_nc", "action.upload", "action.download",
    "action.mirror_remote", "action.mirror_local", "label.url", "label.user", "label.password",
    "label.keep_latest", "hint.password_stored", "hint.unconfigured"
)

private val DEFAULT_TEXT_RES = mapOf(
    "page.title" to R.string.sync_page_title,
    "section.connection" to R.string.sync_section_connection,
    "section.backup" to R.string.sync_section_backup,
    "section.other" to R.string.sync_section_other,
    "action.sync_bidirectional" to R.string.sync_action_sync,
    "action.mirror_local_nc" to R.string.sync_action_mirror_nc,
    "action.upload" to R.string.sync_action_upload,
    "action.download" to R.string.sync_action_download,
    "action.mirror_remote" to R.string.sync_action_mirror_remote,
    "action.mirror_local" to R.string.sync_action_mirror_local,
    "label.url" to R.string.sync_label_url,
    "label.user" to R.string.sync_label_user,
    "label.password" to R.string.sync_label_password,
    "label.keep_latest" to R.string.sync_label_keep_latest,
    "hint.password_stored" to R.string.sync_hint_password_stored,
    "hint.unconfigured" to R.string.sync_hint_unconfigured
)

@Composable
private fun defaultTexts(): Map<String, String> = DEFAULT_TEXT_RES.mapValues { (_, res) ->
    stringResource(res)
}

@Composable
internal fun SyncSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { WebDavConfigVault.loadSettings(context) }
    val pushed = remember { parseTexts(settings.textsJson) }
    val texts = defaultTexts() + pushed.filterValues { it.isNotBlank() }
    val extVersionMismatch = settings.extVersionCode > 0 &&
        settings.extVersionCode != com.copy.account.BuildConfig.VERSION_CODE

    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var hasStored by rememberSaveable { mutableStateOf(false) }
    var keepLatest by rememberSaveable { mutableStateOf(5) }
    var lastResult by rememberSaveable { mutableStateOf("") }
    var lastSyncMillis by rememberSaveable { mutableStateOf(0L) }
    var message by rememberSaveable { mutableStateOf("") }
    var messageIsError by rememberSaveable { mutableStateOf(false) }
    var connSectionExpanded by rememberSaveable { mutableStateOf(true) }
    var backupSectionExpanded by rememberSaveable { mutableStateOf(true) }
    var logSectionExpanded by rememberSaveable { mutableStateOf(false) }
    var openLogTime by rememberSaveable { mutableStateOf(-1L) }
    var opLogs by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    var otherSectionExpanded by rememberSaveable { mutableStateOf(false) }
    var helpShown by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            val settings = WebDavConfigVault.loadSettings(context)
            val plain = WebDavConfigVault.loadPlain(context)
            Triple(settings, plain, settings.textsJson)
        }
        val (settings, plain, _) = loaded
        url = plain?.first.orEmpty()
        user = plain?.second.orEmpty()
        hasStored = plain != null
        keepLatest = settings.keepLatest
        lastResult = settings.lastResult
        lastSyncMillis = settings.lastSyncMillis
        connSectionExpanded = plain == null
        opLogs = readLogs(context).filter { it.type == LogEvents.SYNC }.take(10)
    }

    AppListScreen(
        title = texts["page.title"] ?: stringResource(R.string.sync_page_title),
        onBack = onBack,
        actions = {
            if (texts["help.text"].orEmpty().isNotBlank()) {
                TextActionButton("?", onClick = { helpShown = true })
            }
        }
    ) {
        if (extVersionMismatch) {
            item {
                Text(
                    stringResource(R.string.sync_version_mismatch, settings.extVersionName, com.copy.account.BuildConfig.VERSION_NAME),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        item {
            CollapsibleSection(
                title = texts["section.connection"] ?: stringResource(R.string.sync_section_connection),
                expanded = connSectionExpanded,
                onToggle = { connSectionExpanded = !connSectionExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; message = "" },
                        label = { Text(texts["label.url"] ?: stringResource(R.string.sync_label_url)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = user,
                        onValueChange = { user = it; message = "" },
                        label = { Text(texts["label.user"] ?: stringResource(R.string.sync_label_user)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; message = ""; hasStored = hasStored || it.isNotBlank() },
                        label = { Text(texts["label.password"] ?: stringResource(R.string.sync_label_password)) },
                        placeholder = { if (hasStored) Text(texts["hint.password_stored"] ?: stringResource(R.string.sync_hint_password_stored), style = MaterialTheme.typography.bodySmall) else null },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TextActionButton(
                            stringResource(R.string.sync_action_save),
                            onClick = {
                                if (url.isBlank() || user.isBlank() || (password.isBlank() && !hasStored)) {
                                    message = context.getString(R.string.sync_error_incomplete); messageIsError = true
                                } else {
                                    busy = true
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            runCatching {
                                                WebDavConfigVault.saveDirect(context, url.trim(), user.trim(), password.ifBlank { "\u0000keep" }, keepLatest)
                                                kickExtensionSyncMode(context, "BidirectionalSync", true)
                                            }.isSuccess
                                        }
                                        busy = false
                                        message = if (ok) context.getString(R.string.sync_message_saved) else context.getString(R.string.sync_error_push)
                                        messageIsError = !ok
                                        if (password.isNotBlank()) {
                                            password = ""
                                            hasStored = true
                                        }
                                    }
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (message.isNotBlank()) {
                        Text(message, color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            CollapsibleSection(
                title = texts["section.backup"] ?: stringResource(R.string.sync_section_backup),
                expanded = backupSectionExpanded,
                onToggle = { backupSectionExpanded = !backupSectionExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        TextActionButton(texts["action.sync_bidirectional"] ?: stringResource(R.string.sync_action_sync), onClick = { runKick(context, "BidirectionalSync", true, scope) { m, e -> message = m; messageIsError = e } }, enabled = !busy, modifier = Modifier.weight(1f))
                        TextActionButton(texts["action.mirror_local_nc"] ?: stringResource(R.string.sync_action_mirror_nc), onClick = { runKick(context, "MirrorToLocal", true, scope) { m, e -> message = m; messageIsError = e } }, enabled = !busy, modifier = Modifier.weight(1f))
                    }
                    KeepLatestRow(keepLatest) { keepLatest = it }
                    if (url.isBlank() || user.isBlank()) {
                        Text(texts["hint.unconfigured"] ?: stringResource(R.string.sync_hint_unconfigured), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    if (lastResult.isNotBlank()) LastResultLine(lastSyncMillis, lastResult)
                }
            }
        }
        item {
            CollapsibleSection(
                title = texts["section.other"] ?: stringResource(R.string.sync_section_other),
                expanded = otherSectionExpanded,
                onToggle = { otherSectionExpanded = !otherSectionExpanded }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        TextActionButton(texts["action.upload"] ?: stringResource(R.string.sync_action_upload), onClick = { runKick(context, "Upload", false, scope) { m, e -> message = m; messageIsError = e } }, enabled = !busy, modifier = Modifier.weight(1f))
                        TextActionButton(texts["action.download"] ?: stringResource(R.string.sync_action_download), onClick = { runKick(context, "Download", false, scope) { m, e -> message = m; messageIsError = e } }, enabled = !busy, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        TextActionButton(texts["action.mirror_remote"] ?: stringResource(R.string.sync_action_mirror_remote), onClick = { runKick(context, "MirrorToRemote", false, scope) { m, e -> message = m; messageIsError = e } }, enabled = !busy, modifier = Modifier.weight(1f))
                        TextActionButton(texts["action.mirror_local"] ?: stringResource(R.string.sync_action_mirror_local), onClick = { runKick(context, "MirrorToLocal", false, scope) { m, e -> message = m; messageIsError = e } }, enabled = !busy, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        if (opLogs.isNotEmpty()) {
            item {
                CollapsibleSection(
                    title = stringResource(R.string.sync_oplog_title),
                    expanded = logSectionExpanded,
                    onToggle = {
                        logSectionExpanded = !logSectionExpanded
                        if (logSectionExpanded) scope.launch {
                            opLogs = withContext(Dispatchers.IO) { readLogs(context).filter { it.type == LogEvents.SYNC }.take(10) }
                        }
                    }
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        opLogs.forEach { log ->
                            OpLogRow(
                                log = log,
                                expanded = openLogTime == log.timeMs,
                                onToggle = { openLogTime = if (openLogTime == log.timeMs) -1L else log.timeMs }
                            )
                        }
                    }
                }
            }
        }
        if (settings.extVersionName.isNotBlank()) {
            item {
                Text(
                    stringResource(R.string.sync_ext_version_fmt, settings.extVersionName, settings.extVersionCode),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }

    if (helpShown) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { helpShown = false },
            title = { Text(texts["page.title"] ?: stringResource(R.string.sync_page_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(texts["help.text"].orEmpty(), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextActionButton(stringResource(R.string.action_cancel), onClick = { helpShown = false }) }
        )
    }
}

private fun runKick(context: android.content.Context, mode: String, rangeBackup: Boolean, scope: kotlinx.coroutines.CoroutineScope, onDone: (String, Boolean) -> Unit) {
    scope.launch {
        val ok = withContext(Dispatchers.IO) { kickExtensionSyncMode(context, mode, rangeBackup) }
        onDone(
            if (ok) context.getString(R.string.sync_kick_ok) else context.getString(R.string.sync_kick_fail),
            !ok
        )
    }
}

@Composable
private fun KeepLatestRow(current: Int, onChange: (Int) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var text by remember(current) { mutableStateOf(current.toString()) }
    if (editing) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter(Char::isDigit).take(2) },
                label = { Text(stringResource(R.string.sync_label_keep_latest)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            TextActionButton(stringResource(R.string.action_cancel), onClick = { editing = false })
            TextActionButton(stringResource(R.string.action_confirm), onClick = {
                val n = text.toIntOrNull()
                if (n != null && n in 1..50) {
                    onChange(n)
                    editing = false
                }
            })
        }
    } else {
        TextActionButton(stringResource(R.string.sync_keep_latest_fmt, current), onClick = { editing = true })
    }
}

@Composable
private fun OpLogRow(log: LogEntry, expanded: Boolean, onToggle: () -> Unit) {
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Text(
                "${fmt.format(Date(log.timeMs))} · ${log.summary}",
                color = if (log.summary.contains("失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            if (log.details.isNotEmpty()) {
                Text(
                    if (expanded) "▾" else "▸",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (expanded && log.details.isNotEmpty()) {
            Text(
                log.details.take(50).joinToString("\n"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            if (log.details.size > 50) {
                Text(
                    stringResource(R.string.log_details_more, log.details.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun LastResultLine(millis: Long, result: String) {
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    Text(
        "${fmt.format(Date(millis))} · $result",
        color = if (result.startsWith("失败")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall
    )
}

internal fun parseTexts(json: String): Map<String, String> = runCatching {
    val obj = JSONObject(json)
    val map = mutableMapOf<String, String>()
    for (key in obj.keys()) map[key] = obj.optString(key)
    map
}.getOrDefault(emptyMap())
