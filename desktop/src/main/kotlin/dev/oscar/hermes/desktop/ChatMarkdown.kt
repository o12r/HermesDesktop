package dev.oscar.hermes.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.oscar.hermes.Formats
import dev.oscar.hermes.Seg
import java.awt.Desktop
import java.io.File
import java.net.URI

/**
 * Reply body, same feature set as the phone's Markwon view: headings, lists, tables, quotes, rules, bold/italic/
 * strikethrough/inline code, clickable links (Desktop.browse), local images (click to zoom), and fenced / XML / JSON
 * blocks as monospace with a copy button. Segmentation is the shared [Formats.split]; prose is a small custom renderer.
 */
@Composable
fun ChatMarkdown(md: String, copyLabel: String, copyLabelDone: String = "Copied") {
    val segs = remember(md) { Formats.split(md) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (sg in segs) when (sg) {
            is Seg.Md -> if (sg.text.isNotBlank()) SelectionContainer { ProseMarkdown(sg.text) }
            is Seg.Code -> ChatCodeBlock(sg.lang, sg.text, copyLabel, copyLabelDone)
        }
    }
}

// ---------- block model ----------

private sealed interface Blk {
    data class Para(val text: String) : Blk
    data class Head(val level: Int, val text: String) : Blk
    data class Item(val indent: Int, val marker: String, val text: String, val task: Boolean? = null) : Blk
    data class Table(val header: List<String>, val rows: List<List<String>>) : Blk
    data class Quote(val inner: List<Blk>) : Blk
    data class Img(val alt: String, val src: String) : Blk
    data object Rule : Blk
}

private val HEAD = Regex("""^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$""")
private val ITEM = Regex("""^(\s*)([-*+]|\d{1,9}[.)])\s+(.*)$""")
private val TASK = Regex("""^\[([ xX])]\s+([\s\S]*)$""")
private val RULE = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
private val TSEP = Regex("""^\s*\|?\s*:?-{1,}:?\s*(\|\s*:?-{1,}:?\s*)*\|?\s*$""")
private val IMG = Regex("""^\s*!\[([^\]]*)]\(([^)\s]+)(?:\s+"[^"]*")?\)\s*$""")

private fun splitRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
    return s.split(Regex("""(?<!\\)\|""")).map { it.trim().replace("\\|", "|") }
}

private fun startsBlock(l: String, next: String?): Boolean =
    l.isBlank() || HEAD.matches(l) || ITEM.matches(l) || RULE.matches(l) || l.trimStart().startsWith(">") || IMG.matches(l) ||
        (l.contains('|') && next != null && TSEP.matches(next) && next.contains('-'))

private fun parseBlocks(md: String): List<Blk> {
    val lines = md.replace("\r\n", "\n").split('\n')
    val out = ArrayList<Blk>()
    var i = 0
    val listStack = ArrayList<Int>()   // indent widths of the open list levels
    while (i < lines.size) {
        val l = lines[i]
        val next = lines.getOrNull(i + 1)
        if (l.isNotBlank() && !ITEM.matches(l) && !l.startsWith(" ")) listStack.clear()
        when {
            l.isBlank() -> i++
            HEAD.matches(l) -> { val m = HEAD.find(l)!!; out += Blk.Head(m.groupValues[1].length, m.groupValues[2]); i++ }
            RULE.matches(l) -> { out += Blk.Rule; i++ }
            IMG.matches(l) -> { val m = IMG.find(l)!!; out += Blk.Img(m.groupValues[1], m.groupValues[2]); i++ }
            l.contains('|') && next != null && TSEP.matches(next) && next.contains('-') -> {
                val head = splitRow(l); i += 2
                val rows = ArrayList<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) { rows += splitRow(lines[i]); i++ }
                out += Blk.Table(head, rows)
            }
            l.trimStart().startsWith(">") -> {
                val q = ArrayList<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) { q += lines[i].trimStart().removePrefix(">").removePrefix(" "); i++ }
                out += Blk.Quote(parseBlocks(q.joinToString("\n")))
            }
            ITEM.matches(l) -> {
                val m = ITEM.find(l)!!
                val sb = StringBuilder(m.groupValues[3]); i++
                // Continuation lines: indented, not a new block.
                while (i < lines.size && lines[i].isNotBlank() && lines[i].startsWith(" ") && !ITEM.matches(lines[i])) { sb.append('\n').append(lines[i].trim()); i++ }
                val w = m.groupValues[1].replace("\t", "    ").length
                while (listStack.isNotEmpty() && listStack.last() > w) listStack.removeAt(listStack.size - 1)
                if (listStack.isEmpty() || listStack.last() < w) listStack.add(w)
                val body = sb.toString()
                val tm = TASK.find(body)
                out += if (tm != null) Blk.Item(listStack.size - 1, m.groupValues[2], tm.groupValues[2], tm.groupValues[1] != " ")
                       else Blk.Item(listStack.size - 1, m.groupValues[2], body)
            }
            else -> {
                val sb = StringBuilder(l.trimEnd()); i++
                while (i < lines.size && !startsBlock(lines[i], lines.getOrNull(i + 1))) { sb.append('\n').append(lines[i].trimEnd()); i++ }
                out += Blk.Para(sb.toString())
            }
        }
    }
    return out
}

// ---------- inline ----------

private class InlineStyle(val codeBg: Color, val link: Color)

private fun browse(url: String) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(url)) }
}

private fun AnnotatedString.Builder.inline(s: String, st: InlineStyle) {
    var i = 0
    val n = s.length
    fun wordAt(k: Int) = k in 0 until n && s[k].isLetterOrDigit()
    while (i < n) {
        val ch = s[i]
        when {
            ch == '\\' && i + 1 < n && s[i + 1] in "\\`*_{}[]()#+-.!|~>" -> { append(s[i + 1]); i += 2 }
            ch == '`' -> {
                var r = 0; while (i + r < n && s[i + r] == '`') r++
                val tick = "`".repeat(r)
                val e = s.indexOf(tick, i + r)
                if (e > 0) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = st.codeBg)) { append(s.substring(i + r, e).trim()) }
                    i = e + r
                } else { append(tick); i += r }
            }
            s.startsWith("**", i) || (s.startsWith("__", i) && !wordAt(i - 1)) -> {
                val d = s.substring(i, i + 2); val e = s.indexOf(d, i + 2)
                if (e > i + 2) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inline(s.substring(i + 2, e), st) }; i = e + 2 } else { append(d); i += 2 }
            }
            s.startsWith("~~", i) -> {
                val e = s.indexOf("~~", i + 2)
                if (e > i + 2) { withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { inline(s.substring(i + 2, e), st) }; i = e + 2 } else { append("~~"); i += 2 }
            }
            (ch == '*' || ch == '_') && i + 1 < n && !s[i + 1].isWhitespace() && !(ch == '_' && wordAt(i - 1)) -> {
                var e = s.indexOf(ch, i + 1)
                while (e > 0 && (s[e - 1].isWhitespace() || (ch == '_' && wordAt(e + 1)))) e = s.indexOf(ch, e + 1)
                if (e > i + 1) { withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inline(s.substring(i + 1, e), st) }; i = e + 1 } else { append(ch); i++ }
            }
            ch == '!' && i + 1 < n && s[i + 1] == '[' -> {
                // Inline image: shown as its alt text (block-level images render as thumbnails).
                val rb = s.indexOf("](", i + 2); val re = if (rb > 0) s.indexOf(')', rb) else -1
                if (rb > 0 && re > rb) { append(s.substring(i + 2, rb).ifBlank { "image" }); i = re + 1 } else { append(ch); i++ }
            }
            ch == '[' -> {
                val rb = s.indexOf("](", i + 1); val re = if (rb > 0) s.indexOf(')', rb) else -1
                if (rb > 0 && re > rb) {
                    val url = s.substring(rb + 2, re).trim().substringBefore(' ')
                    val label = s.substring(i + 1, rb)
                    link(url, st) { inline(label, st) }
                    i = re + 1
                } else { append(ch); i++ }
            }
            s.startsWith("http://", i) || s.startsWith("https://", i) -> {
                var e = i; while (e < n && !s[e].isWhitespace() && s[e] != '<' && s[e] != '>') e++
                val raw = s.substring(i, e); val url = raw.trimEnd('.', ',', ';', ':', ')', ']', '!', '?', '\'', '"')
                link(url, st) { append(url) }
                append(raw.substring(url.length)); i = e
            }
            else -> { append(ch); i++ }
        }
    }
}

private fun AnnotatedString.Builder.link(url: String, st: InlineStyle, body: AnnotatedString.Builder.() -> Unit) {
    val ann = LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = st.link, textDecoration = TextDecoration.Underline))) { browse(url) }
    withLink(ann) { body() }
}

// ---------- rendering ----------

@Composable
private fun ProseMarkdown(text: String) {
    val blocks = remember(text) { parseBlocks(text) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { blocks.forEach { Block(it) } }
}

@Composable
private fun rich(s: String): AnnotatedString {
    val st = InlineStyle(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.primary)
    return remember(s, st.codeBg, st.link) { buildAnnotatedString { inline(s, st) } }
}

@Composable
private fun Block(b: Blk) {
    when (b) {
        is Blk.Para -> Text(rich(b.text), style = MaterialTheme.typography.bodyMedium)
        is Blk.Head -> Text(rich(b.text), fontWeight = FontWeight.Bold, style = when (b.level) {
            1 -> MaterialTheme.typography.titleLarge
            2 -> MaterialTheme.typography.titleMedium
            3 -> MaterialTheme.typography.titleSmall
            else -> MaterialTheme.typography.bodyMedium
        })
        is Blk.Item -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
            val ordered = b.marker.first().isDigit()
            val bullet = when { b.task == true -> "\u2611"; b.task == false -> "\u2610"; ordered -> b.marker; b.indent % 3 == 0 -> "\u2022"; b.indent % 3 == 1 -> "\u25E6"; else -> "\u25AA" }
            Text(bullet, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(if (ordered && b.task == null) 28.dp else 20.dp))
            Text(rich(b.text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                color = if (b.task == true) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
        }
        is Blk.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
            Column(Modifier.padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { b.inner.forEach { Block(it) } }
        }
        Blk.Rule -> HorizontalDivider()
        is Blk.Img -> {
            val f = remember(b.src) { localImage(b.src) }
            if (f != null) ImageThumb(f) else Text(b.alt.ifBlank { b.src }, style = MaterialTheme.typography.labelMedium)
        }
        is Blk.Table -> TableBlock(b)
    }
}

@Composable
private fun TableBlock(t: Blk.Table) {
    val cols = maxOf(t.header.size, t.rows.maxOfOrNull { it.size } ?: 0)
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(Modifier.fillMaxWidth().border(1.dp, line)) {
        @Composable
        fun row(cells: List<String>, header: Boolean) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).then(if (header) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest) else Modifier)) {
                for (c in 0 until cols) Box(Modifier.weight(1f).fillMaxHeight().border(0.5.dp, line).padding(6.dp)) {
                    Text(rich(cells.getOrElse(c) { "" }), style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (header) FontWeight.Bold else null))
                }
            }
        }
        row(t.header, true)
        t.rows.forEach { row(it, false) }
    }
}

/** A local image path or file: URI (what the PC agent writes), or null when it is not an existing file. */
internal fun localImage(src: String): File? {
    val f = runCatching { if (src.startsWith("file:")) File(URI(src)) else File(src) }.getOrNull() ?: return null
    return f.takeIf { it.isFile && isImageName(it.name) }
}

internal fun isImageName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")

/** Code/data block: language label, copy button, selectable monospace text that scrolls sideways. */
@Composable
fun ChatCodeBlock(lang: String, code: String, copyLabel: String, copyLabelDone: String = "Copied") {
    val clip = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1500); copied = false } }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(lang.ifBlank { "text" }.uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = { clip.setText(AnnotatedString(code)); copied = true }) {
                    Text(if (copied) "\u2713 " + copyLabelDone else copyLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
            SelectionContainer {
                Text(code, fontFamily = FontFamily.Monospace, softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()))
            }
        }
    }
}
