package com.f1ndle.tgwsproxy.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.f1ndle.tgwsproxy.NetworkUtils
import com.f1ndle.tgwsproxy.ProbeResult
import com.f1ndle.tgwsproxy.ProxyConfigData
import com.f1ndle.tgwsproxy.ProxyPreset
import com.f1ndle.tgwsproxy.ProxyStatsData
import com.f1ndle.tgwsproxy.QrCodeGenerator
import com.f1ndle.tgwsproxy.R
import com.f1ndle.tgwsproxy.SpeedSample
import com.f1ndle.tgwsproxy.SpeedTestReport
import kotlinx.coroutines.delay

@Composable
internal fun LiveTelemetryBlock(
    stats: ProxyStatsData,
    speedHistory: List<SpeedSample>,
    lanSharing: Boolean,
    onReconnect: () -> Unit,
    onResetCounters: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenLanQr: () -> Unit,
) {
    val colors = LocalAppColors.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(stats.startedAtMs) {
        if (stats.startedAtMs > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.background)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Active route + uptime header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (stats.lastRoute.isNotBlank()) colors.statusGreen else colors.accent,
                        ),
                )
                Spacer(Modifier.width(8.dp))
                val routeText = when {
                    stats.lastRoute.isNotBlank() && stats.lastDomain.isNotBlank() ->
                        "${stats.lastRoute} · ${stats.lastDomain}"
                    stats.lastRoute.isNotBlank() -> stats.lastRoute
                    else -> stringResource(R.string.stats_route_waiting)
                }
                Text(
                    text = routeText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = NetworkUtils.formatUptime(stats.startedAtMs, nowMs),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = colors.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    ),
                )
                if (stats.bytesUp > 0L || stats.bytesDown > 0L) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.stats_reset_counters),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = colors.accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        modifier = Modifier.clickable(onClick = onResetCounters),
                    )
                }
            }
        }

        // Mini real-time speed sparkline (last 60s)
        if (speedHistory.size >= 2) {
            SpeedSparklineCard(
                history = speedHistory,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 3 metrics: Upload / Download / Connections
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TelemetryMetricCell(
                label = stringResource(R.string.stats_upload),
                value = "↑ ${NetworkUtils.formatBytes(stats.bytesUp)}",
                subValue = NetworkUtils.formatSpeed(stats.speedUpBps),
                modifier = Modifier.weight(1f),
            )
            TelemetryMetricCell(
                label = stringResource(R.string.stats_download),
                value = "↓ ${NetworkUtils.formatBytes(stats.bytesDown)}",
                subValue = NetworkUtils.formatSpeed(stats.speedDownBps),
                modifier = Modifier.weight(1f),
            )
            TelemetryMetricCell(
                label = stringResource(R.string.stats_connections),
                value = "${stats.activeConnections}",
                subValue = "всего ${stats.totalConnections}",
                modifier = Modifier.weight(0.85f),
            )
        }

        // Quick inline action pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onReconnect,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_reconnect),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onOpenDiagnostics,
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_diagnostics),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (lanSharing) {
                OutlinedButton(
                    onClick = onOpenLanQr,
                    modifier = Modifier.height(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = "QR",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedSparklineCard(
    history: List<SpeedSample>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val peakBps = remember(history) {
        history.maxOfOrNull { maxOf(it.downBps, it.upBps) }?.coerceAtLeast(1024L) ?: 1024L
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.stats_speed_graph_title),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = colors.textMuted,
                    fontSize = 10.sp,
                ),
            )
            Text(
                text = "пик ${NetworkUtils.formatSpeed(peakBps)}",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = colors.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
            )
        }
        Spacer(Modifier.height(4.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
        ) {
            val count = history.size
            if (count < 2) return@Canvas
            val w = size.width
            val h = size.height
            val stepX = w / (count - 1).coerceAtLeast(1)

            // Subtle baseline
            drawLine(
                color = colors.textMuted.copy(alpha = 0.2f),
                start = Offset(0f, h - 1f),
                end = Offset(w, h - 1f),
                strokeWidth = 1f,
            )

            // Download line + fill (accent)
            val downLine = Path()
            val downFill = Path()
            history.forEachIndexed { idx, sample ->
                val x = idx * stepX
                val ratio = (sample.downBps.toFloat() / peakBps.toFloat()).coerceIn(0f, 1f)
                val y = h - 2f - ratio * (h - 4f)
                if (idx == 0) {
                    downLine.moveTo(x, y)
                    downFill.moveTo(x, h)
                    downFill.lineTo(x, y)
                } else {
                    downLine.lineTo(x, y)
                    downFill.lineTo(x, y)
                }
            }
            downFill.lineTo(w, h)
            downFill.close()

            drawPath(
                path = downFill,
                brush = Brush.verticalGradient(
                    colors = listOf(colors.accent.copy(alpha = 0.28f), Color.Transparent),
                ),
            )
            drawPath(
                path = downLine,
                color = colors.accent,
                style = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            // Upload line (green)
            val upLine = Path()
            history.forEachIndexed { idx, sample ->
                val x = idx * stepX
                val ratio = (sample.upBps.toFloat() / peakBps.toFloat()).coerceIn(0f, 1f)
                val y = h - 2f - ratio * (h - 4f)
                if (idx == 0) upLine.moveTo(x, y) else upLine.lineTo(x, y)
            }
            drawPath(
                path = upLine,
                color = colors.statusGreen.copy(alpha = 0.85f),
                style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
private fun TelemetryMetricCell(
    label: String,
    value: String,
    subValue: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = colors.textMuted,
                fontSize = 10.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subValue,
            style = MaterialTheme.typography.labelSmall.copy(
                color = colors.textSecondary,
                fontSize = 10.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PresetsSection(
    activePreset: ProxyPreset?,
    onSelectPreset: (ProxyPreset) -> Unit,
) {
    val colors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.section_presets),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                color = colors.accent,
                letterSpacing = 1.sp,
                fontSize = 12.sp,
            ),
            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PresetChipCard(
                iconRes = R.drawable.ic_preset_mobile,
                title = stringResource(R.string.preset_mobile_title),
                desc = stringResource(R.string.preset_mobile_desc),
                selected = activePreset == ProxyPreset.MOBILE,
                onClick = { onSelectPreset(ProxyPreset.MOBILE) },
                modifier = Modifier.weight(1f),
            )
            PresetChipCard(
                iconRes = R.drawable.ic_preset_wifi,
                title = stringResource(R.string.preset_wifi_title),
                desc = stringResource(R.string.preset_wifi_desc),
                selected = activePreset == ProxyPreset.WIFI,
                onClick = { onSelectPreset(ProxyPreset.WIFI) },
                modifier = Modifier.weight(1f),
            )
            PresetChipCard(
                iconRes = R.drawable.ic_preset_shield,
                title = stringResource(R.string.preset_dpi_title),
                desc = stringResource(R.string.preset_dpi_desc),
                selected = activePreset == ProxyPreset.HARD_DPI,
                onClick = { onSelectPreset(ProxyPreset.HARD_DPI) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PresetChipCard(
    iconRes: Int,
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) colors.accent.copy(alpha = 0.16f) else colors.surface,
        ),
        border = if (selected) BorderStroke(1.5.dp, colors.accent) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (selected) colors.accent else colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    color = if (selected) colors.accent else colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DiagnosticsDialog(
    isRunning: Boolean,
    results: List<ProbeResult>,
    isRunningSpeedTest: Boolean,
    speedTestReport: SpeedTestReport?,
    onRunSpeedTest: () -> Unit,
    onOpenCfScanner: () -> Unit,
    onRetry: () -> Unit,
    onSelectDomain: (String) -> Unit,
    onAutoSelectBest: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    val dcResults = remember(results) { results.filter { it.kind == "dc" } }
    val nodeResults = remember(results) { results.filter { it.kind != "dc" } }
    val fastestCf = remember(nodeResults) { nodeResults.firstOrNull { it.ok && it.kind == "cf" } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.diagnostics_dialog_title),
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
                            text = stringResource(R.string.diagnostics_running),
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else if (results.isEmpty()) {
                    Text(
                        text = stringResource(R.string.diagnostics_empty),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    if (dcResults.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.diagnostics_dc_header),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.textSecondary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.sp,
                            ),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            dcResults.forEach { dc ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (dc.ok) colors.statusGreen.copy(alpha = 0.14f)
                                            else colors.statusRed.copy(alpha = 0.14f),
                                        )
                                        .padding(vertical = 6.dp, horizontal = 3.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = dc.target,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (dc.ok) colors.statusGreen else colors.statusRed,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.sp,
                                        ),
                                        maxLines = 1,
                                    )
                                    Text(
                                        text = if (dc.ok && dc.latencyMs != null) "${dc.latencyMs}ms" else "FAIL",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (dc.ok) colors.textPrimary else colors.statusRed,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                        ),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    if (fastestCf != null && fastestCf.latencyMs != null) {
                        Button(
                            onClick = onAutoSelectBest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.statusGreen),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.diagnostics_auto_best,
                                    fastestCf.target,
                                    fastestCf.latencyMs,
                                ),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    val okCount = nodeResults.count { it.ok }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.background)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.diagnostics_summary, okCount, nodeResults.size),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = if (okCount > 0) colors.statusGreen else colors.statusRed,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(nodeResults) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.background)
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(if (item.ok) colors.statusGreen else colors.statusRed),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val badge = when (item.kind) {
                                            "cf" -> "CF"
                                            "worker" -> "Worker"
                                            "mtproto" -> "MTProto"
                                            else -> "ERR"
                                        }
                                        Text(
                                            text = badge,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = colors.accent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp,
                                            ),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = item.target,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = colors.textPrimary,
                                                fontWeight = FontWeight.Medium,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = if (item.ok && item.latencyMs != null) {
                                            "${item.latencyMs} мс"
                                        } else {
                                            item.detail
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (item.ok) colors.statusGreen else colors.textSecondary,
                                            fontSize = 11.sp,
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (item.ok && item.kind == "cf") {
                                    Spacer(Modifier.width(6.dp))
                                    OutlinedButton(
                                        onClick = { onSelectDomain(item.target) },
                                        modifier = Modifier.height(30.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.diagnostics_use_domain),
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Speed / DPI-Shaping Test Strip
                if (isRunningSpeedTest) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.background)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = colors.accent,
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.speed_test_running),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                            ),
                        )
                    }
                } else if (speedTestReport != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (speedTestReport.ok && !speedTestReport.throttled) {
                                    colors.statusGreen.copy(alpha = 0.14f)
                                } else {
                                    colors.statusRed.copy(alpha = 0.14f)
                                },
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (speedTestReport.ok) {
                                stringResource(
                                    R.string.speed_test_ok_header,
                                    speedTestReport.speedKbps,
                                    speedTestReport.rttMs,
                                )
                            } else {
                                speedTestReport.detail
                            },
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = if (speedTestReport.ok && !speedTestReport.throttled) colors.statusGreen else colors.statusRed,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                            ),
                        )
                        if (speedTestReport.ok) {
                            Text(
                                text = if (speedTestReport.throttled) {
                                    stringResource(R.string.speed_test_throttled_warn)
                                } else {
                                    stringResource(R.string.speed_test_clean_ok)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = colors.textSecondary,
                                    fontSize = 10.sp,
                                ),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = onRunSpeedTest,
                        enabled = !isRunningSpeedTest,
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.speed_test_btn),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenCfScanner()
                        },
                        modifier = Modifier.height(34.dp),
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.quick_tools_scanner),
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onRetry,
                enabled = !isRunning,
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
internal fun LanQrDialog(
    config: ProxyConfigData,
    lanIp: String?,
    onRefreshIp: () -> Unit,
    onAddExtraSecret: () -> Unit,
    onRemoveExtraSecret: (String) -> Unit,
    onCopyLink: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var useSocks5 by remember { mutableStateOf(config.connectionMode == "socks5") }
    val allSecrets = remember(config.secret, config.extraSecrets) {
        buildList {
            add(config.secret)
            config.extraSecretsList().forEach { extra ->
                if (extra != config.secret) add(extra)
            }
        }
    }
    var selectedSecretIdx by remember(allSecrets.size) { mutableStateOf(0) }
    val safeIdx = selectedSecretIdx.coerceIn(0, (allSecrets.size - 1).coerceAtLeast(0))
    val activeSecret = allSecrets.getOrElse(safeIdx) { config.secret }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.lan_qr_dialog_title),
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
                if (!config.lanSharing) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.statusRed.copy(alpha = 0.14f))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lan_qr_enable_warning),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = colors.statusRed,
                                fontSize = 12.sp,
                            ),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (lanIp == null) {
                    Text(
                        text = stringResource(R.string.lan_qr_no_ip_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onRefreshIp,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(stringResource(R.string.lan_qr_refresh_ip))
                    }
                } else {
                    // Toggle MTProto vs SOCKS5 QR
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { useSocks5 = false },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (!useSocks5) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                            ),
                        ) {
                            Text(
                                text = "MTProto",
                                fontSize = 12.sp,
                                fontWeight = if (!useSocks5) FontWeight.Bold else FontWeight.Normal,
                                color = if (!useSocks5) colors.accent else colors.textPrimary,
                            )
                        }
                        OutlinedButton(
                            onClick = { useSocks5 = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (useSocks5) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                            ),
                        ) {
                            Text(
                                text = "SOCKS5",
                                fontSize = 12.sp,
                                fontWeight = if (useSocks5) FontWeight.Bold else FontWeight.Normal,
                                color = if (useSocks5) colors.accent else colors.textPrimary,
                            )
                        }
                    }

                    if (!useSocks5) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.lan_qr_devices_label),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            allSecrets.forEachIndexed { idx, _ ->
                                val isSel = idx == safeIdx
                                OutlinedButton(
                                    onClick = { selectedSecretIdx = idx },
                                    modifier = Modifier.height(30.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (isSel) colors.accent.copy(alpha = 0.18f) else Color.Transparent,
                                    ),
                                ) {
                                    Text(
                                        text = if (idx == 0) {
                                            stringResource(R.string.lan_qr_device_primary)
                                        } else {
                                            stringResource(R.string.lan_qr_device_extra, idx + 1)
                                        },
                                        fontSize = 11.sp,
                                        color = if (isSel) colors.accent else colors.textPrimary,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                            if (allSecrets.size < 6) {
                                OutlinedButton(
                                    onClick = onAddExtraSecret,
                                    modifier = Modifier.height(30.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.lan_qr_add_device),
                                        fontSize = 11.sp,
                                        color = colors.accent,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val link = if (useSocks5) {
                        config.expectedSocks5LinkForHost(lanIp)
                    } else {
                        config.expectedTgLinkForHostAndSecret(lanIp, activeSecret)
                    }
                    val qrBitmap = remember(link) { QrCodeGenerator.generate(link, 512) }

                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .border(1.dp, colors.buttonBackground, RoundedCornerShape(16.dp))
                                .padding(12.dp),
                        ) {
                            Image(
                                bitmap = qrBitmap,
                                contentDescription = "QR",
                                modifier = Modifier.size(210.dp),
                                contentScale = ContentScale.Fit,
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "$lanIp:${config.port}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = colors.accent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        ),
                    )

                    Spacer(Modifier.height(8.dp))

                    SelectionContainer {
                        Text(
                            text = link,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.textSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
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
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onCopyLink(link) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(stringResource(R.string.lan_qr_copy_link), fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onRefreshIp,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_refresh),
                                contentDescription = stringResource(R.string.lan_qr_refresh_ip),
                                tint = colors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    if (!useSocks5 && safeIdx > 0) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                onRemoveExtraSecret(activeSecret)
                                selectedSecretIdx = 0
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.lan_qr_remove_device),
                                color = colors.statusRed,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
            ) {
                Text(stringResource(R.string.update_ok), color = Color.White)
            }
        },
    )
}

@Composable
internal fun FrontingDomainDialog(
    currentValue: String,
    onOpenSniChecker: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var input by remember { mutableStateOf(currentValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.fronting_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.fronting_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("sprinthost.ru", color = colors.textMuted) },
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { input = "sprinthost.ru" },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text("sprinthost.ru", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { input = "" },
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(stringResource(R.string.action_clear), fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        onDismiss()
                        onOpenSniChecker()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.buttonBackground),
                ) {
                    Text(
                        text = stringResource(R.string.sni_check_btn),
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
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
internal fun UpstreamMtprotoDialog(
    currentValue: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var input by remember { mutableStateOf(currentValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.upstream_mtproto_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.upstream_mtproto_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    placeholder = { Text("host:443:ee... или tg://proxy?...", color = colors.textMuted) },
                )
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
internal fun OutboundProxyDialog(
    currentValue: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAppColors.current
    var input by remember { mutableStateOf(currentValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.outbound_proxy_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.outbound_proxy_dialog_hint),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("socks5://127.0.0.1:1080", color = colors.textMuted) },
                )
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
