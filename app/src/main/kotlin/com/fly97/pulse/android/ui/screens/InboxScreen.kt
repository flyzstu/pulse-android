package com.fly97.pulse.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fly97.pulse.android.PulseApp
import com.fly97.pulse.android.data.model.Channel
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.prefs.PushMode
import com.fly97.pulse.android.data.push.PushManager
import com.fly97.pulse.android.ui.components.ConnectionDot
import com.fly97.pulse.android.ui.components.EmptyState
import com.fly97.pulse.android.ui.components.PriorityBadge
import com.fly97.pulse.android.ui.components.PriorityDot
import com.fly97.pulse.android.ui.components.SourceAvatar
import com.fly97.pulse.android.ui.markdownSummary
import com.fly97.pulse.android.ui.priorityLabel
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.timeAgo
import com.fly97.pulse.android.ui.viewmodels.InboxViewModel

private val FILTERS = listOf(
    "all" to "全部",
    "unread" to "未读",
    "starred" to "星标",
    "read" to "已读",
    "archived" to "已归档",
)

private val PRIORITIES = listOf(
    "all" to "全部优先级",
    "critical" to "紧急",
    "high" to "高",
    "normal" to "普通",
    "low" to "低",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InboxScreen(
    viewModel: InboxViewModel,
    onOpenDetail: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val realtimeStatus by viewModel.realtimeStatus.collectAsState()
    val context = LocalContext.current
    val app = context.applicationContext as PulseApp
    val prefs by app.prefsStore.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var searchOpen by remember { mutableStateOf(false) }
    var filterSheetOpen by remember { mutableStateOf(false) }
    var viewMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.load(reset = true) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(Unit) {
        if (PushManager.isConfigured(context) &&
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(state.expired) {
        if (state.expired) onSessionExpired()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onForeground()
                Lifecycle.Event.ON_STOP -> {
                    if (app.prefsStore.state.value.pushMode != PushMode.HYBRID) {
                        viewModel.onBackground()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (app.prefsStore.state.value.pushMode != PushMode.HYBRID) {
                viewModel.onBackground()
            }
        }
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

    // 接近列表末尾时自动翻页
    val shouldLoadMore by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && lastVisible >= layout.totalItemsCount - 5
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { shouldLoadMore }.collect { trigger ->
            if (trigger) viewModel.loadMore()
        }
    }

    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 8 }
    }
    val activeFilterCount = (if (state.channel != "all") 1 else 0) +
        (if (state.priority != "all") 1 else 0) +
        (if (state.tag != "all") 1 else 0)
    val channelMap = remember(state.channels) { state.channels.associateBy { it.slug } }
    val headerTitle = remember(state.filter, state.channel, channelMap) {
        when {
            state.channel != "all" -> "频道 · ${channelMap[state.channel]?.name ?: state.channel}"
            state.filter == "unread" -> "未读消息"
            state.filter == "starred" -> "星标消息"
            state.filter == "read" -> "已读消息"
            state.filter == "archived" -> "已归档"
            else -> "收件箱"
        }
    }

    if (filterSheetOpen) {
        FilterBottomSheet(
            channels = state.channels,
            selectedChannel = state.channel,
            selectedPriority = state.priority,
            onApply = { ch, pr ->
                viewModel.setAdvancedFilters(ch, pr)
                filterSheetOpen = false
            },
            onDismiss = { filterSheetOpen = false },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (scrolled) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ),
                title = {
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                onClick = { viewMenuOpen = true },
                                shape = RoundedCornerShape(10.dp),
                                color = androidx.compose.ui.graphics.Color.Transparent,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = headerTitle,
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        Icons.Default.ArrowDropDown,
                                        contentDescription = "切换视图",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ConnectionDot(status = realtimeStatus)
                                    val unread = state.stats?.unread ?: 0
                                    Text(
                                        text = if (unread > 0) "$unread 未读" else "已看完",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = viewMenuOpen,
                            onDismissRequest = { viewMenuOpen = false },
                        ) {
                            FILTERS.forEach { (key, label) ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            fontWeight = if (state.filter == key && state.channel == "all") FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = {
                                        viewMenuOpen = false
                                        viewModel.setAdvancedFilters("all", state.priority)
                                        viewModel.setFilter(key)
                                    },
                                )
                            }
                            if (state.channels.isNotEmpty()) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                state.channels.forEach { ch ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "频道 · ${ch.name}",
                                                fontWeight = if (state.channel == ch.slug) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        },
                                        onClick = {
                                            viewMenuOpen = false
                                            viewModel.applyChannelFilter(ch.slug)
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { searchOpen = !searchOpen }) {
                        Icon(
                            if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "搜索",
                        )
                    }
                    IconButton(onClick = { filterSheetOpen = true }) {
                        BadgedBox(
                            badge = {
                                if (activeFilterCount > 0) {
                                    Badge { Text(activeFilterCount.toString()) }
                                }
                            },
                        ) {
                            Icon(Icons.Default.FilterList, contentDescription = "筛选")
                        }
                    }
                    if ((state.stats?.unread ?: 0) > 0) {
                        IconButton(onClick = { viewModel.markAllRead() }) {
                            Icon(Icons.Default.DoneAll, contentDescription = "全部标为已读")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            AnimatedVisibility(visible = searchOpen || state.query.isNotEmpty()) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    placeholder = { Text("搜索标题或正文…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "清空搜索")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            // 单排 Tags 弱聚合筛选条
            if (state.tags.isNotEmpty() || state.tag != "all") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = state.tag == "all",
                        onClick = { if (state.tag != "all") viewModel.setTag("all") },
                        label = { Text("全部") },
                    )
                    state.tags.forEach { item ->
                        val label = if (item.unread > 0) "#${item.tag} ${item.unread}" else "#${item.tag}"
                        FilterChip(
                            selected = state.tag == item.tag,
                            onClick = { viewModel.setTag(item.tag) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            // 已激活的频道 / 优先级高级筛选条
            if (state.channel != "all" || state.priority != "all") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.channel != "all") {
                        val name = channelMap[state.channel]?.name ?: state.channel
                        InputChip(
                            selected = true,
                            onClick = { viewModel.setAdvancedFilters("all", state.priority) },
                            label = { Text("频道：$name") },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "清除频道筛选", modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                    if (state.priority != "all") {
                        InputChip(
                            selected = true,
                            onClick = { viewModel.setAdvancedFilters(state.channel, "all") },
                            label = { Text("优先级：${priorityLabel(state.priority)}") },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = "清除优先级筛选", modifier = Modifier.size(16.dp))
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { viewModel.refresh() },
                modifier = Modifier.weight(1f),
            ) {
                when {
                    state.loading && state.messages.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }

                    state.messages.isEmpty() -> {
                        EmptyState(
                            icon = Icons.Outlined.Inbox,
                            title = if (state.query.isNotBlank() || activeFilterCount > 0) {
                                "没有匹配的消息"
                            } else {
                                "收件箱很安静"
                            },
                            description = if (state.query.isNotBlank() || activeFilterCount > 0) {
                                "试试调整筛选条件或清空搜索关键词"
                            } else {
                                "来自服务、脚本与智能体的新消息会实时送达这里"
                            },
                            action = if (state.query.isNotBlank() || activeFilterCount > 0) {
                                {
                                    TextButton(onClick = {
                                        viewModel.onQueryChange("")
                                        viewModel.setAdvancedFilters("all", "all")
                                        viewModel.setTag("all")
                                        viewModel.setFilter("all")
                                    }) { Text("重置筛选") }
                                }
                            } else {
                                null
                            },
                        )
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                        ) {
                            items(state.messages, key = { it.id }) { msg ->
                                MessageRow(
                                    message = msg,
                                    channelName = channelMap[msg.channel]?.name ?: msg.channel,
                                    compact = prefs.compactList,
                                    onClick = { onOpenDetail(msg.id) },
                                    onToggleRead = { viewModel.quickToggleRead(msg) },
                                    onToggleStar = { viewModel.quickToggleStar(msg) },
                                    onToggleArchive = { viewModel.quickToggleArchive(msg) },
                                )
                            }
                            if (state.loadingMore) {
                                item(key = "loading-more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                    }
                                }
                            } else if (!state.hasMore && state.messages.isNotEmpty()) {
                                item(key = "end-reached") {
                                    Text(
                                        text = "已加载全部消息",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: Message,
    channelName: String,
    compact: Boolean,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleArchive: () -> Unit,
) {
    val unread = message.status == "unread"
    val archived = message.status == "archived"
    val isHighPriority = message.priority == "critical" || message.priority == "high"
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    var menuOpen by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuOpen = true },
                )
                .padding(horizontal = 16.dp, vertical = if (compact) 10.dp else 13.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box {
                SourceAvatar(sourceName = message.source?.name.orEmpty(), size = 34.dp)
                if (unread) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(cs.surface)
                            .padding(1.5.dp)
                            .clip(CircleShape)
                            .background(cs.primary),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = message.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (unread) cs.onSurface else cs.onSurfaceVariant,
                        textDecoration = if (archived) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = timeAgo(message.created_at),
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }

                if (!compact) {
                    val summary = remember(message.body) { markdownSummary(message.body) }
                    if (summary.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (message.tags.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        message.tags.take(3).forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = cs.primaryContainer.copy(alpha = 0.65f),
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val sourceName = message.source?.name?.takeIf { it.isNotBlank() } ?: "Pulse"
                    Text(
                        text = if (channelName.isNotBlank()) "$sourceName · $channelName" else sourceName,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (message.reply_count > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                Icons.Outlined.ChatBubbleOutline,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = message.reply_count.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }

                    if (archived) {
                        Text(
                            text = "已归档",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }

                    if (message.starred) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = "已加星标",
                            tint = ext.warning,
                            modifier = Modifier.size(15.dp),
                        )
                    }

                    if (isHighPriority) {
                        PriorityBadge(priority = message.priority)
                    } else {
                        PriorityDot(priority = message.priority)
                    }
                }
            }
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            DropdownMenuItem(
                text = { Text(if (unread) "标为已读" else "标为未读") },
                leadingIcon = {
                    Icon(
                        if (unread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread,
                        contentDescription = null,
                    )
                },
                onClick = {
                    menuOpen = false
                    onToggleRead()
                },
            )
            DropdownMenuItem(
                text = { Text(if (message.starred) "取消星标" else "添加星标") },
                leadingIcon = {
                    Icon(
                        if (message.starred) Icons.Default.Star else Icons.Outlined.StarOutline,
                        contentDescription = null,
                    )
                },
                onClick = {
                    menuOpen = false
                    onToggleStar()
                },
            )
            DropdownMenuItem(
                text = { Text(if (archived) "取消归档" else "归档") },
                leadingIcon = {
                    Icon(
                        if (archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                        contentDescription = null,
                    )
                },
                onClick = {
                    menuOpen = false
                    onToggleArchive()
                },
            )
        }
    }

    HorizontalDivider(
        modifier = Modifier.padding(start = 62.dp),
        color = cs.outlineVariant.copy(alpha = 0.45f),
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterBottomSheet(
    channels: List<Channel>,
    selectedChannel: String,
    selectedPriority: String,
    onApply: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var channel by remember(selectedChannel) { mutableStateOf(selectedChannel) }
    var priority by remember(selectedPriority) { mutableStateOf(selectedPriority) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("筛选消息", style = MaterialTheme.typography.titleLarge)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("频道", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = channel == "all",
                        onClick = { channel = "all" },
                        label = { Text("全部频道") },
                    )
                    channels.forEach { ch ->
                        FilterChip(
                            selected = channel == ch.slug,
                            onClick = { channel = ch.slug },
                            label = { Text(ch.name) },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("优先级", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PRIORITIES.forEach { (key, label) ->
                        FilterChip(
                            selected = priority == key,
                            onClick = { priority = key },
                            label = { Text(label) },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { onApply("all", "all") }) { Text("重置") }
                Button(onClick = { onApply(channel, priority) }) { Text("查看结果") }
            }
        }
    }
}
