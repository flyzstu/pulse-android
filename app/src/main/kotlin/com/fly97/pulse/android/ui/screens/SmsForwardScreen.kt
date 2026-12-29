package com.fly97.pulse.android.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fly97.pulse.android.sms.data.SmsForwardStatus
import com.fly97.pulse.android.sms.data.SmsMessageEntity
import com.fly97.pulse.android.sms.data.SmsRuleEntity
import com.fly97.pulse.android.sms.data.SmsRuleType
import com.fly97.pulse.android.sms.shizuku.ShizukuState
import com.fly97.pulse.android.ui.components.SectionCard
import com.fly97.pulse.android.ui.components.StatusBadge
import com.fly97.pulse.android.ui.theme.extendedColors
import com.fly97.pulse.android.ui.viewmodels.SmsForwardViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val smsTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

private fun formatSmsTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(smsTimeFormatter)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmsForwardScreen(
    onBack: () -> Unit,
    viewModel: SmsForwardViewModel = viewModel(factory = SmsForwardViewModel.Factory),
) {
    val config by viewModel.config.collectAsState()
    val ui by viewModel.ui.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val rules by viewModel.rules.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors

    var selectedTab by remember { mutableIntStateOf(0) } // 0=配置, 1=记录, 2=规则
    var editingRule by remember { mutableStateOf<SmsRuleEntity?>(null) }
    var showRuleDialog by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshEnvironment()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshEnvironment()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(ui.notice) {
        ui.notice?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearNotice()
        }
    }
    LaunchedEffect(ui.error) {
        ui.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    if (showRuleDialog) {
        RuleEditDialog(
            existing = editingRule,
            onDismiss = {
                showRuleDialog = false
                editingRule = null
            },
            onSave = { name, type, senderKw, bodyKw, useRegex, extraTags ->
                viewModel.saveRule(
                    existingId = editingRule?.id ?: 0L,
                    name = name,
                    type = type,
                    senderKeyword = senderKw,
                    contentKeyword = bodyKw,
                    useRegex = useRegex,
                    extraTags = extraTags,
                )
                showRuleDialog = false
                editingRule = null
            },
        )
    }

    Scaffold(
        containerColor = cs.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.surface),
                title = { Text("本机短信源", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.triggerCatchUpNow() },
                        enabled = !ui.working && config.enabled,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "立即回扫补发")
                    }
                },
            )
        },
        floatingActionButton = {
            if (selectedTab == 2) {
                FloatingActionButton(
                    onClick = {
                        editingRule = null
                        showRuleDialog = true
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = "新增规则")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val tabTitles = listOf("配置", "记录 (${messages.size})", "规则 (${rules.size})")
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                tabTitles.forEachIndexed { idx, label ->
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabTitles.size),
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                    ) { Text(label, maxLines = 1) }
                }
            }

            when (selectedTab) {
                0 -> SmsConfigTab(
                    config = config,
                    ui = ui,
                    onToggleEnabled = { next ->
                        if (next && (!ui.hasReceiveSms || !ui.hasReadSms)) {
                            smsPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.RECEIVE_SMS,
                                    Manifest.permission.READ_SMS,
                                    Manifest.permission.READ_PHONE_STATE,
                                    Manifest.permission.READ_PHONE_NUMBERS,
                                ),
                            )
                        }
                        viewModel.setEnabled(next)
                    },
                    onRequestPermissions = {
                        smsPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.RECEIVE_SMS,
                                Manifest.permission.READ_SMS,
                                Manifest.permission.READ_PHONE_STATE,
                                Manifest.permission.READ_PHONE_NUMBERS,
                            ),
                        )
                    },
                    onBindChannel = { viewModel.bindChannel(it) },
                    onSaveTags = viewModel::updateTagOptions,
                    onSetForwardAll = viewModel::setForwardAll,
                    onSetDirectForward = viewModel::setDirectForward,
                    onSetCatchUpReplay = viewModel::setCatchUpReplay,
                    onRequestShizuku = viewModel::requestShizukuPermission,
                    onGrantShizuku = viewModel::grantViaShizuku,
                    onCatchUpNow = viewModel::triggerCatchUpNow,
                    onDeduplicate = viewModel::deduplicate,
                )

                1 -> SmsRecordsTab(
                    messages = messages,
                    onRetry = viewModel::retryMessage,
                    onClearAll = viewModel::clearHistory,
                )

                else -> SmsRulesTab(
                    rules = rules,
                    onToggle = viewModel::toggleRule,
                    onEdit = {
                        editingRule = it
                        showRuleDialog = true
                    },
                    onDelete = viewModel::deleteRule,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmsConfigTab(
    config: com.fly97.pulse.android.sms.data.SmsForwardConfig,
    ui: com.fly97.pulse.android.ui.viewmodels.SmsForwardUiState,
    onToggleEnabled: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onBindChannel: (com.fly97.pulse.android.data.model.Channel) -> Unit,
    onSaveTags: (String, Boolean, Boolean) -> Unit,
    onSetForwardAll: (Boolean) -> Unit,
    onSetDirectForward: (Boolean) -> Unit,
    onSetCatchUpReplay: (Boolean) -> Unit,
    onRequestShizuku: () -> Unit,
    onGrantShizuku: () -> Unit,
    onCatchUpNow: () -> Unit,
    onDeduplicate: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    var defaultTagsDraft by remember(config.defaultTags) { mutableStateOf(config.defaultTags) }
    var appendSim by remember(config.appendSimSlotTag) { mutableStateOf(config.appendSimSlotTag) }
    var appendOtp by remember(config.appendOtpTag) { mutableStateOf(config.appendOtpTag) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 总开关
        SectionCard(title = "总开关") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("开启本机短信转发", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "广播 + ContentObserver 双监听，已自动防本机自环重复通知",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Switch(checked = config.enabled, onCheckedChange = onToggleEnabled)
            }
        }

        // 2. Pulse 原生目标频道绑定
        SectionCard(title = "转发目标（Pulse 原生）") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (config.tokenReady) {
                        "已绑定：${config.channelName} (${config.channelSlug})"
                    } else {
                        "未绑定频道令牌"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                StatusBadge(
                    text = if (config.tokenReady) "令牌就绪" else "需绑定",
                    containerColor = if (config.tokenReady) ext.successContainer else ext.warningContainer,
                    contentColor = if (config.tokenReady) ext.onSuccessContainer else ext.onWarningContainer,
                )
            }
            if (ui.channels.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("点选频道自动铸造专属发送令牌：", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ui.channels.forEach { ch ->
                        FilterChip(
                            selected = config.channelId == ch.id && config.tokenReady,
                            enabled = !ui.working,
                            onClick = { onBindChannel(ch) },
                            label = { Text("${ch.name} (${ch.slug})") },
                        )
                    }
                }
            }
        }

        // 3. 自动附加 Tags 策略
        SectionCard(title = "自动标签（Tags 弱聚合）") {
            OutlinedTextField(
                value = defaultTagsDraft,
                onValueChange = { defaultTagsDraft = it },
                label = { Text("默认基础标签（逗号分隔，默认 sms）") },
                placeholder = { Text("sms") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = appendSim, onCheckedChange = { appendSim = it })
                Text("自动附加卡槽标签（#sim1 / #sim2）", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = appendOtp, onCheckedChange = { appendOtp = it })
                Text("识别到验证码时自动附加 #otp", style = MaterialTheme.typography.bodySmall)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(onClick = { onSaveTags(defaultTagsDraft, appendSim, appendOtp) }) {
                    Text("保存标签策略")
                }
            }
        }

        // 4. 权限与可选 Shizuku 增强
        SectionCard(title = "权限与 Shizuku 增强（可选）") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusBadge(
                    text = if (ui.hasReceiveSms) "接收短信 ✓" else "接收短信 ✗",
                    containerColor = if (ui.hasReceiveSms) ext.successContainer else cs.errorContainer,
                    contentColor = if (ui.hasReceiveSms) ext.onSuccessContainer else cs.onErrorContainer,
                )
                StatusBadge(
                    text = if (ui.hasReadSms) "读取收件箱 ✓" else "读取收件箱 ✗",
                    containerColor = if (ui.hasReadSms) ext.successContainer else cs.errorContainer,
                    contentColor = if (ui.hasReadSms) ext.onSuccessContainer else cs.onErrorContainer,
                )
                StatusBadge(
                    text = if (ui.hasPhoneState) "双卡槽识别 ✓" else "双卡槽识别 ✗",
                    containerColor = if (ui.hasPhoneState) ext.successContainer else cs.surfaceContainerHighest,
                    contentColor = if (ui.hasPhoneState) ext.onSuccessContainer else cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRequestPermissions) {
                    Text("常规授权")
                }
                when (ui.shizukuState) {
                    ShizukuState.AUTHORIZED -> FilledTonalButton(
                        enabled = !ui.working,
                        onClick = onGrantShizuku,
                    ) { Text("Shizuku 一键放行") }

                    ShizukuState.UNAUTHORIZED -> FilledTonalButton(onClick = onRequestShizuku) {
                        Text("授权 Shizuku")
                    }

                    ShizukuState.UNAVAILABLE -> Text(
                        text = "未检测到 Shizuku（可选）",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Shizuku 已授权时可一键授予 SMS/电话权限、放行 Android 13+ 受限设置与 AppOps 并加入电池白名单；未安装时自动使用常规链路。",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }

        // 5. 转发与回扫策略
        SectionCard(title = "转发与防漏收策略") {
            SwitchRow(
                title = "转发全部短信（黑名单仍优先拦截）",
                subtitle = "关闭后仅转发命中白名单规则的短信",
                checked = config.forwardAll,
                onCheckedChange = onSetForwardAll,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = cs.outlineVariant.copy(alpha = 0.4f))
            SwitchRow(
                title = "即时直发（goAsync 协程）",
                subtitle = "收到广播立刻发出，失败后自动回退 WorkManager 指数退避重试",
                checked = config.directForward,
                onCheckedChange = onSetDirectForward,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = cs.outlineVariant.copy(alpha = 0.4f))
            SwitchRow(
                title = "7 天回扫补发",
                subtitle = "防止国产 ROM 拦截广播漏收，每 15~30 分钟自动补扫系统收件箱",
                checked = config.catchUpReplayEnabled,
                onCheckedChange = onSetCatchUpReplay,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !ui.working && config.enabled, onClick = onCatchUpNow) {
                    Text("立即回扫")
                }
                OutlinedButton(onClick = onDeduplicate) {
                    Text("清理重复记录")
                }
            }
        }

        // 6. SIM 卡槽概览
        ui.simOverview?.let { overview ->
            SectionCard(title = "设备与 SIM 卡槽（${overview.marketName}）") {
                overview.slots.forEach { slot ->
                    val phoneText = slot.phoneNumber?.takeIf { it.isNotBlank() } ?: "未读取到号码"
                    Text(
                        text = "卡槽 ${slot.slotIndex}：${slot.displayName} · $phoneText",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (slot.isPresent) cs.onSurface else cs.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SmsRecordsTab(
    messages: List<SmsMessageEntity>,
    onRetry: (Long) -> Unit,
    onClearAll: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ext = MaterialTheme.extendedColors
    if (messages.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("暂无本机短信转发记录", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text("开启本机短信源并收到新短信后，会在这里展示转发状态与附加标签", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "header-actions") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClearAll) { Text("清空记录", color = cs.error) }
            }
        }
        items(messages, key = { it.id }) { msg ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = msg.sender + (msg.simSlot?.let { " · 卡$it" } ?: ""),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val (statusText, bg, fg) = when (msg.status) {
                            SmsForwardStatus.SUCCESS -> Triple("已转发", ext.successContainer, ext.onSuccessContainer)
                            SmsForwardStatus.PENDING -> Triple("排队中", cs.secondaryContainer, cs.onSecondaryContainer)
                            SmsForwardStatus.FAILED -> Triple("失败", cs.errorContainer, cs.onErrorContainer)
                            SmsForwardStatus.SKIPPED -> Triple("已跳过", cs.surfaceContainerHighest, cs.onSurfaceVariant)
                        }
                        StatusBadge(text = statusText, containerColor = bg, contentColor = fg)
                    }
                    Text(
                        text = msg.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val tagsText = msg.appliedTags.split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString(" ") { "#$it" }
                        Text(
                            text = listOf(formatSmsTime(msg.receivedAt), tagsText).filter { it.isNotEmpty() }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        if (msg.status == SmsForwardStatus.FAILED || msg.status == SmsForwardStatus.PENDING) {
                            TextButton(onClick = { onRetry(msg.id) }) { Text("重试") }
                        }
                    }
                    if (!msg.lastError.isNullOrBlank()) {
                        Text(
                            text = msg.lastError,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SmsRulesTab(
    rules: List<SmsRuleEntity>,
    onToggle: (SmsRuleEntity, Boolean) -> Unit,
    onEdit: (SmsRuleEntity) -> Unit,
    onDelete: (Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    if (rules.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("暂无过滤规则", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text("点击右下角 + 添加白名单（可附加自定义 #tag）或黑名单拦截规则", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(rules, key = { it.id }) { rule ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${if (rule.type == SmsRuleType.BLACKLIST) "[黑名单]" else "[白名单]"} ${rule.name}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val cond = listOfNotNull(
                                rule.senderKeyword.takeIf { it.isNotBlank() }?.let { "发件人:$it" },
                                rule.contentKeyword.takeIf { it.isNotBlank() }?.let { "正文:$it" },
                                rule.extraTags.takeIf { it.isNotBlank() }?.let { "附加标签:$it" },
                            ).joinToString(" · ")
                            if (cond.isNotBlank()) {
                                Text(cond, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                        Switch(checked = rule.enabled, onCheckedChange = { onToggle(rule, it) })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { onEdit(rule) }) { Text("编辑") }
                        IconButton(onClick = { onDelete(rule.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "删除", tint = cs.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleEditDialog(
    existing: SmsRuleEntity?,
    onDismiss: () -> Unit,
    onSave: (String, SmsRuleType, String, String, Boolean, String) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var type by remember { mutableStateOf(existing?.type ?: SmsRuleType.WHITELIST) }
    var senderKw by remember { mutableStateOf(existing?.senderKeyword.orEmpty()) }
    var bodyKw by remember { mutableStateOf(existing?.contentKeyword.orEmpty()) }
    var useRegex by remember { mutableStateOf(existing?.useRegex ?: false) }
    var extraTags by remember { mutableStateOf(existing?.extraTags.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增过滤规则" else "编辑过滤规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        selected = type == SmsRuleType.WHITELIST,
                        onClick = { type = SmsRuleType.WHITELIST },
                    ) { Text("白名单") }
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        selected = type == SmsRuleType.BLACKLIST,
                        onClick = { type = SmsRuleType.BLACKLIST },
                    ) { Text("黑名单") }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称") },
                    placeholder = { Text("例如：银行动账") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = senderKw,
                    onValueChange = { senderKw = it },
                    label = { Text("发件人关键词（留空不限）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bodyKw,
                    onValueChange = { bodyKw = it },
                    label = { Text("正文关键词（留空不限）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == SmsRuleType.WHITELIST) {
                    OutlinedTextField(
                        value = extraTags,
                        onValueChange = { extraTags = it },
                        label = { Text("命中附加标签（可选，逗号分隔）") },
                        placeholder = { Text("例如：bank, otp") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = useRegex, onCheckedChange = { useRegex = it })
                    Text("按正则表达式匹配（忽略大小写）", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, type, senderKw, bodyKw, useRegex, extraTags) }) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
