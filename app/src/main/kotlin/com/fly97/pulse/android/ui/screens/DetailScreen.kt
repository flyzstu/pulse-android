package com.fly97.pulse.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.data.model.Message
import com.fly97.pulse.android.data.model.Reply
import com.fly97.pulse.android.ui.components.MarkdownText
import com.fly97.pulse.android.ui.components.PriorityBadge
import com.fly97.pulse.android.ui.components.SourceAvatar
import com.fly97.pulse.android.ui.components.StatusBadge
import com.fly97.pulse.android.ui.copyToClipboard
import com.fly97.pulse.android.ui.formatFullTime
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.viewmodels.DetailViewModel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private val payloadPrinter = Json { prettyPrint = true }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    messageId: String,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    viewModel: DetailViewModel = viewModel(factory = DetailViewModel.factory(messageId)),
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var replyDraft by remember { mutableStateOf("") }
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    LaunchedEffect(state.expired) {
        if (state.expired) onSessionExpired()
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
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

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除消息") },
            text = { Text("删除后仅保留服务端软删除标记，确认删除这条消息？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.delete()
                    },
                ) { Text("删除", color = cs.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    val message = state.message

    Scaffold(
        containerColor = cs.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.surfaceContainer),
                title = { Text("收件箱", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (message != null) {
                        val isUnread = message.status == "unread"
                        val isArchived = message.status == "archived"
                        IconButton(
                            onClick = { viewModel.setStatus(if (isUnread) "read" else "unread") },
                            enabled = !state.working,
                        ) {
                            Icon(
                                if (isUnread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread,
                                contentDescription = if (isUnread) "标为已读" else "标为未读",
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleStar() },
                            enabled = !state.working,
                        ) {
                            Icon(
                                if (message.starred) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = if (message.starred) "取消星标" else "添加星标",
                                tint = if (message.starred) ext.warning else cs.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { viewModel.setStatus(if (isArchived) "unread" else "archived") },
                            enabled = !state.working,
                        ) {
                            Icon(
                                if (isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                contentDescription = if (isArchived) "取消归档" else "归档",
                            )
                        }
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            enabled = !state.working,
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "删除",
                                tint = cs.error,
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (message != null) {
                ReplyComposerBar(
                    draft = replyDraft,
                    onDraftChange = { replyDraft = it },
                    sending = state.sendingReply,
                    onSend = {
                        viewModel.sendReply(replyDraft) { replyDraft = "" }
                    },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.loading && message == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            message == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("无法加载该消息", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { viewModel.refresh() }) { Text("重试") }
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState()),
                ) {
                    // 头部元信息区（对齐 Web MessageDetail header）
                    MessageHeader(
                        message = message,
                        onCopyId = {
                            copyToClipboard(context, "message_id", message.id)
                            viewModel.showNotice("已复制消息 ID")
                        },
                    )

                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))

                    // Markdown 正文 + Payload + 回复线程
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (!message.body.isNullOrBlank()) {
                            MarkdownText(
                                content = message.body,
                                onCopied = { viewModel.showNotice(it) },
                            )
                        }

                        if (message.payload != null && message.payload.isNotEmpty()) {
                            PayloadViewerCard(
                                payload = message.payload,
                                onCopied = { viewModel.showNotice("已复制 Payload JSON") },
                            )
                        }

                        if (state.replies.isNotEmpty() || state.repliesLoading) {
                            ReplyThreadSection(
                                replies = state.replies,
                                hasMore = state.repliesHasMore,
                                loading = state.repliesLoading,
                                onLoadMore = { viewModel.loadReplies(reset = false) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageHeader(
    message: Message,
    onCopyId: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SourceAvatar(sourceName = message.source?.name.orEmpty(), size = 40.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = message.source?.name?.takeIf { it.isNotBlank() } ?: "Pulse",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatFullTime(message.created_at),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = message.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Medium,
            color = cs.onSurface,
        )

        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PriorityBadge(priority = message.priority)
            if (message.channel.isNotBlank()) {
                StatusBadge(
                    text = message.channel,
                    containerColor = cs.secondaryContainer,
                    contentColor = cs.onSecondaryContainer,
                )
            }
            message.tags.forEach { tag ->
                StatusBadge(
                    text = "#$tag",
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                )
            }
            if (message.status == "archived") {
                StatusBadge(
                    text = "已归档",
                    containerColor = cs.surfaceContainerHighest,
                    contentColor = cs.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, cs.outlineVariant),
                color = cs.surface,
                modifier = Modifier.clickable(onClick = onCopyId),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "复制 ID",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = message.id.take(14) + if (message.id.length > 14) "…" else "",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PayloadViewerCard(
    payload: JsonObject,
    onCopied: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val prettyJson = remember(payload) { payloadPrinter.encodeToString(payload) }
    val lineCount = remember(prettyJson) { prettyJson.count { it == '\n' } + 1 }
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                    )
                    Text(
                        text = "Payload ($lineCount 行)",
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        copyToClipboard(context, "payload", prettyJson)
                        onCopied()
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "复制 JSON",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .background(cs.surfaceContainerHigh)
                        .padding(12.dp),
                ) {
                    Text(
                        text = prettyJson,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = cs.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReplyThreadSection(
    replies: List<Reply>,
    hasMore: Boolean,
    loading: Boolean,
    onLoadMore: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))
        Text(
            text = "回复 (${replies.size})",
            style = MaterialTheme.typography.labelLarge,
            color = cs.onSurfaceVariant,
        )
        replies.forEach { reply ->
            val isAgent = reply.author_kind == "agent"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (isAgent) cs.tertiaryContainer else cs.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isAgent) Icons.Outlined.SmartToy else Icons.Outlined.Person,
                        contentDescription = null,
                        tint = if (isAgent) cs.onTertiaryContainer else cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = reply.author_label.ifBlank { if (isAgent) "Agent" else "我" },
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = formatFullTime(reply.created_at),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = reply.body,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 21.sp,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
        if (hasMore) {
            TextButton(onClick = onLoadMore, enabled = !loading) {
                Text(if (loading) "加载中…" else "加载更多回复")
            }
        }
    }
}

@Composable
private fun ReplyComposerBar(
    draft: String,
    onDraftChange: (String) -> Unit,
    sending: Boolean,
    onSend: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column {
            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = { Text("输入回复…") },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = cs.surfaceContainerHigh,
                        unfocusedContainerColor = cs.surfaceContainerHigh,
                        focusedBorderColor = cs.primary,
                        unfocusedBorderColor = cs.surfaceContainerHigh,
                    ),
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(
                    onClick = onSend,
                    enabled = draft.trim().isNotEmpty() && !sending,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .size(44.dp),
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = cs.onPrimary,
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送回复")
                    }
                }
            }
        }
    }
}
