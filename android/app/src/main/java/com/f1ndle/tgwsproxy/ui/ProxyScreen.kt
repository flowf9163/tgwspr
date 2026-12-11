package com.f1ndle.tgwsproxy.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.f1ndle.tgwsproxy.ProxyViewModel
import com.f1ndle.tgwsproxy.R
import com.f1ndle.tgwsproxy.UpdateUiState
import com.f1ndle.tgwsproxy.UpdateViewModel
import com.f1ndle.tgwsproxy.news.NewsPost

data class AppColors(
    val background: Color,
    val surface: Color,
    val buttonBackground: Color,
    val powerButtonInactive: Color,
    val powerButtonActive: Color,
    val powerIconInactive: Color,
    val powerIconActive: Color,
    val accent: Color,
    val statusRed: Color,
    val statusGreen: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val updateBannerBackground: Color,
    val switchUncheckedTrack: Color,
    val switchUncheckedThumb: Color,
    val logBackground: Color,
    val logTextColor: Color,
    val isDark: Boolean,
)

val DarkAppColors = AppColors(
    background = Color(0xFF101014),
    surface = Color(0xFF1A1A22),
    buttonBackground = Color(0xFF262632),
    powerButtonInactive = Color(0xFF2B2A34),
    powerButtonActive = Color(0xFF324468),
    powerIconInactive = Color(0xFFC4C4CD),
    powerIconActive = Color(0xFF5E9CFF),
    accent = Color(0xFF5E9CFF),
    statusRed = Color(0xFFE55755),
    statusGreen = Color(0xFF4CAF50),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF90909A),
    textMuted = Color(0xFF70707A),
    updateBannerBackground = Color(0xFF1B2B4A),
    switchUncheckedTrack = Color(0xFF32323D),
    switchUncheckedThumb = Color(0xFF8E8E98),
    logBackground = Color(0xFF101014),
    logTextColor = Color(0xFFC0C0C8),
    isDark = true,
)

val LightAppColors = AppColors(
    background = Color(0xFFF2F3F7),
    surface = Color(0xFFFFFFFF),
    buttonBackground = Color(0xFFE6E9F2),
    powerButtonInactive = Color(0xFFE4E7F0),
    powerButtonActive = Color(0xFFD6E4FF),
    powerIconInactive = Color(0xFF7E8494),
    powerIconActive = Color(0xFF1D72F2),
    accent = Color(0xFF1D72F2),
    statusRed = Color(0xFFE53935),
    statusGreen = Color(0xFF2E7D32),
    textPrimary = Color(0xFF141419),
    textSecondary = Color(0xFF63636E),
    textMuted = Color(0xFF8E8E98),
    updateBannerBackground = Color(0xFFE2EDFE),
    switchUncheckedTrack = Color(0xFFDCDCE2),
    switchUncheckedThumb = Color(0xFF8E8E98),
    logBackground = Color(0xFFEBECEF),
    logTextColor = Color(0xFF282830),
    isDark = false,
)

val AmoledAppColors = AppColors(
    background = Color(0xFF000000),
    surface = Color(0xFF0D0D12),
    buttonBackground = Color(0xFF191922),
    powerButtonInactive = Color(0xFF1C1C24),
    powerButtonActive = Color(0xFF1F3358),
    powerIconInactive = Color(0xFFC4C4CD),
    powerIconActive = Color(0xFF5E9CFF),
    accent = Color(0xFF5E9CFF),
    statusRed = Color(0xFFE55755),
    statusGreen = Color(0xFF4CAF50),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF8E8E98),
    textMuted = Color(0xFF666670),
    updateBannerBackground = Color(0xFF12213B),
    switchUncheckedTrack = Color(0xFF282832),
    switchUncheckedThumb = Color(0xFF8E8E98),
    logBackground = Color(0xFF000000),
    logTextColor = Color(0xFFC0C0C8),
    isDark = true,
)

val LocalAppColors = staticCompositionLocalOf { DarkAppColors }
private val LocalSettingsSearchQuery = staticCompositionLocalOf { "" }

@Composable
fun TgWsTheme(
    themeMode: String = "dark",
    accentColor: String = "blue",
    content: @Composable () -> Unit,
) {
    val isSystemDark = isSystemInDarkTheme()
    val baseColors = when (themeMode) {
        "light" -> LightAppColors
        "amoled" -> AmoledAppColors
        "dark" -> DarkAppColors
        else -> if (isSystemDark) DarkAppColors else LightAppColors
    }
    val isDark = baseColors.isDark
    val context = LocalContext.current
    val resolvedAccent = when (accentColor) {
        "emerald" -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
        "purple" -> if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED)
        "amber" -> if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
        "graphite" -> if (isDark) Color(0xFF94A3B8) else Color(0xFF475569)
        "dynamic" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (isDark) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
        } else {
            baseColors.accent
        }
        else -> baseColors.accent
    }
    val appColors = baseColors.copy(
        accent = resolvedAccent,
        powerIconActive = resolvedAccent,
        powerButtonActive = resolvedAccent.copy(alpha = if (isDark) 0.24f else 0.18f),
    )
    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = appColors.accent,
            background = appColors.background,
            surface = appColors.surface,
            onBackground = appColors.textPrimary,
            onSurface = appColors.textPrimary,
        )
    } else {
        lightColorScheme(
            primary = appColors.accent,
            background = appColors.background,
            surface = appColors.surface,
            onBackground = appColors.textPrimary,
            onSurface = appColors.textPrimary,
        )
    }

    CompositionLocalProvider(LocalAppColors provides appColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyScreen(viewModel: ProxyViewModel, updateViewModel: UpdateViewModel) {
    val colors = LocalAppColors.current

    val config by viewModel.config.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val pausedByVpn by viewModel.pausedByVpn.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val speedHistory by viewModel.speedHistory.collectAsStateWithLifecycle()
    val showLogsSheet by viewModel.showLogsSheet.collectAsStateWithLifecycle()
    val showDomainDialog by viewModel.showDomainDialog.collectAsStateWithLifecycle()
    val showThemeDialog by viewModel.showThemeDialog.collectAsStateWithLifecycle()
    val showPortDialog by viewModel.showPortDialog.collectAsStateWithLifecycle()
    val showModeDialog by viewModel.showModeDialog.collectAsStateWithLifecycle()
    val showFaketlsDialog by viewModel.showFaketlsDialog.collectAsStateWithLifecycle()
    val showSecretDialog by viewModel.showSecretDialog.collectAsStateWithLifecycle()
    val showWorkerDialog by viewModel.showWorkerDialog.collectAsStateWithLifecycle()
    val showPoolDialog by viewModel.showPoolDialog.collectAsStateWithLifecycle()
    val showKeepAliveDialog by viewModel.showKeepAliveDialog.collectAsStateWithLifecycle()
    val showDiagnosticsDialog by viewModel.showDiagnosticsDialog.collectAsStateWithLifecycle()
    val isRunningDiagnostics by viewModel.isRunningDiagnostics.collectAsStateWithLifecycle()
    val probeResults by viewModel.probeResults.collectAsStateWithLifecycle()
    val showLanQrDialog by viewModel.showLanQrDialog.collectAsStateWithLifecycle()
    val lanIp by viewModel.lanIp.collectAsStateWithLifecycle()
    val showFrontingDialog by viewModel.showFrontingDialog.collectAsStateWithLifecycle()
    val showUpstreamMtprotoDialog by viewModel.showUpstreamMtprotoDialog.collectAsStateWithLifecycle()
    val showOutboundProxyDialog by viewModel.showOutboundProxyDialog.collectAsStateWithLifecycle()
    val showDohDialog by viewModel.showDohDialog.collectAsStateWithLifecycle()
    val showCfIpDialog by viewModel.showCfIpDialog.collectAsStateWithLifecycle()
    val showConfigShareDialog by viewModel.showConfigShareDialog.collectAsStateWithLifecycle()
    val pendingImportConfig by viewModel.pendingImportConfig.collectAsStateWithLifecycle()
    val showResetDefaultsDialog by viewModel.showResetDefaultsDialog.collectAsStateWithLifecycle()
    val showBatteryGuideDialog by viewModel.showBatteryGuideDialog.collectAsStateWithLifecycle()
    val isBatteryUnrestricted by viewModel.isBatteryUnrestricted.collectAsStateWithLifecycle()
    val telegramClientPickerLink by viewModel.telegramClientPickerLink.collectAsStateWithLifecycle()
    val installedTelegramClients by viewModel.installedTelegramClients.collectAsStateWithLifecycle()
    val showPortConflictDialog by viewModel.showPortConflictDialog.collectAsStateWithLifecycle()
    val conflictingPort by viewModel.conflictingPort.collectAsStateWithLifecycle()
    val suggestedPort by viewModel.suggestedPort.collectAsStateWithLifecycle()
    val keepAliveStatus by viewModel.keepAliveStatus.collectAsStateWithLifecycle()
    val isApplyingKeepAlive by viewModel.isApplyingKeepAlive.collectAsStateWithLifecycle()
    val floatingQuote by viewModel.floatingQuote.collectAsStateWithLifecycle()
    val showWelcomeBanner by viewModel.showWelcomeBanner.collectAsStateWithLifecycle()
    val newsPosts by viewModel.newsPosts.collectAsStateWithLifecycle()
    val latestNewsPost by viewModel.latestNewsPost.collectAsStateWithLifecycle()
    val showAllNewsDialog by viewModel.showAllNewsDialog.collectAsStateWithLifecycle()
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val serverNotice by viewModel.serverNotice.collectAsStateWithLifecycle()
    val remoteCfIps by viewModel.remoteCfIps.collectAsStateWithLifecycle()
    val savedProfiles by viewModel.savedProfiles.collectAsStateWithLifecycle()
    val dailyTraffic by viewModel.dailyTraffic.collectAsStateWithLifecycle()
    val eventLog by viewModel.eventLog.collectAsStateWithLifecycle()
    val showProfilesDialog by viewModel.showProfilesDialog.collectAsStateWithLifecycle()
    val showHistoryDialog by viewModel.showHistoryDialog.collectAsStateWithLifecycle()
    val showAutomationDialog by viewModel.showAutomationDialog.collectAsStateWithLifecycle()
    val showUpdateChannelDialog by viewModel.showUpdateChannelDialog.collectAsStateWithLifecycle()
    val showCfScannerDialog by viewModel.showCfScannerDialog.collectAsStateWithLifecycle()
    val isScanningCfIps by viewModel.isScanningCfIps.collectAsStateWithLifecycle()
    val cfScanResults by viewModel.cfScanResults.collectAsStateWithLifecycle()
    val isRunningSpeedTest by viewModel.isRunningSpeedTest.collectAsStateWithLifecycle()
    val speedTestReport by viewModel.speedTestReport.collectAsStateWithLifecycle()
    val showAccentDialog by viewModel.showAccentDialog.collectAsStateWithLifecycle()
    val showCoreTuningDialog by viewModel.showCoreTuningDialog.collectAsStateWithLifecycle()
    val showSniCheckDialog by viewModel.showSniCheckDialog.collectAsStateWithLifecycle()
    val isProbingSnis by viewModel.isProbingSnis.collectAsStateWithLifecycle()
    val sniProbeResults by viewModel.sniProbeResults.collectAsStateWithLifecycle()
    val showAutoTuneDialog by viewModel.showAutoTuneDialog.collectAsStateWithLifecycle()
    val isRunningAutoTune by viewModel.isRunningAutoTune.collectAsStateWithLifecycle()
    val autoTuneReport by viewModel.autoTuneReport.collectAsStateWithLifecycle()
    val isProbingRtt by viewModel.isProbingRtt.collectAsStateWithLifecycle()
    val whitelistState by viewModel.whitelistState.collectAsStateWithLifecycle()
    val showWhitelistCodeDialog by viewModel.showWhitelistCodeDialog.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val vpnPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.startDirectTgVpn()
        } else {
            viewModel.reportDirectVpnPermissionDenied()
        }
    }

    var settingsSearchQuery by remember { mutableStateOf("") }

    LaunchedEffect(floatingQuote) {
        if (floatingQuote != null) {
            kotlinx.coroutines.delay(4500)
            viewModel.dismissFloatingQuote()
        }
    }

    val homeScrollState = rememberScrollState()
    val settingsScrollState = rememberScrollState()

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                title = { },
                actions = {
                    IconButton(onClick = viewModel::openTelegramChannel) {
                        Icon(
                            painter = painterResource(R.drawable.ic_telegram),
                            contentDescription = stringResource(R.string.view_telegram_channel),
                            tint = colors.textSecondary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                ),
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = colors.surface,
                contentColor = colors.textPrimary,
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { viewModel.selectTab(0) },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_home),
                            contentDescription = stringResource(R.string.nav_home),
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.nav_home),
                            fontSize = 12.sp,
                            fontWeight = if (selectedTab == 0) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.accent,
                        selectedTextColor = colors.accent,
                        indicatorColor = colors.accent.copy(alpha = 0.14f),
                        unselectedIconColor = colors.textSecondary,
                        unselectedTextColor = colors.textSecondary,
                    ),
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { viewModel.selectTab(1) },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_settings),
                            contentDescription = stringResource(R.string.nav_settings),
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.nav_settings),
                            fontSize = 12.sp,
                            fontWeight = if (selectedTab == 1) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.accent,
                        selectedTextColor = colors.accent,
                        indicatorColor = colors.accent.copy(alpha = 0.14f),
                        unselectedIconColor = colors.textSecondary,
                        unselectedTextColor = colors.textSecondary,
                    ),
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (selectedTab == 0) {
                // ==================== TAB 0: ГЛАВНАЯ (ПОДКЛЮЧЕНИЕ) ====================
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                        .verticalScroll(homeScrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = if (config.compactMode) 12.dp else 20.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary,
                                    fontSize = if (config.compactMode) 24.sp else 28.sp,
                                ),
                            )
                            if (config.activeProfileName.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.accent.copy(alpha = 0.16f))
                                        .clickable { viewModel.setShowProfilesDialog(true) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = config.activeProfileName,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = colors.accent,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp,
                                        ),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (!config.compactMode) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.app_subtitle),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = colors.textSecondary,
                                    fontSize = 14.sp,
                                ),
                            )
                        }
                    }

                    // Server Notice Banner (ota.f1ndle.biz/api/notice.json)
                    serverNotice?.let { notice ->
                        ServerNoticeBanner(
                            notice = notice,
                            onDismiss = viewModel::dismissServerNotice,
                        )
                        Spacer(Modifier.height(14.dp))
                    }

                    // Welcome Banner (Shown only for fresh downloads)
                    if (showWelcomeBanner) {
                        WelcomeBanner(
                            onJoinClick = viewModel::joinChannelFromBanner,
                            onDismissClick = viewModel::dismissWelcomeBanner,
                        )
                        Spacer(Modifier.height(14.dp))
                    }

                    // Proxy Connection Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = colors.surface),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(if (config.compactMode) 16.dp else 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // Top Status Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    pausedByVpn -> Color(0xFFF59E0B)
                                                    running -> colors.statusGreen
                                                    else -> colors.statusRed
                                                },
                                            ),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = when {
                                            pausedByVpn -> stringResource(R.string.status_paused_vpn)
                                            running -> stringResource(R.string.status_running)
                                            else -> stringResource(R.string.status_stopped)
                                        },
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textPrimary,
                                            fontSize = if (pausedByVpn) 17.sp else 20.sp,
                                        ),
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (running) {
                                        val rtt = stats.lastRttMs
                                        val rttColor = when {
                                            rtt <= 0L -> colors.textSecondary
                                            rtt < 120L -> colors.statusGreen
                                            rtt < 260L -> Color(0xFFF59E0B)
                                            else -> colors.statusRed
                                        }
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.background)
                                                .clickable { viewModel.probeLiveRtt() }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(rttColor),
                                            )
                                            Text(
                                                text = when {
                                                    isProbingRtt -> "…"
                                                    rtt > 0L -> "$rtt мс"
                                                    else -> stringResource(R.string.rtt_ping_btn)
                                                },
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    color = rttColor,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 11.sp,
                                                ),
                                            )
                                        }
                                    }
                                    Text(
                                        text = ":${config.port}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            color = colors.textSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                    )
                                }
                            }

                            Spacer(Modifier.height(if (config.compactMode) 14.dp else 22.dp))

                            // Big Central Power Button
                            val animatedColor by animateColorAsState(
                                targetValue = if (running) colors.powerButtonActive else colors.powerButtonInactive,
                                label = "powerColor",
                            )
                            val buttonScale by animateFloatAsState(
                                targetValue = if (running) 1.05f else 1.0f,
                                label = "buttonScale",
                            )
                            val btnSize = if (config.compactMode) 88.dp else 108.dp
                            val iconSize = if (config.compactMode) 42.dp else 52.dp

                            Box(
                                modifier = Modifier
                                    .size(btnSize)
                                    .scale(buttonScale)
                                    .clip(CircleShape)
                                    .background(animatedColor)
                                    .clickable { viewModel.toggleRunning() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_power),
                                    contentDescription = stringResource(if (running) R.string.stop else R.string.start),
                                    tint = if (running) colors.powerIconActive else colors.powerIconInactive,
                                    modifier = Modifier.size(iconSize),
                                )
                            }

                            Spacer(Modifier.height(if (config.compactMode) 10.dp else 14.dp))

                            Text(
                                text = stringResource(if (running) R.string.press_to_stop else R.string.press_to_start),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = colors.textSecondary,
                                    fontSize = 14.sp,
                                ),
                            )

                            Spacer(Modifier.height(if (config.compactMode) 14.dp else 18.dp))

                            // Connection parameters info row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.background)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    val modeTag = when (config.connectionMode) {
                                        "socks5" -> "SOCKS5"
                                        "mtproto" -> "MTProto"
                                        else -> "MTProto + SOCKS5"
                                    }
                                    Text(
                                        text = if (config.lanSharing) "$modeTag · LAN" else modeTag,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = colors.textMuted,
                                            fontSize = 11.sp,
                                        ),
                                    )
                                    val addrText = if (config.lanSharing && lanIp != null && !whitelistState.anyVlessActiveNow) {
                                        "${lanIp}:${config.port}"
                                    } else {
                                        "127.0.0.1:${config.port}"
                                    }
                                    Text(
                                        text = addrText,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = colors.textPrimary,
                                            fontFamily = FontFamily.Monospace,
                                        ),
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    if (whitelistState.tunnelActiveNow) {
                                        Text(
                                            text = "Белые списки · XHTTP",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = colors.statusGreen,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 10.sp,
                                            ),
                                        )
                                        Text(
                                            text = "Защищённый канал TG",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = colors.textPrimary,
                                            ),
                                        )
                                    } else if (whitelistState.freeVlessActiveNow) {
                                        Text(
                                            text = "Бесплатный VLESS · Direct",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = colors.statusGreen,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 10.sp,
                                            ),
                                        )
                                        Text(
                                            text = "Прямой канал TG",
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = colors.textPrimary,
                                            ),
                                        )
                                    } else {
                                        val flagsLabel = buildList {
                                            add("Cloudflare")
                                            if (config.cfIp.isNotBlank()) add("CleanIP")
                                            if (config.dohMode.isNotBlank() && config.dohMode != "off") add("DoH")
                                            if (config.tlsFragEnabled) add("Frag")
                                        }.joinToString(" · ")
                                        Text(
                                            text = flagsLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = colors.textMuted,
                                                fontSize = 10.sp,
                                            ),
                                        )
                                        val cfDisplay = when {
                                            config.workerDomain.isNotBlank() -> config.workerDomain
                                            config.customDomain.isNotBlank() -> config.customDomain
                                            else -> "f1ndle.biz"
                                        }
                                        Text(
                                            text = cfDisplay,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = colors.textPrimary,
                                            ),
                                        )
                                    }
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(visible = running) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Spacer(Modifier.height(10.dp))
                                    LiveTelemetryBlock(
                                        stats = stats,
                                        speedHistory = speedHistory,
                                        lanSharing = config.lanSharing,
                                        onReconnect = viewModel::reconnect,
                                        onResetCounters = viewModel::resetTrafficCounters,
                                        onOpenDiagnostics = viewModel::openDiagnosticsAndRun,
                                        onOpenLanQr = viewModel::openLanQrDialog,
                                    )
                                }
                            }

                            if (error != null) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = error.orEmpty(),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            Spacer(Modifier.height(16.dp))

                            // Apply in Telegram Button
                            Button(
                                onClick = viewModel::openLink,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.buttonBackground,
                                    contentColor = colors.textPrimary,
                                ),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_telegram),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = colors.accent,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.apply_in_telegram),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                    ),
                                )
                            }

                            Spacer(Modifier.height(8.dp))

                            // Apply SOCKS5 in Telegram Button
                            OutlinedButton(
                                onClick = viewModel::openSocks5Link,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_telegram),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = colors.accent,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Подключить SOCKS5 (обход без секрета)",
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                    ),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // VLESS Bypass Card (Free Direct VLESS + Direct TG + Paid Whitelist + AquaVPN upsell)
                    WhitelistHomeCard(
                        state = whitelistState,
                        onToggleFreeVless = viewModel::setFreeVlessEnabled,
                        onToggleWhitelist = viewModel::setWhitelistEnabled,
                        onToggleDirectVpn = { enable ->
                            if (!enable) {
                                viewModel.stopDirectTgVpn()
                            } else {
                                val prepIntent = android.net.VpnService.prepare(context)
                                if (prepIntent != null) {
                                    vpnPermissionLauncher.launch(prepIntent)
                                } else {
                                    viewModel.startDirectTgVpn()
                                }
                            }
                        },
                        onOpenBot = viewModel::openWhitelistBot,
                        onOpenCodeDialog = { viewModel.setShowWhitelistCodeDialog(true) },
                        onRefreshStatus = { viewModel.refreshWhitelistStatus(silent = false) },
                        onOpenAquaVpn = viewModel::openAquaVpnBot,
                    )

                    Spacer(Modifier.height(14.dp))

                    // Quick Tools Row (Diagnostics / CF Scanner / History / Logs)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuickToolPill(
                            iconRes = R.drawable.ic_tool_diag,
                            label = stringResource(R.string.quick_tools_diagnostics),
                            onClick = viewModel::openDiagnosticsAndRun,
                            modifier = Modifier.weight(1f),
                        )
                        QuickToolPill(
                            iconRes = R.drawable.ic_tool_scanner,
                            label = stringResource(R.string.quick_tools_scanner),
                            onClick = viewModel::openCfScannerAndRun,
                            modifier = Modifier.weight(1f),
                        )
                        QuickToolPill(
                            iconRes = R.drawable.ic_tool_history,
                            label = stringResource(R.string.quick_tools_history),
                            onClick = { viewModel.setShowHistoryDialog(true) },
                            modifier = Modifier.weight(1f),
                        )
                        QuickToolPill(
                            iconRes = R.drawable.ic_tool_logs,
                            label = stringResource(R.string.quick_tools_logs),
                            onClick = { viewModel.setShowLogsSheet(true) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // 1-Tap Network Auto-Tune Wizard Button
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.openAutoTuneAndRun() },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = colors.surface),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_tool_tune),
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.autotune_home_btn),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "→",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = colors.accent,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    // Quick Scenario Presets
                    PresetsSection(
                        activePreset = config.activePreset,
                        onSelectPreset = viewModel::applyPreset,
                    )

                    // Saved Custom Profiles quick horizontal strip
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        savedProfiles.forEach { profile ->
                            val isActive = config.activeProfileName == profile.name
                            OutlinedButton(
                                onClick = { viewModel.applySavedProfile(profile) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(34.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (isActive) colors.accent.copy(alpha = 0.18f) else colors.surface,
                                ),
                            ) {
                                Text(
                                    text = profile.name,
                                    fontSize = 12.sp,
                                    color = if (isActive) colors.accent else colors.textPrimary,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.setShowProfilesDialog(true) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(34.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.profiles_add_chip),
                                fontSize = 12.sp,
                                color = colors.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // News & Notes Section (Author Feed)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp, start = 4.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.section_news),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = colors.accent,
                                    letterSpacing = 1.sp,
                                    fontSize = 12.sp,
                                ),
                            )

                            if (newsPosts.size > 1) {
                                Text(
                                    text = stringResource(R.string.news_view_all, newsPosts.size),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = colors.accent,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp,
                                    ),
                                    modifier = Modifier.clickable { viewModel.setShowAllNewsDialog(true) },
                                )
                            }
                        }

                        NewsCard(
                            post = latestNewsPost,
                            onOpenLink = { url ->
                                if (!url.isNullOrBlank()) {
                                    viewModel.openLinkUrl(url)
                                } else {
                                    viewModel.openTelegramChannel()
                                }
                            },
                            onRefresh = viewModel::refreshNews,
                            hasMorePosts = newsPosts.size > 1,
                            onViewAllClick = { viewModel.setShowAllNewsDialog(true) },
                        )
                    }

                    Spacer(Modifier.height(28.dp))
                }
            } else {
                // ==================== TAB 1: НАСТРОЙКИ ====================
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                        .verticalScroll(settingsScrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Settings Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_screen_title),
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                fontSize = 28.sp,
                            ),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.settings_screen_subtitle),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = colors.textSecondary,
                                fontSize = 14.sp,
                            ),
                        )
                    }

                    // Live Search Bar for Settings
                    OutlinedTextField(
                        value = settingsSearchQuery,
                        onValueChange = { settingsSearchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 18.dp),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.settings_search_placeholder),
                                color = colors.textMuted,
                                fontSize = 14.sp,
                            )
                        },
                        trailingIcon = if (settingsSearchQuery.isNotBlank()) {
                            {
                                IconButton(onClick = { settingsSearchQuery = "" }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_close),
                                        contentDescription = stringResource(R.string.action_clear),
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    )

                    CompositionLocalProvider(LocalSettingsSearchQuery provides settingsSearchQuery.trim()) {

                    // 0. Profiles & Scenarios Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_profiles),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_profiles_title),
                                    subtitle = if (savedProfiles.isEmpty()) {
                                        stringResource(R.string.setting_profiles_desc_empty)
                                    } else {
                                        stringResource(R.string.setting_profiles_desc_count, savedProfiles.size)
                                    },
                                    onClick = { viewModel.setShowProfilesDialog(true) },
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_auto_switch_preset_title),
                                    subtitle = stringResource(R.string.setting_auto_switch_preset_desc),
                                    checked = config.autoSwitchPreset,
                                    onCheckedChange = viewModel::updateAutoSwitchPreset,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 1. Connection Parameters Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_connection),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                val modeSubtitle = when (config.connectionMode) {
                                    "socks5" -> stringResource(R.string.connection_mode_socks5)
                                    "mtproto" -> stringResource(R.string.connection_mode_mtproto)
                                    else -> stringResource(R.string.connection_mode_hybrid)
                                }
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_connection_mode_title),
                                    subtitle = modeSubtitle,
                                    onClick = { viewModel.setShowModeDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_port_title),
                                    subtitle = if (config.port == 1443) {
                                        "${config.port} (по умолчанию)"
                                    } else {
                                        "${config.port}"
                                    },
                                    onClick = { viewModel.setShowPortDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_faketls_title),
                                    subtitle = if (config.faketlsDomain.isNotBlank()) config.faketlsDomain else "google.com",
                                    onClick = { viewModel.setShowFaketlsDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_secret_title),
                                    subtitle = "${config.secret.take(8)}••••••••",
                                    onClick = { viewModel.setShowSecretDialog(true) },
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_autostart_title),
                                    subtitle = stringResource(R.string.setting_autostart_desc),
                                    checked = config.autostart,
                                    onCheckedChange = viewModel::updateAutostart,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_auto_open_tg_title),
                                    subtitle = stringResource(R.string.setting_auto_open_tg_desc),
                                    checked = config.autoOpenTelegram,
                                    onCheckedChange = viewModel::updateAutoOpenTelegram,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_lan_sharing_title),
                                    subtitle = stringResource(R.string.setting_lan_sharing_desc),
                                    checked = config.lanSharing,
                                    onCheckedChange = viewModel::updateLanSharing,
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_lan_qr_title),
                                    subtitle = lanIp?.let { ip ->
                                        stringResource(R.string.setting_lan_qr_desc_ip, ip, config.port)
                                    } ?: stringResource(R.string.setting_lan_qr_desc_no_ip),
                                    onClick = viewModel::openLanQrDialog,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 2. Routing & Stability Policy Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_routing),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_cf_priority_title),
                                    subtitle = stringResource(R.string.setting_cf_priority_desc),
                                    checked = config.cfPriority,
                                    onCheckedChange = viewModel::updateCfPriority,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_cf_balance_title),
                                    subtitle = stringResource(R.string.setting_cf_balance_desc),
                                    checked = config.cfBalance,
                                    onCheckedChange = viewModel::updateCfBalance,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_cf_race_title),
                                    subtitle = stringResource(R.string.setting_cf_race_desc),
                                    checked = config.cfRaceEnabled,
                                    onCheckedChange = viewModel::updateCfRaceEnabled,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_tcp_fallback_title),
                                    subtitle = stringResource(R.string.setting_tcp_fallback_desc),
                                    checked = config.tcpFallback,
                                    onCheckedChange = viewModel::updateTcpFallback,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_auto_reconnect_title),
                                    subtitle = stringResource(R.string.setting_auto_reconnect_desc),
                                    checked = config.autoReconnect,
                                    onCheckedChange = viewModel::updateAutoReconnect,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_auto_pause_vpn_title),
                                    subtitle = stringResource(R.string.setting_auto_pause_vpn_desc),
                                    checked = config.autoPauseOnVpn,
                                    onCheckedChange = viewModel::updateAutoPauseOnVpn,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_watchdog_title),
                                    subtitle = stringResource(R.string.setting_watchdog_desc),
                                    checked = config.watchdogEnabled,
                                    onCheckedChange = viewModel::updateWatchdogEnabled,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_preconnect_title),
                                    subtitle = stringResource(R.string.setting_preconnect_desc),
                                    checked = config.preconnectEnabled,
                                    onCheckedChange = viewModel::updatePreconnectEnabled,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 3. Cloudflare Gateway & Anti-DPI Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_cloudflare),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_cf_no_tls_title),
                                    subtitle = stringResource(R.string.setting_cf_no_tls_desc),
                                    checked = config.cfNoTls,
                                    onCheckedChange = viewModel::updateCfNoTls,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_tls_frag_title),
                                    subtitle = stringResource(R.string.setting_tls_frag_desc),
                                    checked = config.tlsFragEnabled,
                                    onCheckedChange = viewModel::updateTlsFragEnabled,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_prefer_ipv6_title),
                                    subtitle = stringResource(R.string.setting_prefer_ipv6_desc),
                                    checked = config.preferIpv6,
                                    onCheckedChange = viewModel::updatePreferIpv6,
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_default_domains_title),
                                    subtitle = stringResource(R.string.setting_default_domains_desc),
                                    checked = config.defaultDomains,
                                    onCheckedChange = viewModel::updateDefaultDomains,
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_custom_domain_title),
                                    subtitle = if (config.customDomain.isNotBlank()) {
                                        config.customDomain
                                    } else {
                                        "По умолчанию (f1ndle.biz)"
                                    },
                                    onClick = { viewModel.setShowDomainDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_worker_domain_title),
                                    subtitle = if (config.workerDomain.isNotBlank()) {
                                        config.workerDomain
                                    } else {
                                        "Не настроен (прямое WS-соединение)"
                                    },
                                    onClick = { viewModel.setShowWorkerDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_pool_size_title),
                                    subtitle = stringResource(R.string.setting_pool_size_desc, config.poolSize),
                                    onClick = { viewModel.setShowPoolDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_autotune_title),
                                    subtitle = stringResource(R.string.setting_autotune_desc),
                                    onClick = viewModel::openAutoTuneAndRun,
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_cf_scanner_title),
                                    subtitle = stringResource(R.string.setting_cf_scanner_desc),
                                    onClick = viewModel::openCfScannerAndRun,
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_sni_checker_title),
                                    subtitle = stringResource(R.string.setting_sni_checker_desc),
                                    onClick = { viewModel.openSniChecker("faketls") },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_diagnostics_title),
                                    subtitle = stringResource(R.string.setting_diagnostics_desc),
                                    onClick = viewModel::openDiagnosticsAndRun,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 4. Advanced Core Settings Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_advanced),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                val dohSubtitle = when (config.dohMode.lowercase()) {
                                    "", "off" -> stringResource(R.string.setting_doh_off)
                                    "cloudflare" -> "Cloudflare DoH (1.1.1.1)"
                                    "google" -> "Google DoH (8.8.8.8)"
                                    "quad9" -> "Quad9 DoH (9.9.9.9)"
                                    "adguard" -> "AdGuard DoH (94.140.14.14)"
                                    else -> config.dohMode
                                }
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_doh_title),
                                    subtitle = dohSubtitle,
                                    onClick = { viewModel.setShowDohDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_cf_ip_title),
                                    subtitle = if (config.cfIp.isNotBlank()) {
                                        config.cfIp
                                    } else {
                                        stringResource(R.string.setting_cf_ip_desc_empty)
                                    },
                                    onClick = { viewModel.setShowCfIpDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_fronting_title),
                                    subtitle = if (config.frontingDomain.isNotBlank()) {
                                        "SNI: ${config.frontingDomain}"
                                    } else {
                                        stringResource(R.string.setting_fronting_desc_empty)
                                    },
                                    onClick = { viewModel.setShowFrontingDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_upstream_mtproto_title),
                                    subtitle = if (config.upstreamMtproto.isNotBlank()) {
                                        val count = config.upstreamMtproto.split(',').count { it.isNotBlank() }
                                        "Настроено узлов: $count"
                                    } else {
                                        stringResource(R.string.setting_upstream_mtproto_desc_empty)
                                    },
                                    onClick = { viewModel.setShowUpstreamMtprotoDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_outbound_proxy_title),
                                    subtitle = if (config.outboundProxy.isNotBlank()) {
                                        config.outboundProxy.replace(Regex("://[^@]+@"), "://***@")
                                    } else {
                                        stringResource(R.string.setting_outbound_proxy_desc_empty)
                                    },
                                    onClick = { viewModel.setShowOutboundProxyDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_core_tuning_title),
                                    subtitle = "WS ${config.wsConnectTimeout}с · CF ${config.cfConnectTimeout}с · пул ${config.poolMaxAge}с",
                                    onClick = { viewModel.setShowCoreTuningDialog(true) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 5. Appearance & Privacy Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_appearance),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                val themeSubtitle = when (config.themeMode) {
                                    "light" -> stringResource(R.string.theme_light)
                                    "amoled" -> stringResource(R.string.theme_amoled)
                                    "system" -> stringResource(R.string.theme_system)
                                    else -> stringResource(R.string.theme_dark)
                                }
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_theme_title),
                                    subtitle = themeSubtitle,
                                    onClick = { viewModel.setShowThemeDialog(true) },
                                )

                                val accentSubtitle = when (config.accentColor) {
                                    "emerald" -> stringResource(R.string.accent_emerald)
                                    "purple" -> stringResource(R.string.accent_purple)
                                    "amber" -> stringResource(R.string.accent_amber)
                                    "graphite" -> stringResource(R.string.accent_graphite)
                                    "dynamic" -> stringResource(R.string.accent_dynamic)
                                    else -> stringResource(R.string.accent_blue)
                                }
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_accent_title),
                                    subtitle = accentSubtitle,
                                    onClick = { viewModel.setShowAccentDialog(true) },
                                )

                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_compact_mode_title),
                                    subtitle = stringResource(R.string.setting_compact_mode_desc),
                                    checked = config.compactMode,
                                    onCheckedChange = viewModel::updateCompactMode,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 6. System & Automation Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_system),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_logs_title),
                                    subtitle = stringResource(R.string.setting_logs_desc),
                                    onClick = { viewModel.setShowLogsSheet(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_history_title),
                                    subtitle = stringResource(R.string.setting_history_desc),
                                    onClick = { viewModel.setShowHistoryDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_automation_title),
                                    subtitle = stringResource(R.string.setting_automation_desc),
                                    onClick = { viewModel.setShowAutomationDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_quick_settings_tile),
                                    subtitle = stringResource(R.string.setting_quick_settings_tile_desc),
                                    onClick = viewModel::requestAddQuickSettingsTile,
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_battery_title),
                                    subtitle = if (isBatteryUnrestricted) {
                                        stringResource(R.string.setting_battery_ok)
                                    } else {
                                        stringResource(R.string.setting_battery_restricted)
                                    },
                                    onClick = { viewModel.setShowBatteryGuideDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_config_share_title),
                                    subtitle = stringResource(R.string.setting_config_share_desc),
                                    onClick = { viewModel.setShowConfigShareDialog(true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_reset_defaults_title),
                                    subtitle = stringResource(R.string.setting_reset_defaults_desc),
                                    onClick = { viewModel.setShowResetDefaultsDialog(true) },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 7. Experimental Features Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_experimental),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                SettingSwitchItem(
                                    title = stringResource(R.string.setting_keepalive_title),
                                    subtitle = stringResource(R.string.setting_keepalive_desc),
                                    checked = config.keepAliveEnabled,
                                    onCheckedChange = viewModel::updateKeepAliveEnabled,
                                )

                                if (config.keepAliveEnabled) {
                                    val modeSubtitle = when (config.keepAliveMode) {
                                        "root" -> stringResource(R.string.setting_keepalive_mode_root)
                                        "shizuku" -> stringResource(R.string.setting_keepalive_mode_shizuku)
                                        else -> stringResource(R.string.setting_keepalive_mode_auto)
                                    }
                                    SettingClickableItem(
                                        title = stringResource(R.string.setting_keepalive_mode_title),
                                        subtitle = "$modeSubtitle · Настроить",
                                        onClick = { viewModel.setShowKeepAliveDialog(true) },
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // 8. Community & Updates Section
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.section_community),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = colors.accent,
                                letterSpacing = 1.sp,
                                fontSize = 12.sp,
                            ),
                            modifier = Modifier.padding(bottom = 12.dp, start = 4.dp),
                        )

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            colors = CardDefaults.cardColors(containerColor = colors.surface),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                            ) {
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_update_channel_title),
                                    subtitle = if (config.updateChannel == "beta") {
                                        stringResource(R.string.update_channel_beta)
                                    } else {
                                        stringResource(R.string.update_channel_stable)
                                    },
                                    onClick = { viewModel.setShowUpdateChannelDialog(true) },
                                )

                                val updateSubtitle = when (val current = updateState) {
                                    is UpdateUiState.Checking -> {
                                        stringResource(R.string.update_checking)
                                    }

                                    is UpdateUiState.Available -> {
                                        stringResource(
                                            R.string.update_available_short,
                                            current.info.version,
                                        )
                                    }

                                    is UpdateUiState.Downloading -> {
                                        stringResource(
                                            R.string.update_downloading_short,
                                            current.percent,
                                        )
                                    }

                                    else -> {
                                        stringResource(
                                            R.string.setting_updates_desc,
                                            updateViewModel.currentVersionName,
                                        )
                                    }
                                }
                                SettingClickableItem(
                                    title = stringResource(R.string.setting_updates_title),
                                    subtitle = updateSubtitle,
                                    onClick = { updateViewModel.check(manual = true) },
                                )

                                SettingClickableItem(
                                    title = stringResource(R.string.setting_telegram_channel),
                                    subtitle = stringResource(R.string.setting_telegram_channel_desc),
                                    onClick = viewModel::openTelegramChannel,
                                )
                            }
                        }
                    }

                    } // end CompositionLocalProvider(LocalSettingsSearchQuery)

                    Spacer(Modifier.height(28.dp))
                }
            }

            // Floating Easter Egg Quote Banner
            androidx.compose.animation.AnimatedVisibility(
                visible = floatingQuote != null,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it },
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
            ) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.dismissFloatingQuote() },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(24.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(colors.accent),
                        )
                        Text(
                            text = floatingQuote ?: "",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    // All News Dialog
    if (showAllNewsDialog) {
        AllNewsDialog(
            posts = newsPosts,
            onDismiss = { viewModel.setShowAllNewsDialog(false) },
            onOpenLink = { url ->
                if (!url.isNullOrBlank()) {
                    viewModel.openLinkUrl(url)
                } else {
                    viewModel.openTelegramChannel()
                }
            },
        )
    }

    // Custom Domain Dialog
    if (showDomainDialog) {
        var domainInput by remember { mutableStateOf(config.customDomain) }
        AlertDialog(
            onDismissRequest = { viewModel.setShowDomainDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.setting_custom_domain_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.custom_domain_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = domainInput,
                        onValueChange = { domainInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("f1ndle.biz", color = colors.textMuted) },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateCustomDomain(domainInput.trim())
                        viewModel.setShowDomainDialog(false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(stringResource(R.string.save), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.setShowDomainDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // Port Selection Dialog
    if (showPortDialog) {
        var portInput by remember { mutableStateOf(config.port.toString()) }
        val parsedPort = portInput.trim().toIntOrNull()
        val isValidPort = parsedPort != null && parsedPort in 1..65535
        AlertDialog(
            onDismissRequest = { viewModel.setShowPortDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.setting_port_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.port_dialog_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = portInput,
                        onValueChange = { if (it.all { ch -> ch.isDigit() } && it.length <= 5) portInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = portInput.isNotBlank() && !isValidPort,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        placeholder = { Text("1443", color = colors.textMuted) },
                    )
                    if (portInput.isNotBlank() && !isValidPort) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.port_invalid_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { portInput = "1443" },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.port_default_chip),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updatePort(parsedPort ?: 1443)
                        viewModel.setShowPortDialog(false)
                    },
                    enabled = isValidPort,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(stringResource(R.string.save), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.setShowPortDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // Port Conflict Dialog
    if (showPortConflictDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissPortConflictDialog() },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.port_conflict_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.port_conflict_desc,
                        conflictingPort,
                        suggestedPort
                    ),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.applyPortConflictResolution(suggestedPort) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.background,
                    )
                ) {
                    Text(
                        text = stringResource(R.string.port_conflict_use_suggested, suggestedPort),
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissPortConflictDialog() }
                ) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            }
        )
    }

    // Theme Selection Dialog
    if (showThemeDialog) {
        val options = listOf(
            "system" to stringResource(R.string.theme_system),
            "dark" to stringResource(R.string.theme_dark),
            "amoled" to stringResource(R.string.theme_amoled),
            "light" to stringResource(R.string.theme_light),
        )
        AlertDialog(
            onDismissRequest = { viewModel.setShowThemeDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.theme_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    options.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.updateThemeMode(mode)
                                    viewModel.setShowThemeDialog(false)
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = config.themeMode == mode,
                                onClick = {
                                    viewModel.updateThemeMode(mode)
                                    viewModel.setShowThemeDialog(false)
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colors.accent,
                                    unselectedColor = colors.textSecondary,
                                ),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = label,
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.setShowThemeDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // Connection Mode Dialog
    if (showModeDialog) {
        val modes = listOf(
            "hybrid" to (stringResource(R.string.connection_mode_hybrid) to stringResource(R.string.connection_mode_hybrid_desc)),
            "mtproto" to (stringResource(R.string.connection_mode_mtproto) to stringResource(R.string.connection_mode_mtproto_desc)),
            "socks5" to (stringResource(R.string.connection_mode_socks5) to stringResource(R.string.connection_mode_socks5_desc)),
        )
        AlertDialog(
            onDismissRequest = { viewModel.setShowModeDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.connection_mode_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    modes.forEach { (modeKey, info) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.updateConnectionMode(modeKey)
                                    viewModel.setShowModeDialog(false)
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = config.connectionMode == modeKey,
                                onClick = {
                                    viewModel.updateConnectionMode(modeKey)
                                    viewModel.setShowModeDialog(false)
                                },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colors.accent,
                                    unselectedColor = colors.switchUncheckedThumb,
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = info.first,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                )
                                Text(
                                    text = info.second,
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.setShowModeDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // FakeTLS Domain Dialog
    if (showFaketlsDialog) {
        var input by remember { mutableStateOf(config.faketlsDomain) }
        AlertDialog(
            onDismissRequest = { viewModel.setShowFaketlsDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.faketls_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.faketls_dialog_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("google.com", color = colors.textMuted) },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("google.com", "yandex.ru", "cloudflare.com").forEach { preset ->
                            OutlinedButton(
                                onClick = { input = preset },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                            ) {
                                Text(preset.substringBefore("."), fontSize = 11.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            viewModel.setShowFaketlsDialog(false)
                            viewModel.openSniChecker("faketls")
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
                        viewModel.updateFaketlsDomain(input.trim())
                        viewModel.setShowFaketlsDialog(false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(stringResource(R.string.save), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.setShowFaketlsDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // Secret MTProto Dialog
    if (showSecretDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.setShowSecretDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.secret_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.setting_secret_desc),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    SelectionContainer {
                        Text(
                            text = config.secret,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                color = colors.accent,
                                fontWeight = FontWeight.Bold,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.background)
                                .padding(12.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.copyToClipboard("MTProto Secret", config.secret)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(stringResource(R.string.secret_copy), fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.regenerateSecret()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(stringResource(R.string.secret_regenerate), fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.setShowSecretDialog(false) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(stringResource(R.string.update_ok), color = Color.White)
                }
            },
        )
    }

    // Worker Domain Dialog
    if (showWorkerDialog) {
        var workerInput by remember { mutableStateOf(config.workerDomain) }
        AlertDialog(
            onDismissRequest = { viewModel.setShowWorkerDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.worker_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.worker_dialog_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = workerInput,
                        onValueChange = { workerInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("worker.example.workers.dev", color = colors.textMuted) },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateWorkerDomain(workerInput.trim())
                        viewModel.setShowWorkerDialog(false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(stringResource(R.string.save), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.setShowWorkerDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // Pool Size Dialog
    if (showPoolDialog) {
        val poolOptions = listOf(1, 2, 4, 8)
        AlertDialog(
            onDismissRequest = { viewModel.setShowPoolDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.pool_size_dialog_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.pool_size_dialog_hint),
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        poolOptions.forEach { count ->
                            val selected = config.poolSize == count
                            OutlinedButton(
                                onClick = {
                                    viewModel.updatePoolSize(count)
                                    viewModel.setShowPoolDialog(false)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                                ),
                            ) {
                                Text(
                                    text = "$count",
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) colors.accent else colors.textPrimary,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.setShowPoolDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // KeepAlive Settings Dialog
    if (showKeepAliveDialog) {
        val modeOptions = listOf(
            "auto" to stringResource(R.string.setting_keepalive_mode_auto),
            "root" to stringResource(R.string.setting_keepalive_mode_root),
            "shizuku" to stringResource(R.string.setting_keepalive_mode_shizuku),
        )

        AlertDialog(
            onDismissRequest = { viewModel.setShowKeepAliveDialog(false) },
            containerColor = colors.surface,
            title = {
                Text(
                    text = stringResource(R.string.setting_keepalive_dialog_title),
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
                    // Status summary cards
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        // Root status card
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (keepAliveStatus.rootAvailable) colors.statusGreen.copy(alpha = 0.15f) else colors.statusRed.copy(alpha = 0.15f),
                                    RoundedCornerShape(8.dp),
                                )
                                .padding(8.dp),
                        ) {
                            Text(
                                text = if (keepAliveStatus.rootAvailable) {
                                    stringResource(R.string.setting_keepalive_status_root_ok)
                                } else {
                                    stringResource(R.string.setting_keepalive_status_root_none)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (keepAliveStatus.rootAvailable) colors.statusGreen else colors.textSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }

                        // Shizuku status card
                        val (shizukuBg, shizukuColor, shizukuText) = when {
                            keepAliveStatus.shizukuRunning && keepAliveStatus.shizukuPermission ->
                                Triple(colors.statusGreen.copy(alpha = 0.15f), colors.statusGreen, stringResource(R.string.setting_keepalive_status_shizuku_ok))
                            keepAliveStatus.shizukuRunning ->
                                Triple(colors.accent.copy(alpha = 0.15f), colors.accent, stringResource(R.string.setting_keepalive_status_shizuku_permission))
                            else ->
                                Triple(colors.statusRed.copy(alpha = 0.15f), colors.textSecondary, stringResource(R.string.setting_keepalive_status_shizuku_none))
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(shizukuBg, RoundedCornerShape(8.dp))
                                .clickable {
                                    if (!keepAliveStatus.shizukuRunning && keepAliveStatus.shizukuInstalled) {
                                        viewModel.openShizukuApp()
                                    } else if (keepAliveStatus.shizukuRunning && !keepAliveStatus.shizukuPermission) {
                                        viewModel.requestShizukuPermission()
                                    } else {
                                        viewModel.refreshKeepAliveStatus()
                                    }
                                }
                                .padding(8.dp),
                        ) {
                            Text(
                                text = shizukuText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = shizukuColor,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }

                    if (keepAliveStatus.shizukuRunning && !keepAliveStatus.shizukuPermission) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = viewModel::requestShizukuPermission,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_keepalive_request_permission),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accent,
                            )
                        }
                    } else if (!keepAliveStatus.shizukuRunning && keepAliveStatus.shizukuInstalled) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = viewModel::openShizukuApp,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_keepalive_open_shizuku),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accent,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = stringResource(R.string.setting_keepalive_mode_title),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = colors.accent,
                        ),
                    )

                    modeOptions.forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.updateKeepAliveMode(mode) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = config.keepAliveMode == mode,
                                onClick = { viewModel.updateKeepAliveMode(mode) },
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

                    Spacer(Modifier.height(12.dp))

                    // KeepAlive Switches inside dialog
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.updateKeepAliveProtectTelegram(!config.keepAliveProtectTelegram) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.setting_keepalive_protect_tg_title),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                ),
                            )
                            Text(
                                text = stringResource(R.string.setting_keepalive_protect_tg_desc),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                        Switch(
                            checked = config.keepAliveProtectTelegram,
                            onCheckedChange = viewModel::updateKeepAliveProtectTelegram,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = if (colors.isDark) Color(0xFF1B2A4A) else Color.White,
                                checkedTrackColor = colors.accent,
                                uncheckedThumbColor = colors.switchUncheckedThumb,
                                uncheckedTrackColor = colors.switchUncheckedTrack,
                                uncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.updateKeepAliveDisablePhantom(!config.keepAliveDisablePhantom) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.setting_keepalive_disable_phantom_title),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                ),
                            )
                            Text(
                                text = stringResource(R.string.setting_keepalive_disable_phantom_desc),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                        Switch(
                            checked = config.keepAliveDisablePhantom,
                            onCheckedChange = viewModel::updateKeepAliveDisablePhantom,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = if (colors.isDark) Color(0xFF1B2A4A) else Color.White,
                                checkedTrackColor = colors.accent,
                                uncheckedThumbColor = colors.switchUncheckedThumb,
                                uncheckedTrackColor = colors.switchUncheckedTrack,
                                uncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.updateKeepAliveOomLock(!config.keepAliveOomLock) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.setting_keepalive_oom_lock_title),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                ),
                            )
                            Text(
                                text = stringResource(R.string.setting_keepalive_oom_lock_desc),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                        Switch(
                            checked = config.keepAliveOomLock,
                            onCheckedChange = viewModel::updateKeepAliveOomLock,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = if (colors.isDark) Color(0xFF1B2A4A) else Color.White,
                                checkedTrackColor = colors.accent,
                                uncheckedThumbColor = colors.switchUncheckedThumb,
                                uncheckedTrackColor = colors.switchUncheckedTrack,
                                uncheckedBorderColor = Color.Transparent,
                            ),
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.background)
                            .padding(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.setting_keepalive_tip),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = colors.textSecondary,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            ),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = viewModel::applyKeepAliveNow,
                    enabled = !isApplyingKeepAlive,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text(
                        text = if (isApplyingKeepAlive) stringResource(R.string.setting_keepalive_applying) else stringResource(R.string.setting_keepalive_apply_now),
                        color = Color.White,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.setShowKeepAliveDialog(false) }) {
                    Text(stringResource(R.string.cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // Logs Bottom Sheet
    if (showLogsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setShowLogsSheet(false) },
            sheetState = sheetState,
            containerColor = colors.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(500.dp)
                    .padding(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.setting_logs_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                        ),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(
                            onClick = { viewModel.copySanitizedLogs(updateViewModel.currentVersionName) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.logs_copy), color = colors.accent, fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = { viewModel.shareSanitizedLogs(updateViewModel.currentVersionName) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.logs_share), color = colors.accent, fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = viewModel::clearLogs,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(stringResource(R.string.action_clear), color = colors.textSecondary, fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background)
                        .clickable { viewModel.updateQuiet(!config.quiet) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.logs_recording_toggle),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Medium,
                        ),
                    )
                    Switch(
                        checked = !config.quiet,
                        onCheckedChange = { enabled -> viewModel.updateQuiet(!enabled) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = if (colors.isDark) Color(0xFF1B2A4A) else Color.White,
                            checkedTrackColor = colors.accent,
                            uncheckedThumbColor = colors.switchUncheckedThumb,
                            uncheckedTrackColor = colors.switchUncheckedTrack,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                    )
                }

                Spacer(Modifier.height(8.dp))

                var logFilterMode by remember { mutableStateOf("all") }
                var logSearchQuery by remember { mutableStateOf("") }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val filterOptions = listOf(
                        "all" to stringResource(R.string.logs_filter_all),
                        "err" to stringResource(R.string.logs_filter_errors),
                        "net" to stringResource(R.string.logs_filter_network),
                    )
                    filterOptions.forEach { (key, label) ->
                        val active = logFilterMode == key
                        OutlinedButton(
                            onClick = { logFilterMode = key },
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (active) colors.accent.copy(alpha = 0.2f) else Color.Transparent,
                            ),
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                color = if (active) colors.accent else colors.textSecondary,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                OutlinedTextField(
                    value = logSearchQuery,
                    onValueChange = { logSearchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.logs_search_placeholder),
                            color = colors.textMuted,
                            fontSize = 12.sp,
                        )
                    },
                )

                Spacer(Modifier.height(8.dp))

                val allLogs = viewModel.logs
                val logs = allLogs.filter { line ->
                    val text = line.text
                    val matchesCategory = when (logFilterMode) {
                        "err" -> text.contains("ERROR", ignoreCase = true) ||
                            text.contains("WARN", ignoreCase = true) ||
                            text.contains("fail", ignoreCase = true) ||
                            text.contains("timeout", ignoreCase = true)
                        "net" -> text.contains("CF ", ignoreCase = true) ||
                            text.contains("WS ", ignoreCase = true) ||
                            text.contains("DC", ignoreCase = false) ||
                            text.contains("network", ignoreCase = true) ||
                            text.contains("watchdog", ignoreCase = true) ||
                            text.contains("vpn", ignoreCase = true) ||
                            text.contains("DoH", ignoreCase = true)
                        else -> true
                    }
                    val matchesQuery = logSearchQuery.isBlank() || text.contains(logSearchQuery.trim(), ignoreCase = true)
                    matchesCategory && matchesQuery
                }
                val listState = rememberLazyListState()

                LaunchedEffect(logs.size) {
                    if (logs.isNotEmpty()) {
                        listState.scrollToItem(logs.lastIndex)
                    }
                }

                SelectionContainer(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.logBackground, RoundedCornerShape(12.dp))
                        .padding(10.dp),
                ) {
                    if (logs.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.logs_empty_hint),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = colors.textMuted,
                                ),
                            )
                        }
                    } else {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            items(logs, key = { it.id }) { line ->
                                Text(
                                    text = line.text,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = colors.logTextColor,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDiagnosticsDialog) {
        DiagnosticsDialog(
            isRunning = isRunningDiagnostics,
            results = probeResults,
            isRunningSpeedTest = isRunningSpeedTest,
            speedTestReport = speedTestReport,
            onRunSpeedTest = viewModel::runSpeedTest,
            onOpenCfScanner = viewModel::openCfScannerAndRun,
            onRetry = viewModel::runDiagnostics,
            onSelectDomain = viewModel::selectDomainFromDiagnostics,
            onAutoSelectBest = viewModel::autoSelectFastestDomain,
            onDismiss = { viewModel.setShowDiagnosticsDialog(false) },
        )
    }

    if (showCfScannerDialog) {
        CfIpScannerDialog(
            isScanning = isScanningCfIps,
            results = cfScanResults,
            onRetry = viewModel::runCfIpScan,
            onSelectIp = viewModel::selectScannedCfIp,
            onSelectIpPool = viewModel::selectScannedCfIpPool,
            onDismiss = { viewModel.setShowCfScannerDialog(false) },
        )
    }

    if (showAccentDialog) {
        AccentColorDialog(
            currentAccent = config.accentColor,
            onSelect = viewModel::updateAccentColor,
            onDismiss = { viewModel.setShowAccentDialog(false) },
        )
    }

    if (showCoreTuningDialog) {
        CoreTuningDialog(
            config = config,
            onSave = viewModel::updateCoreTuning,
            onDismiss = { viewModel.setShowCoreTuningDialog(false) },
        )
    }

    if (showSniCheckDialog) {
        SniCheckDialog(
            isProbing = isProbingSnis,
            results = sniProbeResults,
            onRetry = viewModel::runSniProbe,
            onSelectSni = viewModel::selectProbedSni,
            onDismiss = { viewModel.setShowSniCheckDialog(false) },
        )
    }

    if (showWhitelistCodeDialog) {
        WhitelistCodeDialog(
            isBusy = whitelistState.isBusy,
            errorMessage = whitelistState.errorMessage,
            onActivate = viewModel::activateWhitelistCode,
            onOpenBot = viewModel::openWhitelistBot,
            onDismiss = { viewModel.setShowWhitelistCodeDialog(false) },
        )
    }

    if (showAutoTuneDialog) {
        AutoTuneDialog(
            isRunning = isRunningAutoTune,
            report = autoTuneReport,
            onRetry = viewModel::runAutoTune,
            onApply = viewModel::applyAutoTuneResult,
            onDismiss = { viewModel.setShowAutoTuneDialog(false) },
        )
    }

    if (showProfilesDialog) {
        ProfilesDialog(
            profiles = savedProfiles,
            activeProfileName = config.activeProfileName,
            onSaveCurrent = viewModel::saveCurrentProfile,
            onApply = viewModel::applySavedProfile,
            onDelete = viewModel::deleteSavedProfile,
            onDismiss = { viewModel.setShowProfilesDialog(false) },
        )
    }

    if (showHistoryDialog) {
        TrafficHistoryDialog(
            daily = dailyTraffic,
            events = eventLog,
            onClear = viewModel::clearHistory,
            onDismiss = { viewModel.setShowHistoryDialog(false) },
        )
    }

    if (showAutomationDialog) {
        val copiedMsg = stringResource(R.string.automation_action_copied)
        AutomationDialog(
            onCopyAction = { action -> viewModel.copyToClipboard("Intent Action", action, copiedMsg) },
            onDismiss = { viewModel.setShowAutomationDialog(false) },
        )
    }

    if (showUpdateChannelDialog) {
        UpdateChannelDialog(
            currentChannel = config.updateChannel,
            onSelect = { ch ->
                viewModel.updateUpdateChannel(ch)
                updateViewModel.check(manual = true)
            },
            onDismiss = { viewModel.setShowUpdateChannelDialog(false) },
        )
    }

    if (showDohDialog) {
        DohDialog(
            currentMode = config.dohMode,
            onSave = viewModel::updateDohMode,
            onDismiss = { viewModel.setShowDohDialog(false) },
        )
    }

    if (showCfIpDialog) {
        CfIpDialog(
            currentValue = config.cfIp,
            remoteIps = remoteCfIps,
            onOpenScanner = viewModel::openCfScannerAndRun,
            onSave = viewModel::updateCfIp,
            onDismiss = { viewModel.setShowCfIpDialog(false) },
        )
    }

    if (showConfigShareDialog) {
        ConfigShareImportDialog(
            config = config,
            onCopyLink = viewModel::copyConfigShareLink,
            onShareLink = viewModel::shareConfigLink,
            onCopyJson = viewModel::copyConfigJson,
            onTryImport = viewModel::tryImportManualConfig,
            onDismiss = { viewModel.setShowConfigShareDialog(false) },
        )
    }

    pendingImportConfig?.let { imported ->
        ConfirmImportDialog(
            imported = imported,
            onConfirm = viewModel::confirmImportConfig,
            onDismiss = viewModel::dismissPendingImport,
        )
    }

    if (telegramClientPickerLink != null && installedTelegramClients.isNotEmpty()) {
        TelegramClientPickerDialog(
            clients = installedTelegramClients,
            onSelectClient = viewModel::openLinkInClient,
            onCopyLink = viewModel::copyPickerLink,
            onDismiss = viewModel::dismissTelegramClientPicker,
        )
    }

    if (showBatteryGuideDialog) {
        BatteryGuideDialog(
            isUnrestricted = isBatteryUnrestricted,
            onRequestIgnore = viewModel::requestBatteryUnrestricted,
            onOpenAppSettings = viewModel::openAppBatteryDetails,
            onDismiss = { viewModel.setShowBatteryGuideDialog(false) },
        )
    }

    if (showResetDefaultsDialog) {
        ResetDefaultsDialog(
            onConfirm = viewModel::confirmResetDefaults,
            onDismiss = { viewModel.setShowResetDefaultsDialog(false) },
        )
    }

    if (showLanQrDialog) {
        val copiedMsg = stringResource(R.string.lan_qr_link_copied)
        LanQrDialog(
            config = config,
            lanIp = lanIp,
            onRefreshIp = viewModel::refreshLanIp,
            onAddExtraSecret = viewModel::addExtraLanSecret,
            onRemoveExtraSecret = viewModel::removeExtraLanSecret,
            onCopyLink = { link -> viewModel.copyToClipboard("TG Proxy Link", link, copiedMsg) },
            onDismiss = { viewModel.setShowLanQrDialog(false) },
        )
    }

    if (showFrontingDialog) {
        FrontingDomainDialog(
            currentValue = config.frontingDomain,
            onOpenSniChecker = { viewModel.openSniChecker("fronting") },
            onSave = viewModel::updateFrontingDomain,
            onDismiss = { viewModel.setShowFrontingDialog(false) },
        )
    }

    if (showUpstreamMtprotoDialog) {
        UpstreamMtprotoDialog(
            currentValue = config.upstreamMtproto,
            onSave = viewModel::updateUpstreamMtproto,
            onDismiss = { viewModel.setShowUpstreamMtprotoDialog(false) },
        )
    }

    if (showOutboundProxyDialog) {
        OutboundProxyDialog(
            currentValue = config.outboundProxy,
            onSave = viewModel::updateOutboundProxy,
            onDismiss = { viewModel.setShowOutboundProxyDialog(false) },
        )
    }
}

@Composable
private fun QuickToolPill(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SettingSwitchItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val searchQuery = LocalSettingsSearchQuery.current
    if (searchQuery.isNotBlank() &&
        !title.contains(searchQuery, ignoreCase = true) &&
        !subtitle.contains(searchQuery, ignoreCase = true)
    ) {
        return
    }
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                ),
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (colors.isDark) Color(0xFF1B2A4A) else Color.White,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.switchUncheckedThumb,
                uncheckedTrackColor = colors.switchUncheckedTrack,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun SettingClickableItem(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val searchQuery = LocalSettingsSearchQuery.current
    if (searchQuery.isNotBlank() &&
        !title.contains(searchQuery, ignoreCase = true) &&
        !subtitle.contains(searchQuery, ignoreCase = true)
    ) {
        return
    }
    val colors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                ),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                ),
            )
        }
    }
}

@Composable
private fun WelcomeBanner(
    onJoinClick: () -> Unit,
    onDismissClick: () -> Unit,
) {
    val colors = LocalAppColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.5.dp, colors.accent.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.welcome_banner_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            fontSize = 16.sp,
                        ),
                    )
                }
                IconButton(
                    onClick = onDismissClick,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.welcome_banner_dismiss),
                        tint = colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.welcome_banner_text),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                ),
            )

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onJoinClick,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_telegram),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.welcome_banner_action),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        ),
                    )
                }

                OutlinedButton(
                    onClick = onDismissClick,
                    modifier = Modifier.height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.welcome_banner_dismiss),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun NewsCard(
    post: NewsPost?,
    onOpenLink: (String?) -> Unit,
    onRefresh: () -> Unit,
    hasMorePosts: Boolean,
    onViewAllClick: () -> Unit,
) {
    val colors = LocalAppColors.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = post?.author?.takeIf { it.isNotBlank() } ?: "F1NDLE",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.accent.copy(alpha = 0.15f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "@F1NDLE_cn",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = colors.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = stringResource(R.string.news_refresh),
                        tint = colors.textMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            if (post?.date?.isNotBlank() == true) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = post.date,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = colors.textMuted,
                        fontSize = 11.sp,
                    ),
                )
            }

            Spacer(Modifier.height(10.dp))

            if (post != null) {
                if (post.title.isNotBlank()) {
                    Text(
                        text = post.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                }

                SelectionContainer {
                    Text(
                        text = post.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        ),
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onOpenLink(post.link) },
                        modifier = Modifier.height(38.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_telegram),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = colors.accent,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.news_author_tag),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = colors.textPrimary,
                                fontSize = 12.sp,
                            ),
                        )
                    }

                    if (hasMorePosts) {
                        TextButton(
                            onClick = onViewAllClick,
                            modifier = Modifier.height(38.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.news_view_all, 0).replace(" (0)", ""),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = colors.accent,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.news_empty),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = colors.textMuted,
                        fontSize = 13.sp,
                    ),
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun AllNewsDialog(
    posts: List<NewsPost>,
    onDismiss: () -> Unit,
    onOpenLink: (String?) -> Unit,
) {
    val colors = LocalAppColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = stringResource(R.string.news_all_dialog_title),
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(posts, key = { it.id }) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.background)
                            .padding(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.author.ifBlank { "F1NDLE" },
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = colors.accent,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            if (item.date.isNotBlank()) {
                                Text(
                                    text = item.date,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = colors.textMuted,
                                        fontSize = 11.sp,
                                    ),
                                )
                            }
                        }

                        if (item.title.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.textPrimary,
                                ),
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        SelectionContainer {
                            Text(
                                text = item.text,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = colors.textSecondary,
                                    lineHeight = 18.sp,
                                ),
                            )
                        }

                        if (!item.link.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Открыть ссылку →",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = colors.accent,
                                    fontWeight = FontWeight.Medium,
                                ),
                                modifier = Modifier.clickable { onOpenLink(item.link) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = colors.buttonBackground),
            ) {
                Text(stringResource(R.string.news_close), color = colors.textPrimary)
            }
        },
    )
}
