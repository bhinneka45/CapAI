package com.bhinneka.capai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToLong

/**
 * Timeline dengan garis waktu diam di tengah: klipnya yang digeser.
 * Digambar di Canvas supaya video panjang tetap ringan (hanya yang terlihat yang diproses).
 */
@Composable
fun TimelineView(model: EditorViewModel, modifier: Modifier = Modifier) {
    val pxPerMs = with(LocalDensity.current) { 60.dp.toPx() } / 1000f
    // Posisi pecahan selama digeser, supaya geseran pelan tidak hilang karena pembulatan.
    var exact by remember { mutableFloatStateOf(0f) }
    val scrollState = rememberScrollableState { delta ->
        val max = model.timeline.durationMs.toFloat()
        val before = exact
        exact = (exact - delta / pxPerMs).coerceIn(0f, max)
        model.seek(exact.roundToLong())
        (before - exact) * pxPerMs
    }
    val scrolling = scrollState.isScrollInProgress
    LaunchedEffect(scrolling) {
        if (scrolling) {
            exact = model.positionMs.toFloat()
            model.startScrub()
        } else {
            model.endScrub()
        }
    }
    val currentPxPerMs by rememberUpdatedState(pxPerMs)

    Canvas(
        modifier
            .fillMaxWidth()
            .height(72.dp)
            .scrollable(scrollState, Orientation.Horizontal)
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    model.pause()
                    val offset = (tap.x - size.width / 2f) / currentPxPerMs
                    model.seek(model.positionMs + offset.roundToLong())
                }
            },
    ) {
        model.thumbnails.version // Dibaca supaya digambar ulang saat gambar kecil siap.
        val center = size.width / 2f
        val position = model.positionMs
        val current = model.timeline.locate(position)?.index
        var start = 0L
        model.timeline.clips.forEachIndexed { index, clip ->
            val left = center + (start - position) * pxPerMs
            val width = clip.durationMs * pxPerMs
            if (left < size.width && left + width > 0) {
                drawClip(model.thumbnails, clip, left, width, pxPerMs, index == current)
            }
            start += clip.durationMs
        }
        drawLine(Color.White, Offset(center, 0f), Offset(center, size.height), strokeWidth = 2.dp.toPx())
    }
}

private fun DrawScope.drawClip(
    thumbnails: Thumbnails,
    clip: Clip,
    left: Float,
    width: Float,
    pxPerMs: Float,
    selected: Boolean,
) {
    val gap = 1.dp.toPx()
    val top = 8.dp.toPx()
    val height = size.height - top * 2
    val tile = height
    clipRect(left + gap, top, left + width - gap, top + height) {
        drawRect(Color(0xFF2A2D36), Offset(left, top), Size(width, height))
        var x = left + (maxOf(0f, -left) / tile).toInt() * tile
        while (x < left + width && x < size.width) {
            val sourceMs = clip.startMs + ((x - left) / pxPerMs).toLong()
            thumbnails.get(clip.uri, sourceMs / 1000)?.let { image ->
                val side = minOf(image.width, image.height)
                drawImage(
                    image = image,
                    srcOffset = IntOffset((image.width - side) / 2, (image.height - side) / 2),
                    srcSize = IntSize(side, side),
                    dstOffset = IntOffset(x.toInt(), top.toInt()),
                    dstSize = IntSize(tile.toInt() + 1, tile.toInt()),
                )
            }
            x += tile
        }
    }
    if (selected) {
        val stroke = 2.dp.toPx()
        drawRoundRect(
            color = Color(0xFF7C6CFF),
            topLeft = Offset(left + gap, top),
            size = Size((width - gap * 2).coerceAtLeast(0f), height),
            cornerRadius = CornerRadius(4.dp.toPx()),
            style = Stroke(stroke),
        )
    }
}
