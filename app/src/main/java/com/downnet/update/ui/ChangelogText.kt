package com.downnet.update.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.downnet.update.ChangelogMarkdown
import com.downnet.update.ChangelogMarkdown.Block
import com.downnet.update.ChangelogMarkdown.Span

/** Renders a release changelog: headings, bullets, inline `code` and **bold**. */
@Composable
fun ChangelogText(markdown: String, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { ChangelogMarkdown.parse(markdown) }
    val codeStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 0.9.em,
        background = MaterialTheme.colorScheme.surfaceContainerHighest,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is Block.Heading -> Text(
                    annotated(block.spans, codeStyle),
                    style = if (block.level <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (index > 0) 10.dp else 0.dp),
                )
                is Block.Bullet -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                    // A text bullet shares the line box of the item, so it sits on the first line at any font scale.
                    Text(
                        "•",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        annotated(block.spans, codeStyle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                is Block.Paragraph -> Text(
                    annotated(block.spans, codeStyle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun annotated(spans: List<Span>, codeStyle: SpanStyle): AnnotatedString = buildAnnotatedString {
    spans.forEach { span ->
        when (span) {
            is Span.Plain -> append(span.text)
            is Span.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(span.text) }
            // Thin spaces pad the tinted background without reflowing the line much.
            is Span.Code -> withStyle(codeStyle) { append(" ${span.text} ") }
        }
    }
}
