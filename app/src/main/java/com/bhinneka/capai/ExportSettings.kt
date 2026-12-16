package com.bhinneka.capai

enum class ExportQuality(val label: String, val shortSide: Int?) {
    ORIGINAL("Asli", null),
    P2160("4K", 2160),
    P1080("1080p", 1080),
    P720("720p", 720),
}

/** Batas fps: frame hanya bisa dibuang, tidak bisa ditambah. */
enum class ExportFps(val label: String, val limit: Int?) {
    ORIGINAL("Asli", null),
    F30("30", 30),
    F24("24", 24),
}

/** [bitsPerPixel] null berarti bitrate dipilih otomatis oleh Media3. */
enum class ExportBitrate(val label: String, val bitsPerPixel: Double?) {
    AUTO("Otomatis", null),
    SMALL("Hemat", 0.07),
    MEDIUM("Sedang", 0.13),
    HIGH("Tinggi", 0.25),
}

data class ExportSettings(
    val quality: ExportQuality = ExportQuality.P1080,
    val fps: ExportFps = ExportFps.ORIGINAL,
    val bitrate: ExportBitrate = ExportBitrate.AUTO,
) {
    /** Video boleh disalin tanpa encode hanya kalau tidak ada yang perlu diubah. */
    fun allowsCopy(timeline: Timeline): Boolean = allowsCopy(timeline.clips) &&
        timeline.texts.isEmpty() && timeline.stickers.isEmpty() && timeline.overlays.isEmpty() && timeline.clips.all { it.filter == FilterType.NONE && it.speed == 1f } && timeline.music == null && timeline.videoVolume == 1f

    private fun allowsCopy(clips: List<Clip>): Boolean =
        quality == ExportQuality.ORIGINAL && fps == ExportFps.ORIGINAL && bitrate == ExportBitrate.AUTO &&
            clips.size == 1 && !clips[0].isTrimmed

    /** Bitrate video dalam bit per detik, atau null kalau otomatis. */
    fun videoBitrate(clips: List<Clip>): Int? {
        val bitsPerPixel = bitrate.bitsPerPixel ?: return null
        val first = clips.firstOrNull() ?: return null
        val (width, height) = outputSize(first.width, first.height, quality.shortSide)
        val sourceFps = clips.maxOf { it.fps }
        val frames = fps.limit?.coerceAtMost(sourceFps) ?: sourceFps
        return (width.toLong() * height * frames * bitsPerPixel)
            .toLong()
            .coerceIn(500_000L, 120_000_000L)
            .toInt()
    }

    /** Perkiraan ukuran berkas (video ditambah audio), atau null kalau bitrate otomatis. */
    fun estimatedBytes(timeline: Timeline): Long? {
        val video = videoBitrate(timeline.clips) ?: return null
        return (video + AUDIO_BITRATE) * timeline.durationMs / 8000
    }

    private companion object {
        const val AUDIO_BITRATE = 128_000L
    }
}
