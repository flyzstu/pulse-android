package com.fly97.pulse.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Web
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.data.model.DeviceRecord
import com.fly97.pulse.android.sms.core.RuleMatcher
import com.fly97.pulse.android.ui.components.EmptyState
import com.fly97.pulse.android.ui.components.PriorityBadge
import com.fly97.pulse.android.ui.components.StatusBadge
import com.fly97.pulse.android.ui.platformLabel
import com.fly97.pulse.android.ui.priorityLabel
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.timeAgo
import com.fly97.pulse.android.ui.viewmodels.DevicesViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DevicesScreen(
    onSessionExpired: () -> Unit,
    viewModel: DevicesViewModel = viewModel(factory = DevicesViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    var editingDevice by remember { mutableStateOf<DeviceRecord?>(null) }
    var revokingDevice by remember { mutableStateOf<DeviceRecord?>(null) }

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

    revokingDevice?.let { dev ->
        AlertDialog(
            onDismissRequest = { revokingDevice = null },
            title = { Text("撤销设备 ${dev.name}？") },
            text = { Text("设备将被注销，其关联的推送订阅也会一并移除。") },
            confirmButton = {
                TextButton(onClick = {
                    revokingDevice = null
                    viewModel.revokeDevice(dev)
                }) { Text("撤销", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { revokingDevice = null }) { Text("取消") }
            },
        )
    }

    editingDevice?.let { dev ->
        var name by remember(dev) { mutableStateOf(dev.name) }
        var identifier by remember(dev) { mutableStateOf(dev.identifier) }
        var minPriority by remember(dev) { mutableStateOf(dev.min_priority) }
        var mutedTagsRaw by remember(dev) { mutableStateOf(dev.muted_tags.joinToString(", ")) }
        val currentMuted = remember(mutedTagsRaw) { RuleMatcher.parseTags(mutedTagsRaw) }
        AlertDialog(
            onDismissRequest = { editingDevice = null },
            title = { Text("编辑设备") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("设备名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = identifier,
                        onValueChange = { identifier = it },
                        label = { Text("目标标识 (Identifier)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("最低推送优先级", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("low", "normal", "high", "critical").forEach { pr ->
                                FilterChip(
                                    selected = minPriority == pr,
                                    onClick = { minPriority = pr },
                                    label = { Text(priorityLabel(pr)) },
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = mutedTagsRaw,
                            onValueChange = { mutedTagsRaw = it },
                            label = { Text("屏蔽推送的标签（如 sms, news）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (state.availableTags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                state.availableTags.take(10).forEach { item ->
                                    val selected = item.tag in currentMuted
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            val next = if (selected) currentMuted - item.tag else currentMuted + item.tag
                                            mutedTagsRaw = next.joinToString(", ")
                                        },
                                        label = { Text("#${item.tag}") },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !state.working && name.isNotBlank(),
                    onClick = {
                        viewModel.updateDevice(dev.id, name, identifier, minPriority, mutedTagsRaw) {
                            editingDevice = null
                        }
                    },
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingDevice = null }) { Text("取消") }
            },
        )
    }

    Scaffold(
        containerColor = cs.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.surface),
                title = { Text("设备", style = MaterialTheme.typography.titleLarge) },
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
            when {
                state.loading && state.devices.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                state.devices.isEmpty() -> {
                    EmptyState(
                        icon = Icons.Outlined.Devices,
                        title = "暂无已注册设备",
                        description = "登录后的网页、PWA 与原生客户端会自动注册到这里",
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.devices, key = { it.id }) { dev ->
                            val isCurrent = dev.installation_id == state.currentInstallationId &&
                                state.currentInstallationId.isNotBlank()
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surfaceContainerLow,
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (dev.platform.contains("android") || dev.platform.contains("ios")) {
                                                Icons.Outlined.PhoneAndroid
                                            } else {
                                                Icons.Outlined.Web
                                            },
                                            contentDescription = null,
                                            tint = cs.primary,
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = dev.name.ifBlank { platformLabel(dev.platform) },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = cs.onSurface,
                                                )
                                                if (isCurrent) {
                                                    StatusBadge(
                                                        text = "本机",
                                                        containerColor = cs.primaryContainer,
                                                        contentColor = cs.onPrimaryContainer,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = buildString {
                                                    append(platformLabel(dev.platform))
                                                    if (!dev.last_seen_at.isNullOrBlank()) {
                                                        append(" · 最近活跃 ")
                                                        append(timeAgo(dev.last_seen_at))
                                                    }
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = cs.onSurfaceVariant,
                                            )
                                            if (dev.muted_tags.isNotEmpty()) {
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = "已屏蔽推送：${dev.muted_tags.joinToString(" ") { "#$it" }}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = cs.error,
                                                )
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (dev.fcm_enabled) {
                                            StatusBadge(
                                                text = "FCM 推送已开启",
                                                containerColor = ext.successContainer,
                                                contentColor = ext.onSuccessContainer,
                                            )
                                        }
                                        PriorityBadge(priority = dev.min_priority)
                                        if (dev.identifier.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = cs.surfaceContainerHigh,
                                            ) {
                                                Text(
                                                    text = dev.identifier,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = cs.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                )
                                            }
                                        }
                                    }

                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { editingDevice = dev }, enabled = !state.working) {
                                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("配置")
                                        }
                                        TextButton(onClick = { viewModel.testDevice(dev) }, enabled = !state.working) {
                                            Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("测试")
                                        }
                                        TextButton(onClick = { revokingDevice = dev }, enabled = !state.working) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("撤销", color = cs.error)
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
}
