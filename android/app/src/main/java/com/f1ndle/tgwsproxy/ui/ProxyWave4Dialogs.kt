package com.f1ndle.tgwsproxy.ui

import android.os.Build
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.f1ndle.tgwsproxy.AutoTuneReport
import com.f1ndle.tgwsproxy.ProxyConfigData
import com.f1ndle.tgwsproxy.R
import com.f1ndle.tgwsproxy.SniProbeResult

@Composable
internal fun AccentColorDialog(
    currentAccent: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val options = buildList {
        add(Triple("blue", stringResource(R.string.accent_blue), Color(0xFF5E9CFF)))
        add(Triple("emerald", stringResource(R.string.accent_emerald), Color(0xFF34D399)))
        add(Triple("purple", stringResource(R.string.accent_purple), Color(0xFFA78BFA)))
        add(Triple("amber", stringResource(R.string.accent_amber), Color(0xFFF59E0B)))
        add(Triple("graphite", stringResource(R.string.accent_graphite), Color(0xFF94A3B8)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Triple("dynamic", stringResource(R.string.accent_dynamic), colors.accent))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.accent_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                options.forEach { (key, label, swatch) ->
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
                            selected = currentAccent == key,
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
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(swatch),
                        )
                        Spacer(Modifier.width(10.dp))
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
internal fun CoreTuningDialog(
    config: ProxyConfigData,
    onSave: (wsTimeout: Int, cfTimeout: Int, cfCooldown: Int, poolMaxAge: Int, maxConns: Int, skipTlsVerify: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var wsTimeout by remember { mutableStateOf(config.wsConnectTimeout.toString()) }
    var cfTimeout by remember { mutableStateOf(config.cfConnectTimeout.toString()) }
    var cfCooldown by remember { mutableStateOf(config.cfFailCooldown.toString()) }
    var poolMaxAge by remember { mutableStateOf(config.poolMaxAge.toString()) }
    var maxConns by remember { mutableStateOf(if (config.maxConnections > 0) config.maxConnections.toString() else "") }
    var skipTls by remember { mutableStateOf(config.skipTlsVerify) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.core_tuning_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.core_tuning_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                TuningNumberField(
                    label = stringResource(R.string.core_tuning_ws_timeout),
                    value = wsTimeout,
                    placeholder = "10",
                    onValueChange = { wsTimeout = it },
                )
                TuningNumberField(
                    label = stringResource(R.string.core_tuning_cf_timeout),
                    value = cfTimeout,
                    placeholder = "10",
                    onValueChange = { cfTimeout = it },
                )
                TuningNumberField(
                    label = stringResource(R.string.core_tuning_cf_cooldown),
                    value = cfCooldown,
                    placeholder = "60",
                    onValueChange = { cfCooldown = it },
                )
                TuningNumberField(
                    label = stringResource(R.string.core_tuning_pool_age),
                    value = poolMaxAge,
                    placeholder = "55",
                    onValueChange = { poolMaxAge = it },
                )
                TuningNumberField(
                    label = stringResource(R.string.core_tuning_max_conns),
                    value = maxConns,
                    placeholder = "авто",
                    onValueChange = { maxConns = it },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background)
                        .clickable { skipTls = !skipTls }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.core_tuning_skip_tls),
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        )
                        Text(
                            text = stringResource(R.string.core_tuning_skip_tls_desc),
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        )
                    }
                    Switch(
                        checked = skipTls,
                        onCheckedChange = { skipTls = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = if (colors.isDark) Color(0xFF1B2A4A) else Color.White,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.switchUncheckedThumb,
                            uncheckedTrackColor = colors.switchUncheckedTrack,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                    )
                }
                OutlinedButton(
                    onClick = {
                        wsTimeout = "10"
                        cfTimeout = "10"
                        cfCooldown = "60"
                        poolMaxAge = "55"
                        maxConns = ""
                        skipTls = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.core_tuning_reset_btn), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        wsTimeout.trim().toIntOrNull() ?: 10,
                        cfTimeout.trim().toIntOrNull() ?: 10,
                        cfCooldown.trim().toIntOrNull() ?: 60,
                        poolMaxAge.trim().toIntOrNull() ?: 55,
                        maxConns.trim().toIntOrNull() ?: 0,
                        skipTls,
                    )
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
            ) {
                Text(stringResource(R.string.save), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = colors.textSecondary)
            }
        },
    )
}

@Composable
private fun TuningNumberField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    val colors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = colors.textSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = { if (it.all(Char::isDigit) && it.length <= 4) onValueChange(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            placeholder = { Text(placeholder, color = colors.textMuted) },
        )
    }
}

@Composable
internal fun SniCheckDialog(
    isProbing: Boolean,
    results: List<SniProbeResult>,
    onRetry: () -> Unit,
    onSelectSni: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val working = remember(results) { results.filter { it.ok } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.sni_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isProbing) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = colors.accent,
                            modifier = Modifier.size(34.dp),
                            strokeWidth = 3.dp,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.sni_probing),
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else if (results.isEmpty()) {
                    Text(
                        text = stringResource(R.string.sni_empty),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.background)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.sni_summary, working.size, results.size),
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
                                        text = item.host,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = colors.textPrimary,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (item.ok && item.latencyMs != null) "${item.latencyMs} мс" else item.detail,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (item.ok) colors.statusGreen else colors.textSecondary,
                                            fontSize = 11.sp,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (item.ok) {
                                    OutlinedButton(
                                        onClick = { onSelectSni(item.host) },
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
                enabled = !isProbing,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
            ) {
                Text(stringResource(R.string.diagnostics_retry), color = Color.White)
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
internal fun AutoTuneDialog(
    isRunning: Boolean,
    report: AutoTuneReport?,
    onRetry: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.autotune_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isRunning) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = colors.accent,
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp,
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = stringResource(R.string.autotune_running),
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else if (report == null) {
                    Text(
                        text = stringResource(R.string.autotune_intro),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else if (!report.ok) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.statusRed.copy(alpha = 0.14f))
                            .padding(12.dp),
                    ) {
                        Text(
                            text = report.summary,
                            color = colors.statusRed,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.background)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.autotune_found_title),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = colors.statusGreen,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        AutoTuneRow(stringResource(R.string.autotune_label_domain), report.bestDomain)
                        AutoTuneRow(
                            stringResource(R.string.autotune_label_transport),
                            if (report.cfNoTls) "WS (порт 80)" else "TLS (порт 443)",
                        )
                        AutoTuneRow(
                            stringResource(R.string.autotune_label_cf_pool),
                            report.cfIpsCsv.ifBlank { "Авто DNS" },
                        )
                        AutoTuneRow(stringResource(R.string.autotune_label_rtt), "${report.bestRttMs} мс")
                        AutoTuneRow(
                            stringResource(R.string.autotune_label_speed),
                            if (report.throttled) "~${report.speedKbps} КБ/с (шейпинг)" else "~${report.speedKbps} КБ/с",
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!isRunning && report?.ok == true) {
                Button(
                    onClick = onApply,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.statusGreen),
                ) {
                    Text(stringResource(R.string.autotune_apply_btn), color = Color.White)
                }
            } else {
                Button(
                    onClick = onRetry,
                    enabled = !isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(stringResource(R.string.diagnostics_retry), color = Color.White)
                }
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
private fun AutoTuneRow(label: String, value: String) {
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(color = colors.textMuted, fontSize = 11.sp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                color = colors.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
