package com.fly97.pulse.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fly97.pulse.android.data.realtime.RealtimeStatus
import com.fly97.pulse.android.ui.priorityLabel
import com.fly97.pulse.android.ui.theme.extendedColors

/** MD3 Filled Section Card（对齐 Web `surface-low` + 16dp 圆角）。 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (title != null || action != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        Spacer(Modifier)
                    }
                    action?.invoke()
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

/** 胶囊徽章（支持语义配色）。 */
@Composable
fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun PriorityBadge(priority: String, modifier: Modifier = Modifier) {
    val ext = MaterialTheme.extendedColors
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (priority) {
        "critical" -> cs.errorContainer to cs.onErrorContainer
        "high" -> ext.warningContainer to ext.onWarningContainer
        "low" -> cs.surfaceContainerHighest to cs.onSurfaceVariant
        else -> cs.secondaryContainer to cs.onSecondaryContainer
    }
    StatusBadge(
        text = priorityLabel(priority),
        containerColor = bg,
        contentColor = fg,
        modifier = modifier,
    )
}

@Composable
fun PriorityDot(priority: String, modifier: Modifier = Modifier) {
    val ext = MaterialTheme.extendedColors
    val cs = MaterialTheme.colorScheme
    val color = when (priority) {
        "critical" -> cs.error
        "high" -> ext.warning
        "low" -> cs.outline
        else -> cs.primary
    }
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun ConnectionDot(status: RealtimeStatus, modifier: Modifier = Modifier) {
    val ext = MaterialTheme.extendedColors
    val cs = MaterialTheme.colorScheme
    val color = when (status) {
        RealtimeStatus.CONNECTED -> ext.success
        RealtimeStatus.CONNECTING, RealtimeStatus.BACKOFF -> ext.warning
        RealtimeStatus.IDLE -> cs.outline
    }
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}

/** 根据来源名渲染一致的 MD3 圆形图标头像。 */
@Composable
fun SourceAvatar(
    sourceName: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val lower = sourceName.lowercase()
    val icon: ImageVector = when {
        listOf("agent", "claude", "codex", "gemini", "bot", "t3").any { it in lower } ->
            Icons.Outlined.SmartToy
        listOf("ci", "git", "build", "deploy", "k8s", "kube").any { it in lower } ->
            Icons.Outlined.Terminal
        listOf("server", "node", "db", "monitor", "alert").any { it in lower } ->
            Icons.Outlined.Dns
        else -> Icons.Outlined.Public
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

/** 统一 MD3 空状态占位。 */
@Composable
fun EmptyState(
    title: String,
    description: String? = null,
    icon: ImageVector = Icons.Outlined.NotificationsNone,
    action: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}
