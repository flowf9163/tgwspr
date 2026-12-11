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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.f1ndle.tgwsproxy.WhitelistUiState

@Composable
fun WhitelistHomeCard(
    state: WhitelistUiState,
    onToggleFreeVless: (Boolean) -> Unit,
    onToggleWhitelist: (Boolean) -> Unit,
    onToggleDirectVpn: (Boolean) -> Unit,
    onOpenBot: () -> Unit,
    onOpenCodeDialog: () -> Unit,
    onRefreshStatus: () -> Unit,
    onOpenAquaVpn: () -> Unit,
) {
    val colors = LocalAppColors.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // Header row: status dot + title + "Только Telegram" pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when {
                        state.anyVlessActiveNow -> colors.statusGreen
                        state.hasSubscription && state.enabled && !state.onMobileNetwork -> Color(0xFFF59E0B)
                        state.hasSubscription -> colors.accent
                        state.isExpired -> colors.statusRed
                        else -> colors.textMuted
                    }
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "VLESS-обход Telegram",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                        ),
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "Только Telegram",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 1. Free Direct VLESS toggle (available to everyone, Wi-Fi & Mobile, no white-lists)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.background)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Бесплатный VLESS (Wi-Fi и моб. сеть)",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                        ),
                    )
                    Spacer(Modifier.height(2.dp))
                    val (freeSubtitle, freeColor) = when {
                        state.freeVlessActiveNow ->
                            "Активен сейчас · прямой канал без белых списков" to colors.statusGreen
                        state.freeVlessEnabled && state.tunnelActiveNow ->
                            "Включён · на моб. сети приоритет у белых списков" to Color(0xFFF59E0B)
                        else ->
                            "Бесплатный обход через XHTTP (без белых списков)" to colors.textSecondary
                    }
                    Text(
                        text = freeSubtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = freeColor,
                            fontWeight = if (state.freeVlessActiveNow) FontWeight.Medium else FontWeight.Normal,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        ),
                    )
                }

                Switch(
                    checked = state.freeVlessEnabled,
                    onCheckedChange = onToggleFreeVless,
                    enabled = !state.isBusy,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = if (state.freeVlessActiveNow) colors.statusGreen else colors.accent,
                    ),
                )
            }

            Spacer(Modifier.height(10.dp))

            // 2. Direct per-app Telegram bypass toggle (available to EVERYONE: Free VLESS & Paid Whitelist)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.background)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Прямой обход Telegram (без прокси)",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                        ),
                    )
                    Spacer(Modifier.height(2.dp))
                    val directSubtitle = when {
                        state.directVpnRunning && state.tunnelActiveNow ->
                            "Работает напрямую · белые списки (моб. сеть)"
                        state.directVpnRunning && state.freeVlessActiveNow ->
                            "Работает напрямую · бесплатный VLESS (прокси можно выключить)"
                        state.directVpnRunning ->
                            "Запущен · перехватывает только Telegram"
                        else ->
                            "Работает напрямую для Telegram без настройки прокси в TG"
                    }
                    Text(
                        text = directSubtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (state.directVpnRunning) colors.statusGreen else colors.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        ),
                    )
                }

                Switch(
                    checked = state.directVpnRunning,
                    onCheckedChange = onToggleDirectVpn,
                    enabled = !state.isBusy,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = colors.statusGreen,
                    ),
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = colors.textMuted.copy(alpha = 0.22f))
            Spacer(Modifier.height(12.dp))

            // 3. Paid Whitelist Bypass section (strictly mobile cellular only)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Обход белых списков",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                    ),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "Только моб. сеть",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                        ),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (state.hasSubscription && !state.isExpired) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.background)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        val title = if (state.isTrial) {
                            "Пробный доступ · до ${state.formattedExpiry()} МСК"
                        } else {
                            "Подписка · до ${state.formattedExpiry()} МСК"
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary,
                                fontSize = 13.sp,
                            ),
                        )
                        Spacer(Modifier.height(3.dp))
                        val (liveLabel, liveColor) = when {
                            !state.enabled ->
                                "Выключен · используется обычный режим" to colors.textSecondary
                            state.tunnelActiveNow ->
                                "Активен сейчас · мобильная сеть (белые списки)" to colors.statusGreen
                            else ->
                                "На Wi-Fi на паузе · работает только на моб. сети" to Color(0xFFF59E0B)
                        }
                        Text(
                            text = liveLabel,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = liveColor,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                            ),
                        )
                    }

                    Switch(
                        checked = state.enabled,
                        onCheckedChange = onToggleWhitelist,
                        enabled = !state.isBusy,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = if (state.tunnelActiveNow) colors.statusGreen else colors.accent,
                        ),
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenBot,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = "Продлить",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accent,
                        )
                    }
                    OutlinedButton(
                        onClick = onRefreshStatus,
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = colors.accent,
                            )
                        } else {
                            Text(
                                text = "Проверить",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenCodeDialog,
                        modifier = Modifier
                            .weight(0.8f)
                            .height(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = "Код",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textSecondary,
                        )
                    }
                }
            } else {
                Text(
                    text = if (state.isExpired) {
                        "Срок действия подписки истёк. Продлите доступ в @tgwsbsbot, чтобы снова обходить мобильные белые списки."
                    } else {
                        "Выделенный канал для обхода мобильных белых списков в РФ (только мобильный интернет). 1 день бесплатно, далее от 49 ₽/мес."
                    },
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = if (state.isExpired) colors.statusRed else colors.textSecondary,
                        lineHeight = 18.sp,
                        fontSize = 12.sp,
                    ),
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onOpenBot,
                        modifier = Modifier
                            .weight(1.3f)
                            .height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = if (state.isExpired) "Продлить в боте" else "Подключить · 49 ₽",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenCodeDialog,
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        if (state.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.accent,
                            )
                        } else {
                            Text(
                                text = "Ввести код",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = colors.statusRed,
                        fontSize = 12.sp,
                    ),
                )
            } else if (!state.statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = state.statusMessage,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = colors.statusGreen,
                        fontSize = 12.sp,
                    ),
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = colors.textMuted.copy(alpha = 0.22f))
            Spacer(Modifier.height(10.dp))

            // AquaVPN full-internet upsell footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenAquaVpn() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Нужен весь интернет (YouTube, сайты)?",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        ),
                    )
                    Text(
                        text = "AquaVPN (@AquaVPNRobot) — 7 дней бесплатно",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = colors.accent,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                        ),
                    )
                }
                Text(
                    text = "→",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = colors.accent,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }
    }
}

@Composable
fun WhitelistCodeDialog(
    isBusy: Boolean,
    errorMessage: String?,
    onActivate: (String) -> Unit,
    onOpenBot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = colors.surface,
        title = {
            Text(
                text = "Активация подписки",
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Введите код, выданный ботом @tgwsbsbot (например, TGWS-XXXX-XXXX или TRIAL-XXXX-XXXX).",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = colors.textSecondary,
                        lineHeight = 18.sp,
                    ),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(32) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !isBusy,
                    placeholder = {
                        Text(
                            text = "TGWS-XXXX-XXXX",
                            fontFamily = FontFamily.Monospace,
                            color = colors.textMuted,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        color = colors.textPrimary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                )
                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = colors.statusRed,
                        ),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Нет кода? Получите 1 день бесплатно в @tgwsbsbot →",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = colors.accent,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = Modifier.clickable { onOpenBot() },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onActivate(code) },
                enabled = !isBusy && code.trim().length >= 4,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = Color.White,
                ),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                } else {
                    Text("Активировать")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
            ) {
                Text("Отмена", color = colors.textSecondary)
            }
        },
    )
}
