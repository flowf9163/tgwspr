package com.f1ndle.tgwsproxy.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.f1ndle.tgwsproxy.BatteryOptimizationHelper
import com.f1ndle.tgwsproxy.ConfigShareHelper
import com.f1ndle.tgwsproxy.ImportedConfig
import com.f1ndle.tgwsproxy.ProxyConfigData
import com.f1ndle.tgwsproxy.QrCodeGenerator
import com.f1ndle.tgwsproxy.R
import com.f1ndle.tgwsproxy.TelegramClientApp

@Composable
internal fun DohDialog(
    currentMode: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val presets = listOf(
        "off" to stringResource(R.string.setting_doh_off),
        "cloudflare" to "Cloudflare (1.1.1.1)",
        "google" to "Google (8.8.8.8)",
        "quad9" to "Quad9 (9.9.9.9)",
        "adguard" to "AdGuard (94.140.14.14)",
    )
    val normalized = currentMode.ifBlank { "off" }
    val isPreset = presets.any { it.first.equals(normalized, ignoreCase = true) }
    var selected by remember { mutableStateOf(if (isPreset) normalized.lowercase() else "custom") }
    var customUrl by remember { mutableStateOf(if (!isPreset) normalized else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.doh_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.doh_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                presets.forEach { (key, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selected = key }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected == key,
                            onClick = { selected = key },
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
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.doh_custom_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = {
                        customUrl = it
                        if (it.isNotBlank()) selected = "custom"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("https://dns.example.com/dns-query", color = colors.textMuted) },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val value = if (selected == "custom") customUrl.trim().ifBlank { "off" } else selected
                    onSave(value)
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
internal fun CfIpDialog(
    currentValue: String,
    remoteIps: List<String>,
    onOpenScanner: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var input by remember { mutableStateOf(currentValue) }
    val presets = remember(remoteIps) {
        if (remoteIps.isNotEmpty()) remoteIps.take(4)
        else listOf("104.16.132.229", "172.67.74.226", "162.159.135.42")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.cf_ip_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.cf_ip_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("104.16.132.229", color = colors.textMuted) },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.take(3).forEach { ip ->
                        OutlinedButton(
                            onClick = { input = ip },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        ) {
                            Text(ip.substringBeforeLast("."), fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        onDismiss()
                        onOpenScanner()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.buttonBackground),
                ) {
                    Text(
                        text = stringResource(R.string.cf_ip_open_scanner),
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (input.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { input = "" },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(stringResource(R.string.action_clear), fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(input.trim())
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
internal fun ConfigShareImportDialog(
    config: ProxyConfigData,
    onCopyLink: () -> Unit,
    onShareLink: () -> Unit,
    onCopyJson: () -> Unit,
    onTryImport: (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var showImportTab by remember { mutableStateOf(false) }
    var importInput by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf(false) }

    val shareUri = remember(config) { ConfigShareHelper.exportToUri(config) }
    val qrBitmap = remember(shareUri) { QrCodeGenerator.generate(shareUri, 512) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.config_share_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { showImportTab = false },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (!showImportTab) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.config_share_tab_export),
                            fontSize = 12.sp,
                            fontWeight = if (!showImportTab) FontWeight.Bold else FontWeight.Normal,
                            color = if (!showImportTab) colors.accent else colors.textPrimary,
                        )
                    }
                    OutlinedButton(
                        onClick = { showImportTab = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (showImportTab) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.config_share_tab_import),
                            fontSize = 12.sp,
                            fontWeight = if (showImportTab) FontWeight.Bold else FontWeight.Normal,
                            color = if (showImportTab) colors.accent else colors.textPrimary,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (!showImportTab) {
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .border(1.dp, colors.buttonBackground, RoundedCornerShape(16.dp))
                                .padding(10.dp),
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = "Config QR",
                                modifier = Modifier.size(190.dp),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    SelectionContainer {
                        Text(
                            text = shareUri,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.textSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.background)
                                .padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(
                            onClick = onCopyLink,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.config_share_copy_link),
                                color = Color.White,
                                fontSize = 11.sp,
                            )
                        }
                        OutlinedButton(
                            onClick = onShareLink,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Text(stringResource(R.string.logs_share), fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = onCopyJson,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Text(stringResource(R.string.config_share_copy_json), fontSize = 11.sp)
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.config_share_paste_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = {
                            importInput = it
                            importError = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        isError = importError,
                        placeholder = { Text("tgws://config?v=1&...", color = colors.textMuted) },
                    )
                    if (importError) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.config_share_invalid_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val ok = onTryImport(importInput)
                            if (!ok) importError = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    ) {
                        Text(stringResource(R.string.config_share_apply_import), color = Color.White)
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
internal fun ConfirmImportDialog(
    imported: ImportedConfig,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val summary = remember(imported) { ConfigShareHelper.summarize(imported) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.config_import_confirm_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = summary,
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
            ) {
                Text(stringResource(R.string.config_import_confirm_apply), color = Color.White)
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
internal fun TelegramClientPickerDialog(
    clients: List<TelegramClientApp>,
    onSelectClient: (String) -> Unit,
    onCopyLink: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.tg_picker_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                clients.forEach { client ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.background)
                            .clickable { onSelectClient(client.packageName) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Column {
                            Text(
                                text = client.label,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                            Text(
                                text = client.packageName,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = colors.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onCopyLink,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.tg_picker_copy_link), fontSize = 12.sp)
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
internal fun BatteryGuideDialog(
    isUnrestricted: Boolean,
    onRequestIgnore: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val oemGuide = remember { BatteryOptimizationHelper.detectOemGuide() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.battery_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isUnrestricted) colors.statusGreen.copy(alpha = 0.15f)
                            else colors.statusRed.copy(alpha = 0.15f),
                        )
                        .padding(10.dp),
                ) {
                    Text(
                        text = if (isUnrestricted) {
                            stringResource(R.string.battery_status_ok)
                        } else {
                            stringResource(R.string.battery_status_restricted)
                        },
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = if (isUnrestricted) colors.statusGreen else colors.statusRed,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.battery_oem_header, oemGuide.vendorName),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = oemGuide.steps,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = colors.textSecondary,
                        lineHeight = 19.sp,
                    ),
                )

                Spacer(Modifier.height(14.dp))

                if (!isUnrestricted) {
                    Button(
                        onClick = onRequestIgnore,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                    ) {
                        Text(stringResource(R.string.battery_request_btn), color = Color.White, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                }

                OutlinedButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(stringResource(R.string.battery_open_app_settings), fontSize = 12.sp)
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
internal fun ResetDefaultsDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.reset_defaults_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.reset_defaults_dialog_desc),
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = colors.statusRed),
            ) {
                Text(stringResource(R.string.reset_defaults_confirm), color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = colors.textSecondary)
            }
        },
    )
}
