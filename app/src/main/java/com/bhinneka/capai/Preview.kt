package com.bhinneka.capai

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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
    val visible = model.timeline.texts
        .filter { it.isVisibleAt(model.positionMs) }
        .map { if (it.id == dragged?.id) dragged!! else it }
    val latestVisible by rememberUpdatedState(visible)
    val layer = remember(visible, size) {
        if (visible.isEmpty() || size == IntSize.Zero) {
            null
        } else {
            TextRenderer.render(visible, size.width, size.height).asImageBitmap()
        }
    }

    fun textAt(point: Offset): TextItem? = latestVisible.lastOrNull {
        TextRenderer.bounds(it, size.width, size.height).contains(point.x, point.y)
    }

    Box(Modifier.aspectRatio(first.width.toFloat() / first.height).onSizeChanged { size = it }) {
        // TextureView dipakai (bukan PlayerView) karena warnanya bisa difilter lewat lapisan tampilan.
        AndroidView(
            factory = { context ->
                AspectRatioFrameLayout(context).apply {
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    addView(TextureView(context).also { model.player.setVideoTextureView(it) })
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
                model.player.clearVideoTextureView(frame.getChildAt(0) as TextureView)
            },
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { point ->
                        val hit = textAt(point)
                        if (hit != null) {
                            model.pause()
                            model.select(Selection.Text(hit.id))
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
                        },
                        onDragEnd = {
                            dragged?.let { moved -> model.updateText(moved.id) { it.copy(x = moved.x, y = moved.y) } }
                            dragged = null
                        },
                        onDragCancel = { dragged = null },
                    ) { change, amount ->
                        dragged?.let {
                            change.consume()
                            dragged = it.copy(
                                x = (it.x + amount.x / size.width).coerceIn(0f, 1f),
                                y = (it.y + amount.y / size.height).coerceIn(0f, 1f),
                            )
                        }
                    }
                },
        ) {
            layer?.let { drawImage(it) }
            val selected = (model.selection as? Selection.Text)?.id
            visible.firstOrNull { it.id == selected }?.let {
                val box = TextRenderer.bounds(it, size.width, size.height)
                drawRect(
                    Color.White,
                    Offset(box.left, box.top),
                    Size(box.width(), box.height()),
                    style = Stroke(1.dp.toPx()),
                )
            }
        }
    }
}
