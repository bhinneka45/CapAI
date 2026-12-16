package com.bhinneka.capai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.bhinneka.capai.EditorViewModel.Selection
import kotlin.math.abs
import kotlin.math.roundToLong

private val RULER = 20.dp
private val CLIP_TOP = 24.dp
private val CLIP_HEIGHT = 56.dp
private val TEXT_TOP = 86.dp
private val STICKER_TOP = 114.dp
private val OVERLAY_TOP = 142.dp
private val MUSIC_TOP = 170.dp
private val TRACK_HEIGHT = 24.dp
private val TOTAL_HEIGHT = 198.dp

private val accent = Color(0xFF7C6CFF)

/** Geseran jari yang belum diterapkan ke proyek. */
private sealed interface Drag {
    data class TrimClip(val index: Int, val left: Boolean, val deltaMs: Long) : Drag
    data class TrimText(val id: Long, val left: Boolean, val deltaMs: Long) : Drag
    data class TrimSticker(val id: Long, val left: Boolean, val deltaMs: Long) : Drag
    data class MoveSticker(val id: Long, val deltaMs: Long) : Drag
    data class TrimOverlay(val id: Long, val left: Boolean, val deltaMs: Long) : Drag
    data class MoveOverlay(val id: Long, val deltaMs: Long) : Drag
    data class MoveClip(val index: Int, val x: Float) : Drag
    data class MoveText(val id: Long, val deltaMs: Long) : Drag
}

/** Timeline seperti yang akan terlihat kalau geseran saat ini dilepas. */
private fun preview(timeline: Timeline, drag: Drag?): Timeline = when (drag) {
    is Drag.TrimClip -> timeline.clips.getOrNull(drag.index)?.let {
        if (drag.left) {
            timeline.trimClip(drag.index, it.startMs + (drag.deltaMs * it.speed).toLong(), it.endMs)
        } else {
            timeline.trimClip(drag.index, it.startMs, it.endMs + (drag.deltaMs * it.speed).toLong())
        }
    } ?: timeline
    is Drag.TrimText -> timeline.updateText(drag.id) {
        if (drag.left) {
            it.copy(startMs = (it.startMs + drag.deltaMs).coerceIn(0, it.endMs - MIN_TEXT_MS))
        } else {
            val limit = maxOf(timeline.durationMs, it.startMs + MIN_TEXT_MS)
            it.copy(endMs = (it.endMs + drag.deltaMs).coerceIn(it.startMs + MIN_TEXT_MS, limit))
        }
    }
    is Drag.MoveText -> timeline.updateText(drag.id) {
        val start = (it.startMs + drag.deltaMs).coerceIn(0, maxOf(0, timeline.durationMs - it.durationMs))
        it.copy(startMs = start, endMs = start + it.durationMs)
    }
    is Drag.TrimSticker -> timeline.updateSticker(drag.id) {
        if (drag.left) {
            it.copy(startMs = (it.startMs + drag.deltaMs).coerceIn(0, it.endMs - MIN_TEXT_MS))
        } else {
            val limit = maxOf(timeline.durationMs, it.startMs + MIN_TEXT_MS)
            it.copy(endMs = (it.endMs + drag.deltaMs).coerceIn(it.startMs + MIN_TEXT_MS, limit))
        }
    }
    is Drag.MoveSticker -> timeline.updateSticker(drag.id) {
        val start = (it.startMs + drag.deltaMs).coerceIn(0, maxOf(0, timeline.durationMs - it.durationMs))
        it.copy(startMs = start, endMs = start + it.durationMs)
    }
    is Drag.TrimOverlay -> timeline.updateOverlay(drag.id) {
        if (drag.left) {
            // Tidak bisa ditarik lebih awal dari awal video sumbernya.
            val start = (it.startMs + drag.deltaMs).coerceIn(maxOf(0, it.startMs - it.sourceStartMs), it.endMs - MIN_TEXT_MS)
            it.copy(startMs = start, sourceStartMs = it.sourceStartMs + (start - it.startMs))
        } else {
            val limit = minOf(maxOf(timeline.durationMs, it.startMs + MIN_TEXT_MS), it.startMs + it.sourceDurationMs - it.sourceStartMs)
            it.copy(endMs = (it.endMs + drag.deltaMs).coerceIn(it.startMs + MIN_TEXT_MS, maxOf(limit, it.startMs + MIN_TEXT_MS)))
        }
    }
    is Drag.MoveOverlay -> timeline.updateOverlay(drag.id) {
        val start = (it.startMs + drag.deltaMs).coerceIn(0, maxOf(0, timeline.durationMs - it.durationMs))
        it.copy(startMs = start, endMs = start + it.durationMs)
    }
    is Drag.MoveClip, null -> timeline
}

private const val MIN_TEXT_MS = 300L

/**
 * Garis waktu diam di tengah dan isinya yang digeser. Cubit untuk zoom, ketuk untuk memilih,
 * tarik ujung pilihan untuk memotong, tahan lalu geser untuk memindahkan.
 */
@Composable
fun TimelineView(model: EditorViewModel, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var dpPerSecond by remember { mutableFloatStateOf(60f) }
    var drag by remember { mutableStateOf<Drag?>(null) }
    fun pxPerMs() = with(density) { dpPerSecond.dp.toPx() } / 1000f

    // Posisi pecahan selama digeser, supaya geseran pelan tidak hilang karena pembulatan.
    var exact by remember { mutableFloatStateOf(0f) }
    val scrollState = rememberScrollableState { delta ->
        val max = model.timeline.durationMs.toFloat()
        val before = exact
        exact = (exact - delta / pxPerMs()).coerceIn(0f, max)
        model.seek(exact.roundToLong())
        (before - exact) * pxPerMs()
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
    // Pilihan klip mengikuti garis waktu, supaya tombol edit mengenai klip yang disorot.
    LaunchedEffect(model.positionMs) {
        if (model.selection is Selection.ClipItem) {
            model.timeline.locate(model.positionMs)?.let {
                model.select(Selection.ClipItem(model.timeline.clips[it.index].id))
            }
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(TOTAL_HEIGHT)
            .scrollable(scrollState, Orientation.Horizontal)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val timeline = model.timeline
                    val center = size.width / 2f
                    val position = model.positionMs
                    fun timeAt(x: Float) = position + ((x - center) / pxPerMs()).roundToLong()
                    fun xOf(time: Long) = center + (time - position) * pxPerMs()
                    val x = down.position.x
                    val y = down.position.y
                    val onClips = y >= CLIP_TOP.toPx() && y < CLIP_TOP.toPx() + CLIP_HEIGHT.toPx()
                    val onTexts = y >= TEXT_TOP.toPx() && y < STICKER_TOP.toPx()
                    val onStickers = y >= STICKER_TOP.toPx() && y < OVERLAY_TOP.toPx()
                    val onOverlays = y >= OVERLAY_TOP.toPx() && y < MUSIC_TOP.toPx()
                    val onMusic = y >= MUSIC_TOP.toPx()
                    val time = timeAt(x)
                    val clipIndex = if (onClips && time >= 0 && time < timeline.durationMs) {
                        timeline.locate(time)?.index
                    } else {
                        null
                    }
                    val text = if (onTexts) timeline.texts.lastOrNull { it.isVisibleAt(time) } else null
                    val sticker = if (onStickers) timeline.stickers.lastOrNull { it.isVisibleAt(time) } else null
                    val overlayItem = if (onOverlays) timeline.overlays.lastOrNull { it.isVisibleAt(time) } else null

                    // 1. Ujung klip atau teks yang sedang dipilih.
                    val reach = 18.dp.toPx()
                    val handle: ((Long) -> Drag)? = when (val selected = model.selection) {
                        is Selection.ClipItem -> {
                            val index = timeline.clips.indexOfFirst { it.id == selected.id }
                            if (!onClips || index < 0) {
                                null
                            } else {
                                val start = xOf(timeline.startOf(index))
                                val end = xOf(timeline.startOf(index) + timeline.clips[index].durationMs)
                                when {
                                    abs(x - start) < reach -> { d -> Drag.TrimClip(index, true, d) }
                                    abs(x - end) < reach -> { d -> Drag.TrimClip(index, false, d) }
                                    else -> null
                                }
                            }
                        }
                        is Selection.Text -> {
                            val item = timeline.texts.firstOrNull { it.id == selected.id }
                            when {
                                !onTexts || item == null -> null
                                abs(x - xOf(item.startMs)) < reach -> { d -> Drag.TrimText(item.id, true, d) }
                                abs(x - xOf(item.endMs)) < reach -> { d -> Drag.TrimText(item.id, false, d) }
                                else -> null
                            }
                        }
                        is Selection.Sticker -> {
                            val item = timeline.stickers.firstOrNull { it.id == selected.id }
                            when {
                                !onStickers || item == null -> null
                                abs(x - xOf(item.startMs)) < reach -> { d -> Drag.TrimSticker(item.id, true, d) }
                                abs(x - xOf(item.endMs)) < reach -> { d -> Drag.TrimSticker(item.id, false, d) }
                                else -> null
                            }
                        }
                        is Selection.Overlay -> {
                            val item = timeline.overlays.firstOrNull { it.id == selected.id }
                            when {
                                !onOverlays || item == null -> null
                                abs(x - xOf(item.startMs)) < reach -> { d -> Drag.TrimOverlay(item.id, true, d) }
                                abs(x - xOf(item.endMs)) < reach -> { d -> Drag.TrimOverlay(item.id, false, d) }
                                else -> null
                            }
                        }
                        else -> null
                    }
                    if (handle != null) {
                        down.consume()
                        model.pause()
                        follow(down.id) { total, _ -> drag = handle((total / pxPerMs()).roundToLong()) }
                        commit(model, drag)
                        drag = null
                        return@awaitEachGesture
                    }

                    // 2. Bedakan ketuk, geser, cubit, dan tahan.
                    var last = down.position
                    val kind = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var result: String? = null
                        while (result == null) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            result = when {
                                event.changes.count { it.pressed } >= 2 -> "cubit"
                                change == null -> "batal"
                                !change.pressed -> "ketuk"
                                (change.position - down.position).getDistance() > viewConfiguration.touchSlop -> "geser"
                                else -> null
                            }
                            if (change != null) last = change.position
                        }
                        result
                    } ?: "tahan"

                    when (kind) {
                        "cubit" -> {
                            model.pause()
                            do {
                                val event = awaitPointerEvent()
                                dpPerSecond = (dpPerSecond * event.calculateZoom()).coerceIn(6f, 240f)
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                        "ketuk" -> {
                            model.pause()
                            when {
                                y < RULER.toPx() -> model.seek(time)
                                clipIndex != null -> {
                                    // Garis dipindah ke klip itu kalau sedang berada di klip lain.
                                    if (timeline.locate(position)?.index != clipIndex) model.seek(time)
                                    model.select(Selection.ClipItem(timeline.clips[clipIndex].id))
                                }
                                text != null -> {
                                    if (!text.isVisibleAt(position)) model.seek(time)
                                    model.select(Selection.Text(text.id))
                                }
                                sticker != null -> {
                                    if (!sticker.isVisibleAt(position)) model.seek(time)
                                    model.select(Selection.Sticker(sticker.id))
                                }
                                overlayItem != null -> {
                                    if (!overlayItem.isVisibleAt(position)) model.seek(time)
                                    model.select(Selection.Overlay(overlayItem.id))
                                }
                                onMusic && timeline.music != null -> model.select(Selection.Music)
                                else -> model.select(Selection.None)
                            }
                        }
                        "tahan" -> if (clipIndex != null || text != null || sticker != null || overlayItem != null) {
                            model.pause()
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            follow(down.id) { _, now ->
                                drag = if (clipIndex != null) {
                                    Drag.MoveClip(clipIndex, now.x)
                                } else if (text != null) {
                                    Drag.MoveText(text.id, ((now.x - last.x) / pxPerMs()).roundToLong())
                                } else if (sticker != null) {
                                    Drag.MoveSticker(sticker.id, ((now.x - last.x) / pxPerMs()).roundToLong())
                                } else {
                                    Drag.MoveOverlay(overlayItem!!.id, ((now.x - last.x) / pxPerMs()).roundToLong())
                                }
                            }
                            val moved = drag
                            if (moved is Drag.MoveClip) {
                                model.moveClip(moved.index, timeline.dropIndex(moved.index, timeAt(moved.x)))
                            } else {
                                commit(model, moved)
                            }
                            drag = null
                        }
                    }
                }
            },
    ) {
        model.thumbnails.version // Dibaca supaya digambar ulang saat gambar kecil siap.
        val scale = pxPerMs()
        val center = size.width / 2f
        val position = model.positionMs
        val original = model.timeline
        val current = drag
        val shown = preview(original, current)
        // Saat ujung kiri ditarik, ujung kanan klip tetap di tempatnya.
        val shift = if (current is Drag.TrimClip && current.left) {
            (original.clips[current.index].durationMs - shown.clips[current.index].durationMs) * scale
        } else {
            0f
        }
        fun xOf(time: Long) = center + (time - position) * scale

        drawRuler(position, scale, shown.durationMs)

        var start = 0L
        shown.clips.forEachIndexed { index, clip ->
            val left = xOf(start) + if (current is Drag.TrimClip && index <= current.index) shift else 0f
            val width = clip.durationMs * scale
            if (left < size.width && left + width > 0) {
                val selected = (model.selection as? Selection.ClipItem)?.id == clip.id
                val faded = current is Drag.MoveClip && current.index == index
                drawClip(model.thumbnails, clip, left, width, scale, if (faded) 0.3f else 1f)
                if (selected) drawSelection(left, width, CLIP_TOP.toPx(), CLIP_HEIGHT.toPx())
            }
            start += clip.durationMs
        }
        if (current is Drag.MoveClip) {
            val time = position + ((current.x - center) / scale).roundToLong()
            val target = shown.dropIndex(current.index, time)
            val others = shown.clips.filterIndexed { i, _ -> i != current.index }
            val line = xOf(others.take(target).sumOf { it.durationMs })
            drawLine(accent, Offset(line, CLIP_TOP.toPx()), Offset(line, (CLIP_TOP + CLIP_HEIGHT).toPx()), 4.dp.toPx())
            val width = shown.clips[current.index].durationMs * scale
            drawClip(model.thumbnails, shown.clips[current.index], current.x - width / 2, width, scale, 0.8f)
        }

        shown.texts.forEach { text ->
            val left = xOf(text.startMs)
            val width = text.durationMs * scale
            drawBar(left, width, TEXT_TOP.toPx(), Color(0xFFB5651D), text.content.replace('\n', ' '))
            if ((model.selection as? Selection.Text)?.id == text.id) {
                drawSelection(left, width, TEXT_TOP.toPx(), TRACK_HEIGHT.toPx())
            }
        }
        shown.stickers.forEach { sticker ->
            val left = xOf(sticker.startMs)
            val width = sticker.durationMs * scale
            drawBar(left, width, STICKER_TOP.toPx(), Color(0xFF6B4FA0), sticker.shape.label)
            if ((model.selection as? Selection.Sticker)?.id == sticker.id) {
                drawSelection(left, width, STICKER_TOP.toPx(), TRACK_HEIGHT.toPx())
            }
        }
        shown.overlays.forEach { item ->
            val left = xOf(item.startMs)
            val width = item.durationMs * scale
            drawBar(left, width, OVERLAY_TOP.toPx(), Color(0xFF2F6DB5), "Lapis")
            if ((model.selection as? Selection.Overlay)?.id == item.id) {
                drawSelection(left, width, OVERLAY_TOP.toPx(), TRACK_HEIGHT.toPx())
            }
        }
        // Penanda transisi di sambungan klip.
        var boundary = 0L
        shown.clips.forEachIndexed { index, clip ->
            boundary += clip.durationMs
            if (clip.transition != TransitionType.NONE && index < shown.clips.lastIndex) {
                val at = Offset(xOf(boundary), (CLIP_TOP + CLIP_HEIGHT / 2).toPx())
                drawCircle(accent, 9.dp.toPx(), at)
                drawCircle(Color.White, 4.dp.toPx(), at)
            }
        }
        shown.music?.let { music ->
            val left = xOf(0)
            val width = minOf(music.durationMs, shown.durationMs) * scale
            drawBar(left, width, MUSIC_TOP.toPx(), Color(0xFF1F6F5C), music.name)
            if (model.selection == Selection.Music) drawSelection(left, width, MUSIC_TOP.toPx(), TRACK_HEIGHT.toPx())
        }

        drawLine(Color.White, Offset(center, RULER.toPx()), Offset(center, size.height), 2.dp.toPx())
    }
}

/** Mengikuti satu jari sampai diangkat; [onMove] menerima total geseran mendatar dan posisinya. */
private suspend fun AwaitPointerEventScope.follow(id: PointerId, onMove: (Float, Offset) -> Unit) {
    var total = 0f
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == id } ?: return
        total += change.positionChange().x
        val pressed = change.pressed
        event.changes.forEach { it.consume() }
        if (!pressed) return
        onMove(total, change.position)
    }
}

private fun commit(model: EditorViewModel, drag: Drag?) {
    val next = preview(model.timeline, drag)
    when (drag) {
        is Drag.TrimClip -> next.clips.getOrNull(drag.index)?.let { model.trimClip(drag.index, it.startMs, it.endMs) }
        is Drag.TrimText -> next.texts.firstOrNull { it.id == drag.id }?.let { model.updateText(drag.id) { _ -> it } }
        is Drag.MoveText -> next.texts.firstOrNull { it.id == drag.id }?.let { model.updateText(drag.id) { _ -> it } }
        is Drag.TrimSticker -> next.stickers.firstOrNull { it.id == drag.id }?.let { model.updateSticker(drag.id) { _ -> it } }
        is Drag.MoveSticker -> next.stickers.firstOrNull { it.id == drag.id }?.let { model.updateSticker(drag.id) { _ -> it } }
        is Drag.TrimOverlay -> next.overlays.firstOrNull { it.id == drag.id }?.let { model.updateOverlay(drag.id) { _ -> it } }
        is Drag.MoveOverlay -> next.overlays.firstOrNull { it.id == drag.id }?.let { model.updateOverlay(drag.id) { _ -> it } }
        is Drag.MoveClip, null -> Unit
    }
}

private fun DrawScope.textPaint() = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.LTGRAY
    textSize = 10.dp.toPx()
}

private fun DrawScope.drawRuler(position: Long, scale: Float, duration: Long) {
    // Jarak antarangka dipilih supaya tidak bertumpuk pada tingkat zoom mana pun.
    val step = listOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600)
        .firstOrNull { it * 1000 * scale >= 56.dp.toPx() } ?: 600
    val stepMs = step * 1000L
    val center = size.width / 2f
    var time = ((position - (center / scale).toLong()).coerceAtLeast(0) / stepMs) * stepMs
    val paint = textPaint()
    drawIntoCanvas { canvas ->
        while (time <= duration && center + (time - position) * scale < size.width) {
            val label = "%02d:%02d".format(time / 60_000, time / 1000 % 60)
            canvas.nativeCanvas.drawText(label, center + (time - position) * scale, 12.dp.toPx(), paint)
            time += stepMs
        }
    }
}

private fun DrawScope.drawClip(
    thumbnails: Thumbnails,
    clip: Clip,
    left: Float,
    width: Float,
    scale: Float,
    alpha: Float,
) {
    val gap = 1.dp.toPx()
    val top = CLIP_TOP.toPx()
    val height = CLIP_HEIGHT.toPx()
    clipRect(left + gap, top, left + width - gap, top + height) {
        drawRect(Color(0xFF2A2D36), Offset(left, top), Size(width, height), alpha)
        var x = left + (maxOf(0f, -left) / height).toInt() * height
        while (x < left + width && x < size.width) {
            val sourceMs = clip.sourceTime(((x - left) / scale).toLong())
            thumbnails.get(clip.uri, sourceMs / 1000)?.let { image ->
                val side = minOf(image.width, image.height)
                drawImage(
                    image = image,
                    srcOffset = IntOffset((image.width - side) / 2, (image.height - side) / 2),
                    srcSize = IntSize(side, side),
                    dstOffset = IntOffset(x.toInt(), top.toInt()),
                    dstSize = IntSize(height.toInt() + 1, height.toInt()),
                    alpha = alpha,
                )
            }
            x += height
        }
    }
}

private fun DrawScope.drawBar(left: Float, width: Float, top: Float, color: Color, label: String) {
    if (left > size.width || left + width < 0) return
    val height = TRACK_HEIGHT.toPx()
    drawRoundRect(color, Offset(left, top), Size(width, height), CornerRadius(4.dp.toPx()))
    val paint = textPaint()
    clipRect(left, top, left + width, top + height) {
        drawIntoCanvas {
            // Nama tetap terlihat walau awal balok sudah lewat dari tepi layar.
            it.nativeCanvas.drawText(label, maxOf(left, 0f) + 6.dp.toPx(), top + height * 0.65f, paint)
        }
    }
}

private fun DrawScope.drawSelection(left: Float, width: Float, top: Float, height: Float) {
    drawRoundRect(
        Color.White,
        Offset(left, top),
        Size(width.coerceAtLeast(0f), height),
        CornerRadius(4.dp.toPx()),
        style = Stroke(2.dp.toPx()),
    )
    // Pegangan di kedua ujung.
    val handle = Size(6.dp.toPx(), height * 0.6f)
    listOf(left, left + width).forEach {
        drawRoundRect(Color.White, Offset(it - handle.width / 2, top + height * 0.2f), handle, CornerRadius(3.dp.toPx()))
    }
}
