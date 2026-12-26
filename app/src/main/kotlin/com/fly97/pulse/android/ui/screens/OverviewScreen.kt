package com.fly97.pulse.android.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.data.prefs.PushMode
import com.fly97.pulse.android.data.realtime.RealtimeStatus
import com.fly97.pulse.android.ui.components.ConnectionDot
import com.fly97.pulse.android.ui.components.PriorityDot
import com.fly97.pulse.android.ui.components.SectionCard
import com.fly97.pulse.android.ui.components.SourceAvatar
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.timeAgo
import com.fly97.pulse.android.ui.viewmodels.OverviewViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    onOpenDetail: (String) -> Unit,
    onOpenInbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onSessionExpired: () -> Unit,
    viewModel: OverviewViewModel = viewModel(factory = OverviewViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val realtimeStatus by viewModel.realtimeStatus.collectAsState()
    val fcmState by viewModel.fcmState.collectAsState()
    val localPrefs by viewModel.localPrefs.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    LaunchedEffect(state.expired) {
        if (state.expired) onSessionExpired()
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    Scaffold(
        containerColor = cs.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.surface),
                title = { Text("概览", style = MaterialTheme.typography.titleLarge) },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.loading && state.stats == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                val unread = state.stats?.unread ?: 0
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "kpis") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KpiTile(
                                    label = "总消息",
                                    value = (state.stats?.total ?: 0).toString(),
                                    focal = false,
                                    modifier = Modifier.weight(1f),
                                )
                                KpiTile(
                                    label = "今日新增",
                                    value = state.todayDisplay,
                                    focal = false,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KpiTile(
                                    label = "未读消息",
                                    value = unread.toString(),
                                    focal = unread > 0,
                                    modifier = Modifier.weight(1f),
                                )
                                KpiTile(
                                    label = "频道数",
                                    value = state.channels.size.toString(),
                                    focal = false,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    item(key = "connection") {
                        SectionCard(
                            title = "连接与推送",
                            action = {
                                TextButton(onClick = onOpenSettings) {
                                    Text("管理")
                                    Icon(
                                        Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.RadioButtonChecked,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("WebSocket 实时流", style = MaterialTheme.typography.titleSmall)
                                    val statusText = when (realtimeStatus) {
                                        RealtimeStatus.CONNECTED -> "已连接 · 实时同步中"
                                        RealtimeStatus.CONNECTING -> "连接中…"
                                        RealtimeStatus.BACKOFF -> "等待重连…"
                                        RealtimeStatus.IDLE -> "未连接"
                                    }
                                    Text(
                                        statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                ConnectionDot(status = realtimeStatus)
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 12.dp),
                                color = cs.outlineVariant.copy(alpha = 0.6f),
                            )

                            val pushOk = fcmState.configured && fcmState.notificationsEnabled && fcmState.tokenReady && fcmState.serverBound
                            val modeLabel = when (localPrefs.pushMode) {
                                PushMode.FCM_ONLY -> "仅 FCM"
                                PushMode.HYBRID -> "长连接保活"
                                PushMode.POLL_ONLY -> "定时拉取"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    if (pushOk) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsOff,
                                    contentDescription = null,
                                    tint = if (pushOk) ext.success else ext.warning,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("FCM & 接收模式（$modeLabel）", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = when {
                                            fcmState.checking -> "正在检测 FCM 连通性…"
                                            !fcmState.configured -> "未配置 Firebase"
                                            !fcmState.notificationsEnabled -> "系统通知权限未开启"
                                            pushOk -> "FCM 已连通并绑定服务端"
                                            else -> fcmState.lastError ?: "FCM 未连通（可在设置切至长连接保活）"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (pushOk) cs.onSurfaceVariant else cs.error,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "recent") {
                        SectionCard(
                            title = "最近消息",
                            action = {
                                TextButton(onClick = onOpenInbox) {
                                    Text("查看全部")
                                }
                            },
                        ) {
                            if (state.recentMessages.isEmpty()) {
                                Text(
                                    text = "暂无消息",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurfaceVariant,
                                )
                            } else {
                                state.recentMessages.forEachIndexed { idx, msg ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenDetail(msg.id) }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        SourceAvatar(sourceName = msg.source?.name.orEmpty(), size = 32.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = msg.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = if (msg.status == "unread") FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (msg.status == "unread") cs.onSurface else cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${msg.source?.name.orEmpty().ifBlank { "Pulse" }} · ${timeAgo(msg.created_at)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onSurfaceVariant,
                                            )
                                        }
                                        PriorityDot(priority = msg.priority)
                                    }
                                    if (idx < state.recentMessages.lastIndex) {
                                        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiTile(
    label: String,
    value: String,
    focal: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = if (focal) cs.primaryContainer else cs.surfaceContainerLow,
        contentColor = if (focal) cs.onPrimaryContainer else cs.onSurface,
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (focal) cs.onPrimaryContainer else cs.onSurfaceVariant,
            )
        }
    }
}
