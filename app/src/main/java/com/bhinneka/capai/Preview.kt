package com.bhinneka.capai

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import com.bhinneka.capai.EditorViewModel.Selection

/** Pratinjau dengan rasio yang sama dengan hasil ekspor. Teks bisa diketuk dan digeser. */
@OptIn(UnstableApi::class)
@Composable
fun Preview(model: EditorViewModel) {
    val first = model.timeline.clips.firstOrNull() ?: return
    var size by remember { mutableStateOf(IntSize.Zero) }
    var dragged by remember { mutableStateOf<TextItem?>(null) }
    var draggedSticker by remember { mutableStateOf<StickerItem?>(null) }
    val visible = model.timeline.texts
        .filter { it.isVisibleAt(model.positionMs) }
        .map { if (it.id == dragged?.id) dragged!! else it }
    val visibleStickers = model.timeline.stickers
        .filter { it.isVisibleAt(model.positionMs) }
        .map { if (it.id == draggedSticker?.id) draggedSticker!! else it }
    val latestVisible by rememberUpdatedState(visible)
    val latestStickers by rememberUpdatedState(visibleStickers)
    val layer = remember(visible, visibleStickers, size) {
        if ((visible.isEmpty() && visibleStickers.isEmpty()) || size == IntSize.Zero) {
            null
        } else {
            LayerRenderer.render(visible, visibleStickers, size.width, size.height).asImageBitmap()
        }
    }
    var frame by remember { mutableStateOf(0L) }
    LaunchedEffect(model.isPlaying) {
        while (model.isPlaying) withFrameNanos { frame = it }
    }
    // Saat diputar, pemudaran mengikuti pemutar di tiap frame layar; saat berhenti, mengikuti posisi timeline.
    val fade = if (model.isPlaying) {
        frame.let { model.liveFade() }
    } else {
        model.timeline.locate(model.positionMs)?.let { model.timeline.fadeAt(it.index, it.offsetMs) }
    }

    fun textAt(point: Offset): TextItem? = latestVisible.lastOrNull {
        TextRenderer.bounds(it, size.width, size.height).contains(point.x, point.y)
    }

    fun stickerAt(point: Offset): StickerItem? = latestStickers.lastOrNull {
        StickerRenderer.bounds(it, size.width, size.height).contains(point.x, point.y)
    }

    Box(Modifier.aspectRatio(first.width.toFloat() / first.height).onSizeChanged { size = it }) {
        // TextureView dipakai (bukan PlayerView) karena warnanya bisa difilter lewat lapisan tampilan.
        AndroidView(
            factory = { context ->
                AspectRatioFrameLayout(context).apply {
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    addView(
                        TextureView(context).apply {
                            // CompositionPlayer tidak menerima TextureView langsung, hanya Surface.
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                private var surface: Surface? = null

                                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                                    surface = Surface(texture).also { model.player.setVideoSurface(it, androidx.media3.common.util.Size(width, height)) }
                                }

                                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                                    surface?.let { model.player.setVideoSurface(it, androidx.media3.common.util.Size(width, height)) }
                                }

                                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                    model.player.clearVideoSurface()
                                    surface?.release()
                                    surface = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                            }
                        },
                    )
                }
            },
            update = { frame ->
                val ratio = model.videoRatio.takeIf { it > 0f } ?: (first.width.toFloat() / first.height)
                frame.setAspectRatio(ratio)
                (frame.getChildAt(0) as TextureView).setLayerType(
                    if (model.previewFilter == FilterType.NONE) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE,
                    model.previewFilter.previewPaint(),
                )
            },
            onRelease = { frame ->
                model.player.clearVideoSurface()
            },
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { point ->
                        val hitText = textAt(point)
                        val hitSticker = stickerAt(point)
                        if (hitText != null) {
                            model.pause()
                            model.select(Selection.Text(hitText.id))
                        } else if (hitSticker != null) {
                            model.pause()
                            model.select(Selection.Sticker(hitSticker.id))
                        } else {
                            model.togglePlay()
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { point ->
                            dragged = textAt(point)?.also {
                                model.pause()
                                model.select(Selection.Text(it.id))
                            }
                            draggedSticker = if (dragged != null) {
                                null
                            } else {
                                stickerAt(point)?.also {
                                    model.pause()
                                    model.select(Selection.Sticker(it.id))
                                }
                            }
                        },
                        onDragEnd = {
                            dragged?.let { moved -> model.updateText(moved.id) { it.copy(x = moved.x, y = moved.y) } }
                            draggedSticker?.let { moved -> model.updateSticker(moved.id) { it.copy(x = moved.x, y = moved.y) } }
                            dragged = null
                            draggedSticker = null
                        },
                        onDragCancel = {
                            dragged = null
                            draggedSticker = null
                        },
                    ) { change, amount ->
                        val dx = amount.x / size.width
                        val dy = amount.y / size.height
                        dragged?.let {
                            change.consume()
                            dragged = it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f))
                        }
                        draggedSticker?.let {
                            change.consume()
                            draggedSticker = it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f))
                        }
                    }
                },
        ) {
            layer?.let { drawImage(it) }
            // Seperti di hasil ekspor, penutup transisi menutupi teks dan stiker.
            fade?.let { drawRect(Color(it.color), alpha = it.alpha) }
            val selectedText = (model.selection as? Selection.Text)?.id
            val selectedSticker = (model.selection as? Selection.Sticker)?.id
            val box = visible.firstOrNull { it.id == selectedText }?.let { TextRenderer.bounds(it, size.width, size.height) }
                ?: visibleStickers.firstOrNull { it.id == selectedSticker }?.let { StickerRenderer.bounds(it, size.width, size.height) }
            box?.let {
                drawRect(
                    Color.White,
                    Offset(it.left, it.top),
                    Size(it.width(), it.height()),
                    style = Stroke(1.dp.toPx()),
                )
            }
        }
    }
}
