@file:OptIn(ExperimentalComposeUiApi::class)

package dev.oscar.hermes.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Decodes [f] off the UI thread; null while loading or when ImageIO cannot read it. */
@Composable
internal fun rememberImageFile(f: File): ImageBitmap? =
    produceState<ImageBitmap?>(null, f) {
        value = withContext(Dispatchers.IO) { runCatching { ImageIO.read(f)?.toComposeImageBitmap() }.getOrNull() }
    }.value

/** Inline preview of a local image; click opens [ZoomImage]. */
@Composable
internal fun ImageThumb(f: File) {
    val img = rememberImageFile(f)
    var zoom by remember { mutableStateOf(false) }
    if (img == null) { Text(f.name, style = MaterialTheme.typography.labelMedium); return }
    Image(img, f.name, Modifier.widthIn(max = 480.dp).heightIn(max = 320.dp).clickable { zoom = true }, contentScale = ContentScale.Fit)
    if (zoom) ZoomImage(img, f.name) { zoom = false }
}

/**
 * Full-window viewer (desktop port of the phone's ZoomImage): fitted on open, mouse wheel zooms 1x-8x, drag pans,
 * double-click resets, Esc or the close button dismisses.
 */
@Composable
internal fun ZoomImage(img: ImageBitmap, label: String, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableStateOf(1f) }
        var off by remember { mutableStateOf(Offset.Zero) }
        var box by remember { mutableStateOf(IntSize.Zero) }
        val fr = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
        // Keep the image from being dragged out of view: at most half the zoomed overflow each way.
        fun clamp(o: Offset, s: Float): Offset {
            val mx = box.width * (s - 1f) / 2f; val my = box.height * (s - 1f) / 2f
            return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black).focusRequester(fr).onSizeChanged { box = it }
                .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { close(); true } else false }
                .onPointerEvent(PointerEventType.Scroll) { ev ->
                    val dy = ev.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    val ns = (scale * (if (dy < 0) 1.15f else 1f / 1.15f)).coerceIn(1f, 8f)
                    scale = ns; off = if (ns == 1f) Offset.Zero else clamp(off, ns)
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = 1f; off = Offset.Zero }) }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag -> change.consume(); if (scale > 1f) off = clamp(off + drag, scale) }
                }
        ) {
            Image(img, label, Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y),
                contentScale = ContentScale.Fit)
            TextButton(onClick = close, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) { Text("✕", color = Color.White) }
        }
    }
}
