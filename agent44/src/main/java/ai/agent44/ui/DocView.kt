package ai.agent44.ui

import ai.agent44.R
import ai.agent44.model.Doc
import ai.agent44.model.DocNode
import ai.agent44.model.MediaResolver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Renders a [Doc] (help articles, changelog updates, posts, What's New) natively: the
 * content contract's nodes and marks. Unknown blocks show their text; links open only
 * when the SDK allows them.
 */
@Composable
internal fun DocView(doc: Doc, media: MediaResolver, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (node in doc.content) Block(node, media)
    }
}

@Composable
private fun Blocks(nodes: List<DocNode>, media: MediaResolver, spacing: Int = 10) {
    Column(verticalArrangement = Arrangement.spacedBy(spacing.dp)) { for (n in nodes) Block(n, media) }
}

@Composable
private fun Block(node: DocNode, media: MediaResolver) {
    val palette = LocalPalette.current
    when (node.type) {
        "paragraph" -> if (node.content.isNotEmpty()) InlineText(node, 16, palette.text)
        "heading" -> {
            val level = (node.intAttr("level") ?: 2).coerceIn(1, 4)
            val size = when (level) { 1 -> 24; 2 -> 20; 3 -> 18; else -> 16 }
            Box(Modifier.padding(top = 6.dp).semantics { heading() }) { InlineText(node, size, palette.text, FontWeight.SemiBold) }
        }
        "bulletList", "orderedList" -> ListBlock(node, media)
        "blockquote" -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(palette.border))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) { Blocks(node.content, media) }
        }
        "codeBlock" -> Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(palette.chip).horizontalScroll(rememberScrollState()).padding(12.dp),
        ) { Text(node.plainText, fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = palette.text) }
        "horizontalRule" -> HorizontalDivider(Modifier.padding(vertical = 8.dp), color = palette.border)
        "image" -> ImageBlock(node, media)
        "callout" -> Callout(node, media)
        "embed" -> Embed(node)
        "table" -> Table(node)
        "variant" -> Blocks(node.content, media)
        else -> {
            val plain = node.plainText.trim()
            if (plain.isNotEmpty()) Text(plain, fontSize = 16.sp, color = palette.text)
        }
    }
}

@Composable
private fun InlineText(node: DocNode, size: Int, color: Color, weight: FontWeight = FontWeight.Normal) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val text = buildAnnotatedString { appendInline(node.content, palette.brandText, palette.chip) { url -> scope.openLink(url) } }
    Text(text, fontSize = size.sp, lineHeight = (size * 1.45f).sp, color = color, fontWeight = weight)
}

private fun AnnotatedString.Builder.appendInline(nodes: List<DocNode>, linkColor: Color, codeBackground: Color, open: (String) -> Unit) {
    for (n in nodes) {
        when (n.type) {
            "text" -> {
                var style = SpanStyle()
                var href: String? = null
                for (mark in n.marks) {
                    style = when (mark.type) {
                        "bold" -> style.merge(SpanStyle(fontWeight = FontWeight.Bold))
                        "italic" -> style.merge(SpanStyle(fontStyle = FontStyle.Italic))
                        "underline" -> style.merge(SpanStyle(textDecoration = TextDecoration.Underline))
                        "strike" -> style.merge(SpanStyle(textDecoration = TextDecoration.LineThrough))
                        "code" -> style.merge(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground))
                        "link" -> {
                            href = mark.href
                            style
                        }
                        else -> style
                    }
                }
                val link = href
                if (link != null && !link.startsWith("#")) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = link,
                            styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                            linkInteractionListener = { open(link) },
                        ),
                    ) { withStyle(style) { append(n.text.orEmpty()) } }
                } else {
                    withStyle(style) { append(n.text.orEmpty()) }
                }
            }
            "hardBreak" -> append("\n")
            else -> appendInline(n.content, linkColor, codeBackground, open)
        }
    }
}

@Composable
private fun ListBlock(node: DocNode, media: MediaResolver) {
    val palette = LocalPalette.current
    val ordered = node.type == "orderedList"
    val start = node.intAttr("start") ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        node.content.filter { it.type == "listItem" }.forEachIndexed { i, item ->
            Row {
                Text(
                    if (ordered) "${start + i}." else "•",
                    modifier = Modifier.widthIn(min = 22.dp),
                    fontSize = 16.sp,
                    color = palette.muted,
                    textAlign = TextAlign.End,
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) { Blocks(item.content, media, spacing = 6) }
            }
        }
    }
}

@Composable
private fun ImageBlock(node: DocNode, media: MediaResolver) {
    val palette = LocalPalette.current
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val px = with(density) { maxWidth.roundToPx() }
        val url = media.resolve(node.attr("src"), px) ?: return@BoxWithConstraints
        val alt = node.attr("alt")
        Column {
            RemoteImage(
                url, alt,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.FillWidth,
                targetPx = px,
                placeholder = { Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(palette.chip)) },
            )
            node.attr("title")?.takeIf { it.isNotEmpty() }?.let {
                Text(it, Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 13.sp, color = palette.muted, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Callout(node: DocNode, media: MediaResolver) {
    val palette = LocalPalette.current
    val (glyph, color) = when (node.attr("tone")) {
        "tip" -> Glyphs.sparkle to Color(0xFF2E7D32)
        "warning" -> Glyphs.error to Color(0xFFB26A00)
        "danger" -> Glyphs.error to palette.danger
        else -> Glyphs.info to palette.brandText
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(10.dp)).padding(12.dp),
    ) {
        Box(Modifier.padding(top = 2.dp, end = 10.dp)) { GlyphIcon(glyph, 20.dp, color) }
        Box(Modifier.weight(1f)) { Blocks(node.content, media, spacing = 8) }
    }
}

@Composable
private fun Embed(node: DocNode) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val id = node.attr("id") ?: return
    val (url, thumbnail, label) = when (node.attr("provider")) {
        "youtube" -> Triple("https://www.youtube.com/watch?v=$id", "https://img.youtube.com/vi/$id/hqdefault.jpg", "YouTube")
        "vimeo" -> Triple("https://vimeo.com/$id", null, "Vimeo")
        "loom" -> Triple("https://www.loom.com/share/$id", null, "Loom")
        else -> return
    }
    val description = scope.strings.get(R.string.a44_play_video, label)
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color(0xFF111111))
            .clickable(role = Role.Button) { scope.openLink(url) }.semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) RemoteImage(thumbnail, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Box(Modifier.size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            GlyphIcon(Glyphs.play, 32.dp, Color.White)
        }
    }
    Spacer(Modifier.height(0.dp).background(palette.page))
}

@Composable
private fun Table(node: DocNode) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Column(Modifier.border(1.dp, palette.border, RoundedCornerShape(6.dp))) {
            node.content.filter { it.type == "tableRow" }.forEach { row ->
                Row {
                    row.content.forEach { cell ->
                        val header = cell.type == "tableHeader"
                        Box(
                            Modifier.widthIn(min = 96.dp, max = 260.dp).border(0.5.dp, palette.border)
                                .background(if (header) palette.chip else Color.Transparent).padding(8.dp),
                        ) {
                            Text(cell.plainText.trim(), fontSize = 14.sp, color = palette.text, fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}
