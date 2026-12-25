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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.BuildConfig
import com.fly97.pulse.android.data.model.QuietHours
import com.fly97.pulse.android.data.prefs.AccentScheme
import com.fly97.pulse.android.data.prefs.ThemeMode
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.ui.components.SectionCard
import com.fly97.pulse.android.ui.viewmodels.SettingsViewModel
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onSessionExpired: () -> Unit,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val localPrefs by viewModel.localPrefs.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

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
                title = { Text("设置", style = MaterialTheme.typography.titleLarge) },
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
            // 1. 外观与主题（对齐 Web：服务端同步深浅色 + 本地森林绿/钴蓝强调色）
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

            // 2. 服务端偏好（默认频道 + 免打扰）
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

            // 3. 阅读与列表偏好（本机）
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

            // 4. FCM 推送通知
            SectionCard(title = "FCM 推送通知") {
                Text(
                    text = when {
                        !state.pushConfigured -> "此安装未配置 Firebase，无法接收 FCM 推送"
                        state.notificationsEnabled -> "已开启，可接收实时推送通知"
                        else -> "未开启。需要允许系统通知权限才能显示推送。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.pushConfigured && !state.notificationsEnabled) {
                        cs.error
                    } else {
                        cs.onSurfaceVariant
                    },
                )
                if (state.pushConfigured && !state.notificationsEnabled) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                PushManager.openNotificationSettings(context)
                            }
                        }) { Text("允许推送") }
                        OutlinedButton(onClick = { PushManager.openNotificationSettings(context) }) {
                            Text("系统设置")
                        }
                    }
                }
            }

            // 5. 服务器与账户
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
                            "清除本机会话令牌并注销 FCM 绑定",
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
