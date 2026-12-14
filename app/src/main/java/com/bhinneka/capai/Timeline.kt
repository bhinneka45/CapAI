package com.bhinneka.capai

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
) {
    val durationMs: Long get() = endMs - startMs
    val isTrimmed: Boolean get() = startMs > 0 || endMs < sourceDurationMs
}

/** Posisi di dalam timeline: klip ke berapa dan sudah berjalan berapa lama di klip itu. */
data class Cursor(val index: Int, val offsetMs: Long)

/** Daftar klip berurutan. Tidak pernah diubah langsung: setiap operasi membuat salinan baru. */
data class Timeline(val clips: List<Clip> = emptyList()) {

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

    fun add(newClips: List<Clip>): Timeline = Timeline(clips + newClips)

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
        if (index in clips.indices) Timeline(clips.filterIndexed { i, _ -> i != index }) else this

    fun move(from: Int, to: Int): Timeline {
        if (from !in clips.indices || to !in clips.indices || from == to) return this
        return Timeline(clips.toMutableList().apply { add(to, removeAt(from)) })
    }

    private fun editAt(positionMs: Long, edit: (Clip, Long) -> List<Clip>): Timeline {
        val cursor = locate(positionMs) ?: return this
        val clip = clips[cursor.index]
        // Terlalu dekat ke tepi akan menghasilkan klip yang nyaris kosong.
        if (cursor.offsetMs < MIN_CLIP_MS || clip.durationMs - cursor.offsetMs < MIN_CLIP_MS) return this
        val result = clips.toMutableList()
        result.removeAt(cursor.index)
        result.addAll(cursor.index, edit(clip, clip.startMs + cursor.offsetMs))
        return Timeline(result)
    }

    companion object {
        const val MIN_CLIP_MS = 100L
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
