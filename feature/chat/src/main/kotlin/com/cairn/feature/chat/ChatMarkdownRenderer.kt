package com.cairn.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cairn.core.ui.theme.CairnMonoStyle
import com.cairn.core.ui.theme.CairnThemeTokens
import com.cairn.domain.catalog.MarkdownSanitizer
import com.cairn.domain.model.SanitizedMarkdownBlock

/**
 * Renders streaming or persisted assistant Markdown safely via [MarkdownSanitizer],
 * with syntax-highlighted fenced code blocks and a one-tap copy button.
 */
@Composable
fun ChatMarkdownMessage(rawMarkdown: String, onCopyCode: (String) -> Unit, modifier: Modifier = Modifier) {
    val sanitizer = remember { MarkdownSanitizer() }
    val normalized = remember(rawMarkdown) { normalizeStreamingFences(rawMarkdown) }
    val blocks = remember(normalized) { sanitizer.sanitize(normalized).blocks }

    if (blocks.isEmpty()) {
        Text(
            text = rawMarkdown,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is SanitizedMarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    Text(
                        text = block.text,
                        style = style,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                is SanitizedMarkdownBlock.Paragraph -> {
                    Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                is SanitizedMarkdownBlock.BulletItem -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = block.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is SanitizedMarkdownBlock.Quote -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                        )
                        Text(
                            text = block.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                is SanitizedMarkdownBlock.CodeBlock -> {
                    HighlightedCodeCard(
                        language = block.language,
                        code = block.code,
                        onCopyCode = { onCopyCode(block.code) },
                    )
                }
                SanitizedMarkdownBlock.Divider -> {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun HighlightedCodeCard(language: String?, code: String, onCopyCode: () -> Unit) {
    val ext = CairnThemeTokens.extendedColors
    val keywordColor = MaterialTheme.colorScheme.primary
    val stringColor = ext.offlineReady
    val commentColor = MaterialTheme.colorScheme.onSurfaceVariant
    val numberColor = ext.warning
    val baseColor = MaterialTheme.colorScheme.onSurface

    val highlighted = remember(code, keywordColor, stringColor, commentColor, numberColor, baseColor) {
        highlightCode(
            code = code,
            baseColor = baseColor,
            keywordColor = keywordColor,
            stringColor = stringColor,
            commentColor = commentColor,
            numberColor = numberColor,
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_code_block"),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = language?.lowercase().orEmpty().ifEmpty { "code" },
                    style = CairnMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(
                    onClick = onCopyCode,
                    modifier = Modifier.testTag("chat_copy_code_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.chat_copy_code_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(
                text = highlighted,
                style = CairnMonoStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 6.dp),
            )
        }
    }
}

internal fun normalizeStreamingFences(raw: String): String {
    val fenceCount = Regex("""^```""", RegexOption.MULTILINE).findAll(raw).count()
    return if (fenceCount % 2 == 1) "$raw\n```" else raw
}

internal fun highlightCode(
    code: String,
    baseColor: Color,
    keywordColor: Color,
    stringColor: Color,
    commentColor: Color,
    numberColor: Color,
): AnnotatedString = buildAnnotatedString {
    append(code)
    addStyle(SpanStyle(color = baseColor), 0, code.length)

    NUMBER_REGEX.findAll(code).forEach { match ->
        addStyle(SpanStyle(color = numberColor), match.range.first, match.range.last + 1)
    }
    KEYWORD_REGEX.findAll(code).forEach { match ->
        addStyle(
            SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold),
            match.range.first,
            match.range.last + 1,
        )
    }
    STRING_REGEX.findAll(code).forEach { match ->
        addStyle(SpanStyle(color = stringColor), match.range.first, match.range.last + 1)
    }
    COMMENT_REGEX.findAll(code).forEach { match ->
        addStyle(SpanStyle(color = commentColor), match.range.first, match.range.last + 1)
    }
}

private val KEYWORD_REGEX = Regex(
    """\b(?:fun|val|var|class|object|interface|data|sealed|when|if|else|for|while|return|suspend|override|""" +
        """private|public|internal|import|package|def|async|await|const|let|function|export|true|false|null|""" +
        """SELECT|FROM|WHERE|INSERT|UPDATE|DELETE|JOIN|ORDER|BY|LIMIT)\b""",
)
private val STRING_REGEX = Regex(""""(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'""")
private val NUMBER_REGEX = Regex("""\b\d+(?:\.\d+)?\b""")
private val COMMENT_REGEX = Regex("""(?://|#).*$""", RegexOption.MULTILINE)
