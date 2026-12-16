package com.bhinneka.capai

import kotlin.math.roundToLong

enum class FilterType(val label: String) {
    NONE("Asli"),
    BRIGHT("Cerah"),
    CONTRAST("Kontras"),
    WARM("Hangat"),
    COOL("Dingin"),
    FADED("Pudar"),
    MONO("Hitam putih"),
}

/** Efek di sambungan sebuah klip dengan klip sesudahnya. */
enum class TransitionType(val label: String, val color: Int) {
    NONE("Tanpa transisi", 0),
    FADE_BLACK("Memudar lewat hitam", 0xFF000000.toInt()),
    FADE_WHITE("Kilatan putih", 0xFFFFFFFF.toInt()),
}

/** Pemudaran di satu titik: warna layar penutup dan seberapa pekat (0..1). */
data class Fade(val color: Int, val alpha: Float)

enum class StickerShape(val label: String) {
    STAR("Bintang"),
    HEART("Hati"),
    SPARKLE("Kilau"),
    ARROW("Panah"),
    BUBBLE("Balon"),
    RING("Cincin"),
}

/** Stiker bentuk di atas video. [size] relatif terhadap sisi pendek video. */
data class StickerItem(
    val id: Long,
    val shape: StickerShape,
    val startMs: Long,
    val endMs: Long,
    val x: Float = 0.5f,
    val y: Float = 0.4f,
    val size: Float = 0.22f,
    val color: Int = 0xFFFFD84D.toInt(),
) {
    val durationMs: Long get() = endMs - startMs
    fun isVisibleAt(positionMs: Long): Boolean = positionMs >= startMs && positionMs < endMs
}

/**
 * Video kedua yang tampil di atas video utama (picture-in-picture). [startMs]/[endMs] adalah waktu di
 * timeline, [sourceStartMs] titik awal di video sumber. [x]/[y] pusatnya dan [size] lebarnya, semuanya
 * pecahan dari ukuran bingkai. Suaranya dibisukan.
 */
data class OverlayClip(
    val id: Long,
    val uri: String,
    val sourceDurationMs: Long,
    val width: Int,
    val height: Int,
    val sourceStartMs: Long = 0,
    val startMs: Long,
    val endMs: Long,
    val x: Float = 0.72f,
    val y: Float = 0.25f,
    val size: Float = 0.4f,
) {
    val durationMs: Long get() = endMs - startMs
    fun isVisibleAt(positionMs: Long): Boolean = positionMs >= startMs && positionMs < endMs

    /** Waktu di video sumber untuk posisi timeline [positionMs]. */
    fun sourceTime(positionMs: Long): Long = sourceStartMs + (positionMs - startMs)
}

/** Potongan video pada timeline. [startMs] dan [endMs] mengacu ke waktu di video sumber. */
data class Clip(
    val id: Long,
    val uri: String,
    val sourceDurationMs: Long,
    val width: Int,
    val height: Int,
    val isHdr: Boolean = false,
    val fps: Int = 30,
    val startMs: Long = 0,
    val endMs: Long = sourceDurationMs,
    val filter: FilterType = FilterType.NONE,
    val speed: Float = 1f,
    val transition: TransitionType = TransitionType.NONE,
) {
    /** Lama klip di timeline: bagian sumber yang diputar, dibagi kecepatan. */
    val durationMs: Long get() = ((endMs - startMs) / speed).roundToLong()

    /** Waktu di video sumber untuk posisi [offsetMs] dari awal klip di timeline. */
    fun sourceTime(offsetMs: Long): Long = startMs + (offsetMs * speed).toLong()

    val isTrimmed: Boolean get() = startMs > 0 || endMs < sourceDurationMs
}

/** Teks di atas video. [x] dan [y] posisi tengahnya (0..1), [size] relatif terhadap sisi pendek. */
data class TextItem(
    val id: Long,
    val content: String,
    val startMs: Long,
    val endMs: Long,
    val x: Float = 0.5f,
    val y: Float = 0.8f,
    val size: Float = 0.07f,
    val color: Int = -1,
) {
    val durationMs: Long get() = endMs - startMs
    fun isVisibleAt(positionMs: Long): Boolean = positionMs >= startMs && positionMs < endMs
}

/** Musik latar, diputar sekali mulai dari awal timeline. */
data class MusicTrack(val uri: String, val name: String, val durationMs: Long, val volume: Float = 0.8f)

/** Posisi di dalam timeline: klip ke berapa dan sudah berjalan berapa lama di klip itu. */
data class Cursor(val index: Int, val offsetMs: Long)

/** Daftar klip berurutan. Tidak pernah diubah langsung: setiap operasi membuat salinan baru. */
data class Timeline(
    val clips: List<Clip> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    val music: MusicTrack? = null,
    val videoVolume: Float = 1f,
    val stickers: List<StickerItem> = emptyList(),
    val overlays: List<OverlayClip> = emptyList(),
) {

    val durationMs: Long get() = clips.sumOf { it.durationMs }

    fun startOf(index: Int): Long = clips.take(index).sumOf { it.durationMs }

    /** Tepat di batas dua klip dianggap awal klip berikutnya. */
    fun locate(positionMs: Long): Cursor? {
        if (clips.isEmpty()) return null
        var remaining = positionMs.coerceIn(0, durationMs)
        for ((index, clip) in clips.withIndex()) {
            if (remaining < clip.durationMs) return Cursor(index, remaining)
            remaining -= clip.durationMs
        }
        return Cursor(clips.lastIndex, clips.last().durationMs)
    }

    fun add(newClips: List<Clip>): Timeline = copy(clips = clips + newClips)

    /** Memecah klip di posisi ini menjadi dua. */
    fun split(positionMs: Long, newId: Long): Timeline = editAt(positionMs) { clip, cut ->
        listOf(clip.copy(endMs = cut), clip.copy(id = newId, startMs = cut))
    }

    /** Membuang bagian klip sebelum posisi ini. */
    fun trimStart(positionMs: Long): Timeline = editAt(positionMs) { clip, cut ->
        listOf(clip.copy(startMs = cut))
    }

    /** Membuang bagian klip sesudah posisi ini. */
    fun trimEnd(positionMs: Long): Timeline = editAt(positionMs) { clip, cut ->
        listOf(clip.copy(endMs = cut))
    }

    fun delete(index: Int): Timeline =
        if (index in clips.indices) copy(clips = clips.filterIndexed { i, _ -> i != index }) else this

    fun move(from: Int, to: Int): Timeline {
        if (from !in clips.indices || to !in clips.indices || from == to) return this
        return copy(clips = clips.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Mengubah batas potong sebuah klip (waktu sumber), dijaga tetap masuk akal. */
    fun trimClip(index: Int, startMs: Long, endMs: Long): Timeline {
        val clip = clips.getOrNull(index) ?: return this
        val start = startMs.coerceIn(0, (clip.endMs - MIN_CLIP_MS).coerceAtLeast(0))
        val end = endMs.coerceIn(minOf(start + MIN_CLIP_MS, clip.sourceDurationMs), clip.sourceDurationMs)
        return copy(clips = clips.toMutableList().apply { set(index, clip.copy(startMs = start, endMs = end)) })
    }

    /** Urutan baru klip [from] kalau dilepas di waktu [positionMs]. */
    fun dropIndex(from: Int, positionMs: Long): Int =
        clips.indices.count { it != from && startOf(it) + clips[it].durationMs / 2 < positionMs }

    fun setFilter(index: Int, filter: FilterType): Timeline {
        val clip = clips.getOrNull(index) ?: return this
        return copy(clips = clips.toMutableList().apply { set(index, clip.copy(filter = filter)) })
    }

    /** Mengubah kecepatan sebuah klip. Teks yang jadi di luar durasi baru dirapikan. */
    fun setSpeed(index: Int, speed: Float): Timeline {
        val clip = clips.getOrNull(index) ?: return this
        val newSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        if (newSpeed == clip.speed) return this
        val changed = copy(clips = clips.toMutableList().apply { set(index, clip.copy(speed = newSpeed)) })
        val total = changed.durationMs
        fun fit(start: Long, end: Long): Pair<Long, Long>? =
            (start.coerceAtMost(total) to end.coerceAtMost(total)).takeIf { it.second - it.first >= MIN_CLIP_MS }
        return changed.copy(
            texts = texts.mapNotNull { item -> fit(item.startMs, item.endMs)?.let { item.copy(startMs = it.first, endMs = it.second) } },
            stickers = stickers.mapNotNull { item -> fit(item.startMs, item.endMs)?.let { item.copy(startMs = it.first, endMs = it.second) } },
            overlays = overlays.mapNotNull { item -> fit(item.startMs, item.endMs)?.let { item.copy(startMs = it.first, endMs = it.second) } },
        )
    }

    /** Transisi di ujung klip [index]; klip terakhir tidak punya sambungan. */
    fun setTransition(index: Int, type: TransitionType): Timeline {
        val clip = clips.getOrNull(index) ?: return this
        if (index >= clips.lastIndex || clip.transition == type) return this
        return copy(clips = clips.toMutableList().apply { set(index, clip.copy(transition = type)) })
    }

    /** Lama transisi di sambungan [index] dan klip sesudahnya, dibatasi separuh klip terpendek. */
    fun transitionLengthMs(index: Int): Long {
        val next = clips.getOrNull(index + 1) ?: return 0
        return minOf(TRANSITION_MS, clips[index].durationMs / 2, next.durationMs / 2)
    }

    /** Penutup layar pada [offsetMs] dari awal klip [index], atau null kalau tidak ada. */
    fun fadeAt(index: Int, offsetMs: Long): Fade? {
        val clip = clips.getOrNull(index) ?: return null
        var best: Fade? = null
        if (clip.transition != TransitionType.NONE) {
            val length = transitionLengthMs(index)
            val into = offsetMs - (clip.durationMs - length)
            if (length > 0 && into > 0) best = Fade(clip.transition.color, (into.toFloat() / length).coerceIn(0f, 1f))
        }
        val before = clips.getOrNull(index - 1)
        if (before != null && before.transition != TransitionType.NONE) {
            val length = transitionLengthMs(index - 1)
            if (length > 0 && offsetMs < length) {
                val alpha = (1f - offsetMs.toFloat() / length).coerceIn(0f, 1f)
                if (best == null || alpha > best.alpha) best = Fade(before.transition.color, alpha)
            }
        }
        return best
    }

    /**
     * Menaruh [source] sebagai video lapis di [at]. Kalau tempat itu sudah terisi lapis lain, ditaruh
     * sesudahnya; panjangnya dibatasi sampai akhir timeline atau lapis berikutnya. Null kalau tidak muat.
     */
    fun addOverlay(source: Clip, id: Long, at: Long): Timeline? {
        val total = durationMs
        var start = at.coerceIn(0, maxOf(0, total - MIN_CLIP_MS))
        overlays.sortedBy { it.startMs }.forEach { if (start >= it.startMs && start < it.endMs) start = it.endMs }
        val nextStart = overlays.filter { it.startMs >= start }.minOfOrNull { it.startMs } ?: total
        val end = minOf(start + (source.endMs - source.startMs), total, nextStart)
        if (end - start < MIN_CLIP_MS) return null
        val item = OverlayClip(id, source.uri, source.sourceDurationMs, source.width, source.height, source.startMs, start, end)
        return copy(overlays = overlays + item)
    }

    fun updateOverlay(id: Long, edit: (OverlayClip) -> OverlayClip): Timeline =
        copy(overlays = overlays.map { if (it.id == id) edit(it) else it })

    fun removeOverlay(id: Long): Timeline = copy(overlays = overlays.filterNot { it.id == id })

    fun updateSticker(id: Long, edit: (StickerItem) -> StickerItem): Timeline =
        copy(stickers = stickers.map { if (it.id == id) edit(it) else it })

    fun removeSticker(id: Long): Timeline = copy(stickers = stickers.filterNot { it.id == id })

    fun setFilterForAll(filter: FilterType): Timeline = copy(clips = clips.map { it.copy(filter = filter) })

    fun updateText(id: Long, edit: (TextItem) -> TextItem): Timeline =
        copy(texts = texts.map { if (it.id == id) edit(it) else it })

    fun removeText(id: Long): Timeline = copy(texts = texts.filterNot { it.id == id })

    private fun editAt(positionMs: Long, edit: (Clip, Long) -> List<Clip>): Timeline {
        val cursor = locate(positionMs) ?: return this
        val clip = clips[cursor.index]
        // Terlalu dekat ke tepi akan menghasilkan klip yang nyaris kosong.
        if (cursor.offsetMs < MIN_CLIP_MS || clip.durationMs - cursor.offsetMs < MIN_CLIP_MS) return this
        val result = clips.toMutableList()
        result.removeAt(cursor.index)
        result.addAll(cursor.index, edit(clip, clip.sourceTime(cursor.offsetMs)))
        return copy(clips = result)
    }

    companion object {
        const val MIN_CLIP_MS = 100L
        const val MIN_SPEED = 0.25f
        const val TRANSITION_MS = 500L
        const val MAX_SPEED = 4f
    }
}

/** Riwayat untuk urungkan dan ulangi. */
data class History(
    val present: Timeline = Timeline(),
    private val past: List<Timeline> = emptyList(),
    private val future: List<Timeline> = emptyList(),
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun push(next: Timeline): History =
        if (next == present) this else History(next, (past + present).takeLast(LIMIT), emptyList())

    fun undo(): History =
        if (!canUndo) this else History(past.last(), past.dropLast(1), listOf(present) + future)

    fun redo(): History =
        if (!canRedo) this else History(future.first(), past + present, future.drop(1))

    private companion object {
        const val LIMIT = 100
    }
}
