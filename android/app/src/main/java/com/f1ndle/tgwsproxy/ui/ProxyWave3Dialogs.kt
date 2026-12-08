package com.f1ndle.tgwsproxy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.f1ndle.tgwsproxy.AppDisguiseHelper
import com.f1ndle.tgwsproxy.CfIpScanResult
import com.f1ndle.tgwsproxy.DailyTrafficEntry
import com.f1ndle.tgwsproxy.NetworkUtils
import com.f1ndle.tgwsproxy.ProxyAutomationReceiver
import com.f1ndle.tgwsproxy.ProxyEventEntry
import com.f1ndle.tgwsproxy.R
import com.f1ndle.tgwsproxy.SavedProfile
import com.f1ndle.tgwsproxy.ServerNotice
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ServerNoticeBanner(
    notice: ServerNotice,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = colors.updateBannerBackground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "📢", fontSize = 18.sp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = notice.text,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = colors.textPrimary,
                    lineHeight = 18.sp,
                ),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.news_close),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
internal fun CfIpScannerDialog(
    isScanning: Boolean,
    results: List<CfIpScanResult>,
    onRetry: () -> Unit,
    onSelectIp: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val working = remember(results) { results.filter { it.ok } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.cf_scanner_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isScanning) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = colors.accent,
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.cf_scanner_running),
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else if (results.isEmpty()) {
                    Text(
                        text = stringResource(R.string.cf_scanner_empty),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    val best = working.firstOrNull()
                    if (best != null && best.latencyMs != null) {
                        Button(
                            onClick = { onSelectIp(best.ip) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.statusGreen),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.cf_scanner_apply_best, best.ip, best.latencyMs),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.background)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.cf_scanner_summary, working.size, results.size),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = if (working.isNotEmpty()) colors.statusGreen else colors.statusRed,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        items(results) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.background)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (item.ok) colors.statusGreen else colors.statusRed),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.ip,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = colors.textPrimary,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                        ),
                                    )
                                    Text(
                                        text = if (item.ok && item.latencyMs != null) "${item.latencyMs} мс" else item.detail,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (item.ok) colors.statusGreen else colors.textSecondary,
                                            fontSize = 11.sp,
                                        ),
                                    )
                                }
                                if (item.ok) {
                                    OutlinedButton(
                                        onClick = { onSelectIp(item.ip) },
                                        modifier = Modifier.height(30.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    ) {
                                        Text(stringResource(R.string.diagnostics_use_domain), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onRetry,
                enabled = !isScanning,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
            ) {
                Text(stringResource(R.string.cf_scanner_rescan), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.news_close), color = colors.textSecondary)
            }
        },
    )
}

@Composable
internal fun ProfilesDialog(
    profiles: List<SavedProfile>,
    activeProfileName: String,
    onSaveCurrent: (String) -> Unit,
    onApply: (SavedProfile) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.profiles_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.profiles_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { if (it.length <= 32) newName = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.profiles_name_placeholder), color = colors.textMuted) },
                    )
                    Button(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onSaveCurrent(newName.trim())
                                newName = ""
                            }
                        },
                        enabled = newName.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        Text(stringResource(R.string.save), color = Color.White, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (profiles.isEmpty()) {
                    Text(
                        text = stringResource(R.string.profiles_empty),
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(profiles, key = { it.id }) { profile ->
                            val isActive = profile.name == activeProfileName
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isActive) colors.accent.copy(alpha = 0.16f) else colors.background,
                                    )
                                    .clickable { onApply(profile) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            color = if (isActive) colors.accent else colors.textPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val domainLabel = profile.customDomain.ifBlank { "OTA / Авто" }
                                    val ipLabel = if (profile.cfIp.isNotBlank()) " · ${profile.cfIp}" else ""
                                    Text(
                                        text = "${profile.connectionMode} · :${profile.port} · $domainLabel$ipLabel",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = colors.textSecondary,
                                            fontSize = 11.sp,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(
                                    onClick = { onDelete(profile.id) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_delete),
                                        color = colors.statusRed,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.news_close), color = colors.textSecondary)
            }
        },
    )
}

@Composable
internal fun TrafficHistoryDialog(
    daily: List<DailyTrafficEntry>,
    events: List<ProxyEventEntry>,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var showEventsTab by remember { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }

    val todayBytes = remember(daily) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        daily.firstOrNull { it.date == today }?.totalAll ?: 0L
    }
    val weekBytes = remember(daily) { daily.take(7).sumOf { it.totalAll } }
    val monthBytes = remember(daily) { daily.take(30).sumOf { it.totalAll } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.history_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { showEventsTab = false },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (!showEventsTab) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.history_tab_traffic),
                            fontSize = 12.sp,
                            color = if (!showEventsTab) colors.accent else colors.textPrimary,
                            fontWeight = if (!showEventsTab) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                    OutlinedButton(
                        onClick = { showEventsTab = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (showEventsTab) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.history_tab_events),
                            fontSize = 12.sp,
                            color = if (showEventsTab) colors.accent else colors.textPrimary,
                            fontWeight = if (showEventsTab) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                if (!showEventsTab) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HistorySummaryPill(
                            label = stringResource(R.string.history_today),
                            value = NetworkUtils.formatBytes(todayBytes),
                            modifier = Modifier.weight(1f),
                        )
                        HistorySummaryPill(
                            label = stringResource(R.string.history_7d),
                            value = NetworkUtils.formatBytes(weekBytes),
                            modifier = Modifier.weight(1f),
                        )
                        HistorySummaryPill(
                            label = stringResource(R.string.history_30d),
                            value = NetworkUtils.formatBytes(monthBytes),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (daily.isEmpty()) {
                        Text(
                            text = stringResource(R.string.history_empty_traffic),
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(daily) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.background)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column {
                                        Text(
                                            text = item.date,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = colors.textPrimary,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        )
                                        Text(
                                            text = "Wi-Fi ${NetworkUtils.formatBytes(item.totalWifi)} · 4G ${NetworkUtils.formatBytes(item.totalMobile)}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = colors.textSecondary,
                                                fontSize = 10.sp,
                                            ),
                                        )
                                    }
                                    Text(
                                        text = NetworkUtils.formatBytes(item.totalAll),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = colors.accent,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (events.isEmpty()) {
                        Text(
                            text = stringResource(R.string.history_empty_events),
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(events) { ev ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.background)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    val emoji = when (ev.category) {
                                        "start" -> "🟢"
                                        "stop" -> "🔴"
                                        "net" -> "🔄"
                                        "watchdog" -> "🛡️"
                                        "profile" -> "⚡"
                                        "auto" -> "🤖"
                                        else -> "•"
                                    }
                                    Text(text = emoji, fontSize = 12.sp)
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ev.message,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = colors.textPrimary,
                                                fontSize = 12.sp,
                                            ),
                                        )
                                        Text(
                                            text = timeFormatter.format(Date(ev.timestampMs)),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = colors.textMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.news_close), color = colors.accent)
            }
        },
        dismissButton = {
            if (daily.isNotEmpty() || events.isNotEmpty()) {
                TextButton(onClick = onClear) {
                    Text(stringResource(R.string.action_clear), color = colors.statusRed)
                }
            }
        },
    )
}

@Composable
private fun HistorySummaryPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.background)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = colors.textMuted,
                fontSize = 10.sp,
            ),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                color = colors.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
internal fun AutomationDialog(
    onCopyAction: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val actions = listOf(
        ProxyAutomationReceiver.ACTION_START to stringResource(R.string.automation_action_start),
        ProxyAutomationReceiver.ACTION_STOP to stringResource(R.string.automation_action_stop),
        ProxyAutomationReceiver.ACTION_TOGGLE to stringResource(R.string.automation_action_toggle),
        ProxyAutomationReceiver.ACTION_RECONNECT to stringResource(R.string.automation_action_reconnect),
        ProxyAutomationReceiver.ACTION_SWITCH_PROFILE to stringResource(R.string.automation_action_profile),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.automation_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.automation_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                actions.forEach { (action, desc) ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.background)
                            .clickable { onCopyAction(action) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = action,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.accent,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                            ),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.update_ok), color = colors.accent)
            }
        },
    )
}

@Composable
internal fun DisguiseDialog(
    currentMode: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val options = listOf(
        AppDisguiseHelper.MODE_DEFAULT to stringResource(R.string.disguise_mode_default),
        AppDisguiseHelper.MODE_CALCULATOR to stringResource(R.string.disguise_calc_name),
        AppDisguiseHelper.MODE_NOTES to stringResource(R.string.disguise_notes_name),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.disguise_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.disguise_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                options.forEach { (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSelect(mode)
                                onDismiss()
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = currentMode == mode,
                            onClick = {
                                onSelect(mode)
                                onDismiss()
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = colors.accent,
                                unselectedColor = colors.textSecondary,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = label,
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = colors.textSecondary)
            }
        },
    )
}

@Composable
internal fun UpdateChannelDialog(
    currentChannel: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val options = listOf(
        "stable" to (stringResource(R.string.update_channel_stable) to stringResource(R.string.update_channel_stable_desc)),
        "beta" to (stringResource(R.string.update_channel_beta) to stringResource(R.string.update_channel_beta_desc)),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.update_channel_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                options.forEach { (key, info) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSelect(key)
                                onDismiss()
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = currentChannel == key,
                            onClick = {
                                onSelect(key)
                                onDismiss()
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = colors.accent,
                                unselectedColor = colors.textSecondary,
                            ),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = info.first,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = info.second,
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = colors.textSecondary)
            }
        },
    )
}
