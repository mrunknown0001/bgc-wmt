package com.wmt.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.wmt.app.domain.im.FormatNode
import com.wmt.app.domain.im.parseMessage

/**
 * A message body with its formatting: markers become bold, italic, strikethrough and
 * code; links are tappable; a code block scrolls sideways rather than wrapping. Line
 * breaks are kept. The body is never read as HTML or Markdown.
 */
@Composable
fun MessageText(
    body: String,
    color: Color,
    modifier: Modifier = Modifier,
    linkColor: Color = MaterialTheme.colorScheme.primary,
) {
    val codeBackground = color.copy(alpha = CODE_TINT)
    val blocks = remember(body, color, codeBackground, linkColor) {
        toBlocks(parseMessage(body), codeBackground, linkColor)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        blocks.forEach { block ->
            when (block) {
                is Block.Inline -> Text(block.text, color = color, style = MaterialTheme.typography.bodyLarge)
                is Block.Code -> Text(
                    block.text,
                    color = color,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    softWrap = false,
                    modifier = Modifier
                        .background(codeBackground, RoundedCornerShape(6.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp),
                )
            }
        }
    }
}

private sealed interface Block {
    data class Inline(val text: AnnotatedString) : Block
    data class Code(val text: String) : Block
}

private fun toBlocks(nodes: List<FormatNode>, codeBackground: Color, linkColor: Color): List<Block> {
    val blocks = mutableListOf<Block>()
    var run = mutableListOf<FormatNode>()
    fun flush() {
        if (run.isNotEmpty()) {
            blocks += Block.Inline(buildAnnotatedString { appendNodes(run, codeBackground, linkColor) })
            run = mutableListOf()
        }
    }
    for (node in nodes) {
        if (node is FormatNode.CodeBlock) {
            flush()
            blocks += Block.Code(node.text)
        } else {
            run += node
        }
    }
    flush()
    return blocks
}

private fun AnnotatedString.Builder.appendNodes(nodes: List<FormatNode>, codeBackground: Color, linkColor: Color) {
    nodes.forEach { node ->
        when (node) {
            is FormatNode.Text -> append(node.text)
            is FormatNode.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                appendNodes(node.children, codeBackground, linkColor)
            }
            is FormatNode.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                appendNodes(node.children, codeBackground, linkColor)
            }
            is FormatNode.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                appendNodes(node.children, codeBackground, linkColor)
            }
            is FormatNode.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) {
                append(node.text)
            }
            is FormatNode.CodeBlock -> append(node.text)
            is FormatNode.Link -> withLink(
                LinkAnnotation.Url(
                    node.url,
                    TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                ),
            ) { append(node.text) }
        }
    }
}

private const val CODE_TINT = 0.08f
