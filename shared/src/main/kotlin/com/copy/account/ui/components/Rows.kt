package com.copy.account.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.copy.account.ui.theme.AccountTheme

@Composable
internal fun SettingsHeader(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
}

@Composable
internal fun SettingsRow(
    title: String,
    value: String,
    valueAlign: TextAlign = TextAlign.End,
    onClick: (() -> Unit)? = null
) {
    SurfaceCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title)
            Text(
                value,
                color = MaterialTheme.colorScheme.primary,
                textAlign = valueAlign,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    subtitle: String? = null,
    extras: (@Composable RowScope.() -> Unit)? = null
) {
    SurfaceCard(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f))
            if (extras != null) extras()
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
            )
        }
    }
}

@Composable
internal fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextActionButton(text, onClick, modifier, textColor = MaterialTheme.colorScheme.error)
}

@Composable
internal fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    if (onClick == null) {
        Card(colors = colors, elevation = elevation, modifier = modifier, content = content)
    } else {
        Card(onClick = onClick, colors = colors, elevation = elevation, modifier = modifier, content = content)
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsHeaderPreview() {
    AccountTheme(darkTheme = false) {
        SettingsHeader("设置行")
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsRowPreview() {
    AccountTheme(darkTheme = false) {
        SettingsRow("自动锁定", "5 分钟")
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsSwitchRowPreview() {
    AccountTheme(darkTheme = false) {
        SettingsSwitchRow("允许截图", true, {})
    }
}

@Preview(showBackground = true)
@Composable
private fun SwitchRowPreview() {
    AccountTheme(darkTheme = false) {
        SettingsSwitchRow("Two-step verification", false, {}, subtitle = "Configured · shown in OTP group")
    }
}

@Preview(showBackground = true)
@Composable
private fun DangerButtonPreview() {
    AccountTheme(darkTheme = false) {
        DangerButton("删除账号", onClick = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun SurfaceCardPreview() {
    AccountTheme(darkTheme = false) {
        SurfaceCard {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("surface 卡片", modifier = Modifier.weight(1f))
                Text("值", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
