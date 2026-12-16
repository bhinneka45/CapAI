package com.bhinneka.capai

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects

/**
 * Komposisi untuk pratinjau: satu aliran dengan kecepatan dan ukuran sama seperti ekspor, sehingga
 * sambungan klip tidak membuka ulang decoder dan audio. Warna filter, teks, stiker, transisi, dan
 * musik digambar atau diputar terpisah di layar supaya tetap bisa diseret dan diubah seketika.
 */
@OptIn(UnstableApi::class)
object PreviewComposition {
    const val SHORT_SIDE = 720

    fun size(timeline: Timeline): Pair<Int, Int> {
        val first = timeline.clips.first()
        return outputSize(first.width, first.height, SHORT_SIDE)
    }

    fun build(timeline: Timeline): Composition {
        val (width, height) = size(timeline)
        val items = timeline.clips.map { clip ->
            val media = MediaItem.Builder()
                .setUri(clip.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build(),
                )
                .build()
            EditedMediaItem.Builder(media)
                // CompositionPlayer menghitung durasi dari sini; tanpa ini setComposition gagal.
                .setDurationUs(clip.sourceDurationMs * 1000)
                .setEffects(
                    Effects(
                        emptyList(),
                        listOf(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT)),
                    ),
                )
                .apply { if (clip.speed != 1f) setSpeed(ConstantSpeed(clip.speed)) }
                .build()
        }
        val hdr = timeline.clips.any { it.isHdr }
        return Composition.Builder(EditedMediaItemSequence.withAudioAndVideoFrom(items))
            .setHdrMode(
                if (hdr) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL else Composition.HDR_MODE_KEEP_HDR,
            )
            .build()
    }
}
