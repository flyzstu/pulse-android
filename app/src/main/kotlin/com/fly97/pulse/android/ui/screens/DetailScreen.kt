package com.fly97.pulse.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import com.fly97.pulse.android.ui.formatTime
import kotlinx.serialization.encodeToString
import com.fly97.pulse.android.ui.priorityLabel
import com.fly97.pulse.android.ui.statusLabel
import com.fly97.pulse.android.ui.viewmodels.DetailViewModel
import kotlinx.serialization.json.Json

private val payloadPrinter = Json { prettyPrint = true }

@OptIn(ExperimentalMaterial3Api::class)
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
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("消息详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = { viewModel.toggleStar() }) {
                        val starred = state.message?.starred == true
                        Icon(
                            if (starred) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (starred) "取消星标" else "加星标",
                            tint = if (starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val message = state.message
        when {
            state.loading && message == null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            message == null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("无法加载消息", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { viewModel.refresh() }) { Text("重试") }
            }

            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(text = priorityLabel(message.priority))
                    Chip(text = statusLabel(message.status))
                    Chip(text = message.channel)
                }
                Spacer(Modifier.height(12.dp))
                Text(message.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "来源 ${message.source?.name ?: "未知来源"} · ${formatTime(message.created_at)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                message.body?.takeIf { it.isNotBlank() }?.let { body ->
                    Spacer(Modifier.height(16.dp))
                    Text(body, style = MaterialTheme.typography.bodyLarge)
                }
                message.payload?.let { payload ->
                    Spacer(Modifier.height(16.dp))
                    Text("载荷", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = runCatching { payloadPrinter.encodeToString(payload) }
                            .getOrDefault(payload.toString()),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small)
                            .padding(12.dp),
                    )
                }

                Spacer(Modifier.height(24.dp))
                val working = state.working
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (message.status == "unread") {
                        FilledTonalButton(
                            onClick = { viewModel.setStatus("read") },
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Done, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                            Text("标为已读")
                        }
                    } else if (message.status == "read") {
                        OutlinedButton(
                            onClick = { viewModel.setStatus("unread") },
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("标为未读") }
                    }
                    if (message.status == "archived") {
                        OutlinedButton(
                            onClick = { viewModel.setStatus(if (message.read_at != null) "read" else "unread") },
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Unarchive, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                            Text("取消归档")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { viewModel.setStatus("archived") },
                            enabled = !working,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                            Text("归档")
                        }
                    }
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        enabled = !working,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (working) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressSpinner()
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun LinearProgressSpinner() {
    androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
}
