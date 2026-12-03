package dev.oscar.hermes.desktop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown as MdRender
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import dev.oscar.hermes.Formats
import dev.oscar.hermes.Seg

/**
 * Reply body: markdown prose (pure-Kotlin renderer, multiplatform-markdown-renderer-m3) plus XML/JSON/code
 * blocks shown monospace, horizontally scrollable and selectable. Segmentation is the shared [Formats.split].
 */
@Composable
fun ChatMarkdown(md: String, copyLabel: String) {
    val segs = remember(md) { Formats.split(md) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (sg in segs) when (sg) {
            is Seg.Md -> if (sg.text.isNotBlank()) ProseMarkdown(sg.text)
            is Seg.Code -> ChatCodeBlock(sg.lang, sg.text, copyLabel)
        }
    }
}

@Composable
private fun ProseMarkdown(text: String) {
    MdRender(
        content = text,
        colors = markdownColor(),
        typography = markdownTypography(),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Code/data block: language label, copy button, selectable monospace text that scrolls sideways. */
@Composable
fun ChatCodeBlock(lang: String, code: String, copyLabel: String) {
    val clip = LocalClipboardManager.current
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(lang.ifBlank { "text" }.uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                TextButton(onClick = { clip.setText(AnnotatedString(code)) }) {
                    Text(copyLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
            SelectionContainer {
                Text(code, fontFamily = FontFamily.Monospace, softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()))
            }
        }
    }
}
