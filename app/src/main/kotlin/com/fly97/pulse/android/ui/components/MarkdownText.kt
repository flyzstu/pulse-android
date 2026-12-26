package com.fly97.pulse.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fly97.pulse.android.ui.copyToClipboard

/** 轻量级 GFM 块级节点（零第三方依赖，可单测）。 */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class CodeBlock(val language: String, val code: String) : MdBlock
    data class Blockquote(val text: String) : MdBlock
    data class BulletList(val items: List<String>) : MdBlock
    data class OrderedList(val items: List<Pair<String, String>>) : MdBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

/** 将 Markdown 文本解析为块级节点列表（支持标题、代码块、引用、列表、分隔线、GFM 表格）。 */
fun parseMarkdownBlocks(content: String): List<MdBlock> {
    val lines = content.replace("\r\n", "\n").split("\n")
    val blocks = mutableListOf<MdBlock>()
    var i = 0

    while (i < lines.size) {
        val raw = lines[i]
        val trimmed = raw.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // Fenced code block
        if (trimmed.startsWith("```")) {
            val lang = trimmed.removePrefix("```").trim()
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size) i++ // consume closing fence
            blocks.add(MdBlock.CodeBlock(lang, codeLines.joinToString("\n")))
            continue
        }

        // Horizontal rule
        if (trimmed.matches(RULE_REGEX)) {
            blocks.add(MdBlock.Rule)
            i++
            continue
        }

        // Heading
        val headingMatch = Regex("^(#{1,6})\\s+(.+)$").find(trimmed)
        if (headingMatch != null) {
            blocks.add(MdBlock.Heading(headingMatch.groupValues[1].length, headingMatch.groupValues[2].trim()))
            i++
            continue
        }

        // GFM Table (header row + separator row like |---|---|)
        if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
            val headers = splitTableRow(raw)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
                rows.add(splitTableRow(lines[i]))
                i++
            }
            blocks.add(MdBlock.Table(headers, rows))
            continue
        }

        // Blockquote
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                i++
            }
            blocks.add(MdBlock.Blockquote(quoteLines.joinToString("\n")))
            continue
        }

        // Unordered list
        if (trimmed.matches(Regex("^[-*+]\\s+.+$"))) {
            val items = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().matches(Regex("^[-*+]\\s+.+$"))) {
                items.add(lines[i].trim().replaceFirst(Regex("^[-*+]\\s+"), ""))
                i++
            }
            blocks.add(MdBlock.BulletList(items))
            continue
        }

        // Ordered list
        if (trimmed.matches(Regex("^\\d+\\.\\s+.+$"))) {
            val items = mutableListOf<Pair<String, String>>()
            while (i < lines.size) {
                val m = Regex("^(\\d+\\.)\\s+(.+)$").find(lines[i].trim()) ?: break
                items.add(m.groupValues[1] to m.groupValues[2])
                i++
            }
            blocks.add(MdBlock.OrderedList(items))
            continue
        }

        // Paragraph: consume consecutive plain lines
        val paraLines = mutableListOf<String>()
        while (i < lines.size) {
            val l = lines[i].trim()
            if (l.isEmpty() ||
                l.startsWith("```") ||
                l.startsWith(">") ||
                l.matches(Regex("^#{1,6}\\s+.+$")) ||
                l.matches(Regex("^[-*+]\\s+.+$")) ||
                l.matches(Regex("^\\d+\\.\\s+.+$")) ||
                l.matches(RULE_REGEX) ||
                (l.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1]))
            ) {
                break
            }
            paraLines.add(lines[i].trim())
            i++
        }
        if (paraLines.isNotEmpty()) {
            blocks.add(MdBlock.Paragraph(paraLines.joinToString("\n")))
        }
    }

    return blocks
}

private val RULE_REGEX = Regex("^([-*_])(?:\\s*\\1){2,}$")

private fun isTableSeparator(line: String): Boolean {
    val t = line.trim().removePrefix("|").removeSuffix("|")
    if (t.isBlank()) return false
    val cols = t.split("|")
    return cols.isNotEmpty() && cols.all { it.trim().matches(Regex("^:?-{3,}:?$")) }
}

private fun splitTableRow(line: String): List<String> =
    line.trim()
        .removePrefix("|")
        .removeSuffix("|")
        .split("|")
        .map { it.trim() }

/** 渲染行内 Markdown：粗体、斜体、删除线、行内代码、链接。 */
fun buildInlineMarkdown(
    text: String,
    primaryColor: Color,
    codeBgColor: Color,
    codeFgColor: Color,
): AnnotatedString {
    val tokenRegex = Regex(
        "(`[^`]+`)|" +
            "(\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\))|" +
            "(\\*\\*([^*]+)\\*\\*)|" +
            "(~~([^~]+)~~)|" +
            "(\\*([^*]+)\\*)|" +
            "(https?://[^\\s<]+)",
    )
    return buildAnnotatedString {
        var lastIndex = 0
        for (match in tokenRegex.findAll(text)) {
            if (match.range.first > lastIndex) {
                append(text.substring(lastIndex, match.range.first))
            }
            when {
                match.groups[1] != null -> {
                    val code = match.groups[1]!!.value.removeSurrounding("`")
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            background = codeBgColor,
                            color = codeFgColor,
                        ),
                    )
                    append(" $code ")
                    pop()
                }
                match.groups[2] != null -> {
                    val label = match.groups[3]!!.value
                    val url = match.groups[4]!!.value
                    pushLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = primaryColor,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            ),
                        ),
                    )
                    append(label)
                    pop()
                }
                match.groups[5] != null -> {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(match.groups[6]!!.value)
                    pop()
                }
                match.groups[7] != null -> {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    append(match.groups[8]!!.value)
                    pop()
                }
                match.groups[9] != null -> {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(match.groups[10]!!.value)
                    pop()
                }
                match.groups[11] != null -> {
                    val url = match.groups[11]!!.value
                    pushLink(
                        LinkAnnotation.Url(
                            url = url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = primaryColor,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            ),
                        ),
                    )
                    append(url)
                    pop()
                }
            }
            lastIndex = match.range.last + 1
        }
        if (lastIndex < text.length) {
            append(text.substring(lastIndex))
        }
    }
}

/** 对齐 Web 端 Markdown 渲染样式（标题、表格局部横滑、代码块复制、引用、列表、行内格式）。 */
@Composable
fun MarkdownText(
    content: String,
    modifier: Modifier = Modifier,
    onCopied: ((String) -> Unit)? = null,
) {
    val blocks = remember(content) { parseMarkdownBlocks(content) }
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current

    SelectionContainer(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = buildInlineMarkdown(
                                block.text,
                                cs.primary,
                                cs.surfaceContainerHigh,
                                cs.onSurface,
                            ),
                            style = style,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface,
                        )
                    }

                    is MdBlock.Paragraph -> {
                        Text(
                            text = buildInlineMarkdown(
                                block.text,
                                cs.primary,
                                cs.surfaceContainerHigh,
                                cs.onSurface,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            lineHeight = 24.sp,
                            color = cs.onSurface,
                        )
                    }

                    is MdBlock.CodeBlock -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = cs.surfaceContainerHigh,
                            border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = block.language.ifBlank { "code" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                    IconButton(
                                        onClick = {
                                            copyToClipboard(context, "code", block.code)
                                            onCopied?.invoke("已复制代码")
                                        },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.ContentCopy,
                                            contentDescription = "复制代码",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                ) {
                                    Text(
                                        text = block.code,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        color = cs.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    is MdBlock.Blockquote -> {
                        val borderColor = cs.primary.copy(alpha = 0.55f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                    drawLine(
                                        color = borderColor,
                                        start = Offset(0f, 0f),
                                        end = Offset(0f, size.height),
                                        strokeWidth = 3.dp.toPx(),
                                    )
                                }
                                .padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                        ) {
                            Text(
                                text = buildInlineMarkdown(
                                    block.text,
                                    cs.primary,
                                    cs.surfaceContainerHigh,
                                    cs.onSurface,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }

                    is MdBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEach { item ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = cs.primary,
                                        modifier = Modifier.width(18.dp),
                                    )
                                    Text(
                                        text = buildInlineMarkdown(
                                            item,
                                            cs.primary,
                                            cs.surfaceContainerHigh,
                                            cs.onSurface,
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        lineHeight = 23.sp,
                                        color = cs.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    is MdBlock.OrderedList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEach { (num, item) ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = num,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.widthIn(min = 24.dp),
                                    )
                                    Text(
                                        text = buildInlineMarkdown(
                                            item,
                                            cs.primary,
                                            cs.surfaceContainerHigh,
                                            cs.onSurface,
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        lineHeight = 23.sp,
                                        color = cs.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    is MdBlock.Table -> {
                        val colCount = maxOf(
                            block.headers.size,
                            block.rows.maxOfOrNull { it.size } ?: 0,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, cs.outlineVariant, RoundedCornerShape(12.dp))
                                .background(cs.surfaceContainerLow)
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(cs.surfaceContainerHigh),
                                ) {
                                    for (c in 0 until colCount) {
                                        Text(
                                            text = buildInlineMarkdown(
                                                block.headers.getOrElse(c) { "" },
                                                cs.primary,
                                                cs.surfaceContainerHighest,
                                                cs.onSurface,
                                            ),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier
                                                .widthIn(min = 96.dp, max = 220.dp)
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                HorizontalDivider(color = cs.outlineVariant)
                                block.rows.forEachIndexed { idx, row ->
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        for (c in 0 until colCount) {
                                            Text(
                                                text = buildInlineMarkdown(
                                                    row.getOrElse(c) { "" },
                                                    cs.primary,
                                                    cs.surfaceContainerHigh,
                                                    cs.onSurface,
                                                ),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = cs.onSurface,
                                                modifier = Modifier
                                                    .widthIn(min = 96.dp, max = 220.dp)
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                            )
                                        }
                                    }
                                    if (idx < block.rows.lastIndex) {
                                        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))
                                    }
                                }
                            }
                        }
                    }

                    MdBlock.Rule -> {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 4.dp),
                            color = cs.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}
