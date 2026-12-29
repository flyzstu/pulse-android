package com.fly97.pulse.android.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.ChannelDestination
import com.fly97.pulse.android.data.model.ChannelToken
import com.fly97.pulse.android.data.model.CreatedChannelToken
import com.fly97.pulse.android.data.model.DeviceRecord
import com.fly97.pulse.android.ui.components.EmptyState
import com.fly97.pulse.android.ui.components.PriorityBadge
import com.fly97.pulse.android.ui.components.SectionCard
import com.fly97.pulse.android.ui.components.StatusBadge
import com.fly97.pulse.android.ui.copyToClipboard
import com.fly97.pulse.android.ui.destinationTypeLabel
import com.fly97.pulse.android.ui.priorityLabel
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.timeAgo
import com.fly97.pulse.android.ui.viewmodels.ChannelsViewModel
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChannelsScreen(
    onViewMessages: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    onSessionExpired: () -> Unit,
    viewModel: ChannelsViewModel = viewModel(factory = ChannelsViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    var showCreateSheet by remember { mutableStateOf(false) }
    var editingChannel by remember { mutableStateOf<Channel?>(null) }
    var deletingChannel by remember { mutableStateOf<Channel?>(null) }
    var mergingChannel by remember { mutableStateOf<Channel?>(null) }
    var showAddDestFor by remember { mutableStateOf<Channel?>(null) }
    var showIssueTokenFor by remember { mutableStateOf<Channel?>(null) }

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

    // 一次性明文令牌弹窗
    state.revealedToken?.let { token ->
        RevealedTokenDialog(
            token = token,
            onCopy = {
                copyToClipboard(context, "channel_token", token.key)
                viewModel.showNotice("已复制频道令牌")
            },
            onDismiss = { viewModel.dismissRevealedToken() },
        )
    }

    // 合并频道弹窗
    mergingChannel?.let { src ->
        val candidates = remember(state.channels, src.id) { state.channels.filter { it.id != src.id } }
        var targetId by remember(src.id) {
            mutableStateOf(candidates.find { it.slug == "general" }?.id ?: candidates.firstOrNull()?.id.orEmpty())
        }
        var addTag by remember(src.id) { mutableStateOf(src.slug) }
        var moveTokens by remember(src.id) { mutableStateOf(true) }
        var deleteSource by remember(src.id) { mutableStateOf(src.slug != "general") }
        AlertDialog(
            onDismissRequest = { mergingChannel = null },
            title = { Text("合并频道「${src.name}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "将该频道的消息迁入目标频道，并自动给历史消息补打标签。",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    Text("选择目标频道", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        candidates.forEach { cand ->
                            FilterChip(
                                selected = targetId == cand.id,
                                onClick = { targetId = cand.id },
                                label = { Text("${cand.name} (${cand.slug})") },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = addTag,
                        onValueChange = { addTag = it },
                        label = { Text("附加标签（留空则不打）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = moveTokens, onCheckedChange = { moveTokens = it })
                        Text("同步迁移活跃 Token（发信不断流）", style = MaterialTheme.typography.bodySmall)
                    }
                    if (src.slug != "general") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = deleteSource, onCheckedChange = { deleteSource = it })
                            Text("合并后删除源频道", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = targetId.isNotBlank() && !state.working,
                    onClick = {
                        viewModel.mergeChannel(
                            source = src,
                            targetChannelId = targetId,
                            addTag = addTag,
                            moveTokens = moveTokens,
                            deleteSource = deleteSource,
                        ) { mergingChannel = null }
                    },
                ) { Text("确认合并") }
            },
            dismissButton = {
                TextButton(onClick = { mergingChannel = null }) { Text("取消") }
            },
        )
    }

    // 删除频道确认
    deletingChannel?.let { ch ->
        AlertDialog(
            onDismissRequest = { deletingChannel = null },
            title = { Text("删除频道 ${ch.name}？") },
            text = { Text("仍被消息引用的频道无法删除，需先迁移这些消息。") },
            confirmButton = {
                TextButton(onClick = {
                    deletingChannel = null
                    viewModel.deleteChannel(ch)
                }) { Text("删除", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingChannel = null }) { Text("取消") }
            },
        )
    }

    // 新建/编辑频道 Sheet
    if (showCreateSheet || editingChannel != null) {
        ChannelFormSheet(
            existing = editingChannel,
            devices = state.devices,
            working = state.working,
            onDismiss = {
                showCreateSheet = false
                editingChannel = null
            },
            onSave = { slug, name, desc, pushEnabled, pushScope, deviceIds, issueToken ->
                val target = editingChannel
                if (target == null) {
                    viewModel.createChannel(
                        slug = slug,
                        name = name,
                        description = desc,
                        pushEnabled = pushEnabled,
                        pushScope = pushScope,
                        pushDeviceIds = deviceIds,
                        issueDefaultToken = issueToken,
                    ) { showCreateSheet = false }
                } else {
                    viewModel.updateChannel(
                        channelId = target.id,
                        name = name,
                        description = desc,
                        pushEnabled = pushEnabled,
                        pushScope = pushScope,
                        pushDeviceIds = deviceIds,
                    ) { editingChannel = null }
                }
            },
        )
    }

    // 签发令牌弹窗
    showIssueTokenFor?.let { ch ->
        var label by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showIssueTokenFor = null },
            title = { Text("签发发送令牌") },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("标签（可选）") },
                    placeholder = { Text("例如：github-actions") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    showIssueTokenFor = null
                    viewModel.issueToken(ch.id, label)
                }) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showIssueTokenFor = null }) { Text("取消") }
            },
        )
    }

    // 添加推送目标 Sheet
    showAddDestFor?.let { ch ->
        AddDestinationSheet(
            working = state.working,
            onDismiss = { showAddDestFor = null },
            onSave = { name, type, minPriority, config ->
                viewModel.createDestination(
                    channelId = ch.id,
                    name = name,
                    type = type,
                    enabled = true,
                    minPriority = minPriority,
                    config = config,
                ) { showAddDestFor = null }
            },
        )
    }

    // 频道详情 Sheet（令牌 + 推送目标）
    state.selectedChannel?.let { selected ->
        ChannelDetailSheet(
            channel = selected,
            loading = state.detailLoading,
            tokens = state.tokens,
            destinations = state.destinations,
            working = state.working,
            onDismiss = { viewModel.closeChannel() },
            onViewMessages = {
                viewModel.closeChannel()
                onViewMessages(selected.slug)
            },
            onEdit = { editingChannel = selected },
            onDelete = { deletingChannel = selected },
            onIssueToken = { showIssueTokenFor = selected },
            onRotateToken = { viewModel.rotateToken(selected.id, it.id) },
            onRevokeToken = { viewModel.revokeToken(selected.id, it.id) },
            onAddDestination = { showAddDestFor = selected },
            onToggleDestination = { viewModel.toggleDestination(selected.id, it) },
            onTestDestination = { viewModel.testDestination(selected.id, it.id) },
            onDeleteDestination = { viewModel.deleteDestination(selected.id, it.id) },
        )
    }

    Scaffold(
        containerColor = cs.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.surface),
                title = { Text("频道管理", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateSheet = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("新建频道") },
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
                state.loading && state.channels.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                state.channels.isEmpty() -> {
                    EmptyState(
                        icon = Icons.Outlined.Tag,
                        title = "还没有频道",
                        description = "创建 alerts、builds 或 agents 等频道，按主题归类消息与投递目标",
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.channels, key = { it.id }) { ch ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.openChannel(ch) },
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surfaceContainerLow,
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ch.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = cs.onSurface,
                                            )
                                            Text(
                                                text = ch.slug,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = FontFamily.Monospace,
                                                color = cs.onSurfaceVariant,
                                            )
                                        }
                                        StatusBadge(
                                            text = when {
                                                !ch.push_enabled -> "推送已关"
                                                ch.push_scope == "selected" -> "指定设备 (${ch.push_device_ids.size})"
                                                else -> "全部设备"
                                            },
                                            containerColor = if (ch.push_enabled) ext.successContainer else cs.surfaceContainerHighest,
                                            contentColor = if (ch.push_enabled) ext.onSuccessContainer else cs.onSurfaceVariant,
                                        )
                                    }
                                    if (!ch.description.isNullOrBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = ch.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(
                                            text = "${ch.token_count} 个令牌",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "${ch.destination_count} 个投递目标",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                    if (state.channels.size > 1) {
                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                        ) {
                                            TextButton(onClick = { mergingChannel = ch }) {
                                                Text("合并到其他频道")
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelDetailSheet(
    channel: Channel,
    loading: Boolean,
    tokens: List<ChannelToken>,
    destinations: List<ChannelDestination>,
    working: Boolean,
    onDismiss: () -> Unit,
    onViewMessages: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onIssueToken: () -> Unit,
    onRotateToken: (ChannelToken) -> Unit,
    onRevokeToken: (ChannelToken) -> Unit,
    onAddDestination: () -> Unit,
    onToggleDestination: (ChannelDestination) -> Unit,
    onTestDestination: (ChannelDestination) -> Unit,
    onDeleteDestination: (ChannelDestination) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(channel.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        channel.slug,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = cs.onSurfaceVariant,
                    )
                }
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "编辑频道")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除频道", tint = cs.error)
                    }
                }
            }

            if (!channel.description.isNullOrBlank()) {
                Text(channel.description, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }

            OutlinedButton(
                onClick = onViewMessages,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.Inbox, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("查看该频道消息")
            }

            if (loading) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            } else {
                // 发送令牌
                SectionCard(
                    title = "发送令牌 (${tokens.size})",
                    action = {
                        TextButton(onClick = onIssueToken, enabled = !working) { Text("签发") }
                    },
                ) {
                    if (tokens.isEmpty()) {
                        Text("暂无令牌", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    } else {
                        tokens.forEachIndexed { idx, tk ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tk.label.ifBlank { "未命名令牌" }, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${tk.key_prefix}… · ${tk.last_used_at?.let { "最近使用 " + timeAgo(it) } ?: "尚未使用"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onRotateToken(tk) }, enabled = !working) {
                                    Icon(Icons.Default.Refresh, contentDescription = "轮换令牌", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onRevokeToken(tk) }, enabled = !working) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "撤销令牌", tint = cs.error, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (idx < tokens.lastIndex) HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }

                // 投递目标
                SectionCard(
                    title = "投递目标 (${destinations.size})",
                    action = {
                        TextButton(onClick = onAddDestination, enabled = !working) { Text("添加") }
                    },
                ) {
                    if (destinations.isEmpty()) {
                        Text("暂无外部转发目标（Bark / ntfy / Webhook）", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    } else {
                        destinations.forEachIndexed { idx, dest ->
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            dest.name.ifBlank { destinationTypeLabel(dest.type) },
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                destinationTypeLabel(dest.type),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onSurfaceVariant,
                                            )
                                            PriorityBadge(priority = dest.min_priority)
                                        }
                                    }
                                    Switch(
                                        checked = dest.enabled,
                                        onCheckedChange = { onToggleDestination(dest) },
                                        enabled = !working,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { onTestDestination(dest) }, enabled = !working) {
                                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.size(4.dp))
                                        Text("发送测试")
                                    }
                                    TextButton(onClick = { onDeleteDestination(dest) }, enabled = !working) {
                                        Text("删除", color = cs.error)
                                    }
                                }
                            }
                            if (idx < destinations.lastIndex) HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelFormSheet(
    existing: Channel?,
    devices: List<DeviceRecord>,
    working: Boolean,
    onDismiss: () -> Unit,
    onSave: (slug: String, name: String, desc: String, pushEnabled: Boolean, pushScope: String, deviceIds: List<String>, issueToken: Boolean) -> Unit,
) {
    var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
    var slug by remember(existing) { mutableStateOf(existing?.slug.orEmpty()) }
    var description by remember(existing) { mutableStateOf(existing?.description.orEmpty()) }
    var pushEnabled by remember(existing) { mutableStateOf(existing?.push_enabled ?: true) }
    var pushScope by remember(existing) { mutableStateOf(existing?.push_scope ?: "all") }
    val selectedDevices = remember(existing) {
        mutableStateListOf<String>().apply { addAll(existing?.push_device_ids.orEmpty()) }
    }
    var issueDefaultToken by remember(existing) { mutableStateOf(existing == null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (existing == null) "新建频道" else "编辑频道",
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (existing == null) {
                OutlinedTextField(
                    value = slug,
                    onValueChange = { slug = it.lowercase() },
                    label = { Text("Slug（小写字母、数字、连字符）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("描述（可选）") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("启用推送通知", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = pushEnabled, onCheckedChange = { pushEnabled = it })
            }

            if (pushEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = pushScope == "all",
                        onClick = { pushScope = "all" },
                        label = { Text("所有设备") },
                    )
                    FilterChip(
                        selected = pushScope == "selected",
                        onClick = { pushScope = "selected" },
                        label = { Text("指定设备") },
                    )
                }
                if (pushScope == "selected" && devices.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        devices.forEach { dev ->
                            val checked = dev.id in selectedDevices
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedDevices.remove(dev.id) else selectedDevices.add(dev.id)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (checked) selectedDevices.remove(dev.id) else selectedDevices.add(dev.id)
                                    },
                                )
                                Text(dev.name.ifBlank { dev.id }, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            if (existing == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("同时签发默认发送令牌", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = issueDefaultToken, onCheckedChange = { issueDefaultToken = it })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = {
                        onSave(slug, name, description, pushEnabled, pushScope, selectedDevices.toList(), issueDefaultToken)
                    },
                    enabled = !working && name.isNotBlank() && (existing != null || slug.isNotBlank()),
                ) {
                    Text("保存")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AddDestinationSheet(
    working: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, type: String, minPriority: String, config: kotlinx.serialization.json.JsonObject) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("webhook") }
    var minPriority by remember { mutableStateOf("low") }
    var webhookUrl by remember { mutableStateOf("") }
    var barkKey by remember { mutableStateOf("") }
    var barkServer by remember { mutableStateOf("") }
    var ntfyTopic by remember { mutableStateOf("") }
    var ntfyServer by remember { mutableStateOf("") }
    var ntfyToken by remember { mutableStateOf("") }

    val canSubmit = when (type) {
        "bark" -> barkKey.isNotBlank()
        "ntfy" -> ntfyTopic.isNotBlank()
        else -> webhookUrl.isNotBlank()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("添加投递目标", style = MaterialTheme.typography.titleLarge)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("webhook" to "Webhook", "bark" to "Bark", "ntfy" to "ntfy").forEach { (k, label) ->
                    FilterChip(selected = type == k, onClick = { type = k }, label = { Text(label) })
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称（可选）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            when (type) {
                "bark" -> {
                    OutlinedTextField(
                        value = barkKey,
                        onValueChange = { barkKey = it },
                        label = { Text("Bark Device Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = barkServer,
                        onValueChange = { barkServer = it },
                        label = { Text("Bark 服务器地址（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                "ntfy" -> {
                    OutlinedTextField(
                        value = ntfyTopic,
                        onValueChange = { ntfyTopic = it },
                        label = { Text("ntfy Topic") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = ntfyServer,
                        onValueChange = { ntfyServer = it },
                        label = { Text("ntfy 服务器地址（默认 https://ntfy.sh）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = ntfyToken,
                        onValueChange = { ntfyToken = it },
                        label = { Text("访问 Token（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                else -> {
                    OutlinedTextField(
                        value = webhookUrl,
                        onValueChange = { webhookUrl = it },
                        label = { Text("Webhook URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("最低推送优先级", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("low", "normal", "high", "critical").forEach { pr ->
                        FilterChip(
                            selected = minPriority == pr,
                            onClick = { minPriority = pr },
                            label = { Text(priorityLabel(pr)) },
                        )
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.size(8.dp))
                Button(
                    enabled = !working && canSubmit,
                    onClick = {
                        val cfg = buildJsonObject {
                            when (type) {
                                "bark" -> {
                                    put("device_key", JsonPrimitive(barkKey.trim()))
                                    if (barkServer.isNotBlank()) put("server_url", JsonPrimitive(barkServer.trim()))
                                }

                                "ntfy" -> {
                                    put("topic", JsonPrimitive(ntfyTopic.trim()))
                                    if (ntfyServer.isNotBlank()) put("server_url", JsonPrimitive(ntfyServer.trim()))
                                    if (ntfyToken.isNotBlank()) put("token", JsonPrimitive(ntfyToken.trim()))
                                }

                                else -> put("url", JsonPrimitive(webhookUrl.trim()))
                            }
                        }
                        onSave(name, type, minPriority, cfg)
                    },
                ) { Text("添加") }
            }
        }
    }
}

@Composable
private fun RevealedTokenDialog(
    token: CreatedChannelToken,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发送令牌已生成") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("请立即复制保存，服务端仅存储哈希，关闭后不再展示明文：", style = MaterialTheme.typography.bodyMedium)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = token.key,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onCopy()
                onDismiss()
            }) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("复制并关闭")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}
