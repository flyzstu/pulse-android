package com.fly97.pulse.android.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.BuildConfig
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.model.QuietHours
import com.fly97.pulse.android.data.prefs.AccentScheme
import com.fly97.pulse.android.data.prefs.PushMode
import com.fly97.pulse.android.data.prefs.ThemeMode
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.data.push.PushSyncService
import com.fly97.pulse.android.data.realtime.RealtimeStatus
import com.fly97.pulse.android.ui.components.ConnectionDot
import com.fly97.pulse.android.ui.components.SectionCard
import com.fly97.pulse.android.ui.components.StatusBadge
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.viewmodels.SettingsViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeHmFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

private fun formatEpochMs(ms: Long?): String {
    if (ms == null) return "未记录"
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(timeHmFormatter)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onOpenChannels: () -> Unit = {},
    onOpenSmsForward: () -> Unit = {},
    onSessionExpired: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val localPrefs by viewModel.localPrefs.collectAsState()
    val fcm by viewModel.fcmState.collectAsState()
    val realtimeStatus by viewModel.realtimeStatus.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val pulseApp = context.applicationContext as PulseApp
    val smsConfig by pulseApp.smsCoordinator.prefs.state.collectAsState()
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshPushState() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshPushState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.expired) {
        if (state.expired) onSessionExpired()
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearNotice()
        }
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text("退出登录") },
            text = { Text("将撤销服务端会话并清除本机登录信息，确认退出？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutConfirm = false
                        viewModel.logout()
                    },
                ) { Text("退出", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) { Text("取消") }
            },
        )
    }

    Scaffold(
        containerColor = cs.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.surface),
                title = { Text("管理", style = MaterialTheme.typography.titleLarge) },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // -1. 本机数据源：短信转发首屏卡片（默认关闭，极简不打扰）
            SectionCard(title = "本机数据源") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "本机短信源",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = if (smsConfig.enabled) {
                                val target = smsConfig.channelSlug.ifBlank { "未绑定" }
                                val tags = smsConfig.defaultTags.ifBlank { "sms" }
                                "运行中 · 转发至 $target · 默认 #$tags"
                            } else {
                                "未开启 · 不申请短信权限，不影响通知接收"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (smsConfig.enabled) cs.primary else cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onOpenSmsForward) {
                        Text(if (smsConfig.enabled) "记录与规则" else "配置")
                    }
                }
            }

            // 0. 推送与路由（频道收敛收纳于此）
            SectionCard(title = "推送与路由") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "频道管理",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "管理策略频道、令牌与推送目标，支持将冗余频道合并为标签",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(onClick = onOpenChannels) {
                        Text("管理")
                    }
                }
            }

            // 1. 后台推送模式（弱网 / 无 FCM 省电兜底）
            SectionCard(title = "后台接收模式（本机）") {
                val modeOptions = listOf(
                    PushMode.FCM_ONLY to "仅 FCM",
                    PushMode.HYBRID to "长连接保活",
                    PushMode.POLL_ONLY to "定时拉取",
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modeOptions.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modeOptions.size),
                            selected = localPrefs.pushMode == mode,
                            onClick = { viewModel.setPushMode(mode) },
                        ) { Text(label, maxLines = 1) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = when (localPrefs.pushMode) {
                        PushMode.FCM_ONLY ->
                            "仅通过 Google FCM 推送，零后台常驻耗电。若弱网或无法连接 Google 服务，建议切到「长连接保活」。"
                        PushMode.HYBRID ->
                            "保留 FCM 同时开启省电自适应长连接（亮屏 30s / 熄屏 Wi-Fi 2.5m / 蜂窝 2m，8 秒死链快切 + 切网秒连 + 15 分钟兜底），三路按消息 ID 自动去重，预估日耗电 1.5%~2.5%。"
                        PushMode.POLL_ONLY ->
                            "不挂常驻通知，仅由系统 WorkManager 每 15 分钟合并进 Doze 窗口增量拉取，极省电（< 0.5%/天），适合不要求秒到的场景。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )

                if (localPrefs.pushMode == PushMode.HYBRID) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ConnectionDot(status = realtimeStatus)
                        val svcStateText = when {
                            !PushSyncService.isRunning -> "后台保活服务待启动"
                            realtimeStatus == RealtimeStatus.CONNECTED -> "后台长连接已就绪（实时同步中）"
                            realtimeStatus == RealtimeStatus.CONNECTING -> "后台长连接建连中…"
                            realtimeStatus == RealtimeStatus.BACKOFF -> "弱网重连中，恢复后自动补拉…"
                            else -> "后台保活服务运行中"
                        }
                        Text(
                            text = svcStateText,
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurface,
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    if (state.ignoringBatteryOptimizations) {
                        StatusBadge(
                            text = "电池优化白名单：已开启（不受限制）",
                            containerColor = ext.successContainer,
                            contentColor = ext.onSuccessContainer,
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ext.warningContainer,
                            contentColor = ext.onWarningContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "建议开启「电池不受限制」以防锁屏后长连接被系统冻结（摩托罗拉直接生效）。",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(8.dp))
                                FilledTonalButton(
                                    onClick = { PushManager.openBatteryOptimizationSettings(context) },
                                ) {
                                    Icon(
                                        Icons.Default.BatteryChargingFull,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("设为电池不受限制")
                                }
                            }
                        }
                    }
                }
            }

            // 2. FCM 连接状态诊断卡片
            val (fcmBadgeText, fcmBadgeBg, fcmBadgeFg) = when {
                fcm.checking -> Triple("检测中…", ext.warningContainer, ext.onWarningContainer)
                !fcm.configured -> Triple("未配置", cs.surfaceContainerHighest, cs.onSurfaceVariant)
                !fcm.notificationsEnabled -> Triple("权限未开", ext.warningContainer, ext.onWarningContainer)
                fcm.tokenReady && fcm.serverBound -> Triple("已连通", ext.successContainer, ext.onSuccessContainer)
                else -> Triple("未连通", cs.errorContainer, cs.onErrorContainer)
            }
            SectionCard(
                title = "FCM 连接状态",
                action = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusBadge(text = fcmBadgeText, containerColor = fcmBadgeBg, contentColor = fcmBadgeFg)
                        TextButton(
                            onClick = { viewModel.recheckFcm() },
                            enabled = !fcm.checking,
                        ) {
                            if (fcm.checking) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("检测")
                        }
                    }
                },
            ) {
                DiagnosticRow("Firebase 配置", if (fcm.configured) "已加载" else "未配置")
                DiagnosticRow("系统通知权限", if (fcm.notificationsEnabled) "已允许" else "未允许")
                DiagnosticRow(
                    "FCM 令牌（Google）",
                    when {
                        fcm.checking -> "探测中…"
                        fcm.tokenReady -> fcm.tokenPrefix ?: "已获取"
                        else -> "不可达 / 未获取"
                    },
                    mono = fcm.tokenReady,
                )
                DiagnosticRow(
                    "Pulse 服务端绑定",
                    if (fcm.serverBound) "已绑定（fcm_enabled）" else "未绑定",
                )
                DiagnosticRow("最近检测时间", formatEpochMs(fcm.lastCheckedAtMs))
                if (fcm.lastReceivedAtMs != null) {
                    DiagnosticRow("最近收到 FCM", formatEpochMs(fcm.lastReceivedAtMs))
                }

                if (!fcm.lastError.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cs.errorContainer,
                        contentColor = cs.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = fcm.lastError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (!fcm.notificationsEnabled) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                PushManager.openNotificationSettings(context)
                            }
                        }) { Text("允许通知权限") }
                        OutlinedButton(onClick = { PushManager.openNotificationSettings(context) }) {
                            Text("系统设置")
                        }
                    }
                }
            }

            // 3. 外观与主题
            SectionCard(title = "外观") {
                Text("深浅模式（跨设备同步）", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val themeOptions = listOf(
                    ThemeMode.LIGHT to "浅色",
                    ThemeMode.DARK to "深色",
                    ThemeMode.SYSTEM to "跟随系统",
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeOptions.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = themeOptions.size),
                            selected = localPrefs.theme == mode,
                            onClick = { viewModel.updateTheme(mode) },
                        ) { Text(label) }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("主题强调色（本机）", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val accentOptions = listOf(
                    AccentScheme.GREEN to "森林绿",
                    AccentScheme.BLUE to "钴蓝",
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    accentOptions.forEachIndexed { idx, (scheme, label) ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = accentOptions.size),
                            selected = localPrefs.accent == scheme,
                            onClick = { viewModel.setAccent(scheme) },
                        ) { Text(label) }
                    }
                }
            }

            // 4. 服务端偏好（默认频道 + 免打扰）
            state.serverSettings?.let { srv ->
                val quiet = srv.quiet_hours ?: QuietHours(
                    enabled = false,
                    start = "22:00",
                    end = "08:00",
                    timezone = ZoneId.systemDefault().id,
                )
                var startText by remember(quiet.start) { mutableStateOf(quiet.start) }
                var endText by remember(quiet.end) { mutableStateOf(quiet.end) }

                SectionCard(title = "服务端设置") {
                    if (state.channels.isNotEmpty()) {
                        Text("默认频道", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            state.channels.forEach { ch ->
                                FilterChip(
                                    selected = srv.default_channel == ch.slug,
                                    onClick = { viewModel.updateDefaultChannel(ch.slug) },
                                    label = { Text(ch.name) },
                                )
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 12.dp),
                            color = cs.outlineVariant.copy(alpha = 0.6f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("免打扰时段", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "仅静默普通/低优先级推送，紧急消息仍会送达",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = quiet.enabled,
                            onCheckedChange = { enabled ->
                                viewModel.updateQuietHours(quiet.copy(enabled = enabled))
                            },
                        )
                    }

                    if (quiet.enabled) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = startText,
                                onValueChange = { startText = it },
                                label = { Text("开始 (HH:mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = endText,
                                onValueChange = { endText = it },
                                label = { Text("结束 (HH:mm)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "时区：${quiet.timezone}",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                            )
                            TextButton(
                                enabled = !state.saving && (startText != quiet.start || endText != quiet.end),
                                onClick = {
                                    viewModel.updateQuietHours(
                                        quiet.copy(start = startText.trim(), end = endText.trim()),
                                    )
                                },
                            ) { Text("保存时段") }
                        }
                    }
                }
            }

            // 5. 阅读与列表偏好（本机）
            SectionCard(title = "阅读偏好（本机）") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("紧凑列表模式", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "隐藏正文摘要，单屏展示更多消息",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = localPrefs.compactList,
                        onCheckedChange = viewModel::setCompactList,
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = cs.outlineVariant.copy(alpha = 0.6f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("打开消息自动标为已读", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "关闭后需手动点按顶部按钮标记已读",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = localPrefs.markReadOnOpen,
                        onCheckedChange = viewModel::setMarkReadOnOpen,
                    )
                }
            }

            // 6. 服务器与账户
            SectionCard(title = "服务器与账户") {
                Text(
                    text = state.serverUrl.ifEmpty { "未配置" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = cs.outlineVariant.copy(alpha = 0.6f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("退出登录", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "清除本机会话令牌、停止后台保活并注销 FCM",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    if (state.loggingOut) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        OutlinedButton(onClick = { showLogoutConfirm = true }) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("退出")
                        }
                    }
                }
            }

            Text(
                text = "Pulse Android v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    mono: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
