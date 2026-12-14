package com.bhinneka.capai

import java.util.Locale

/** Durasi proses, mis. "8,4 dtk" atau "2 mnt 05 dtk". */
fun formatElapsed(ms: Long): String {
    val safe = ms.coerceAtLeast(0)
    if (safe < 60_000) {
        return String.format(Locale.US, "%.1f", safe / 1000.0).replace('.', ',') + " dtk"
    }
    val totalSeconds = safe / 1000
    return String.format(Locale.US, "%d mnt %02d dtk", totalSeconds / 60, totalSeconds % 60)
}

fun formatSize(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0) / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f", mb).replace('.', ',') + " MB"
}

/** Penunjuk waktu timeline, mis. "01:05.3". */
fun formatTimecode(ms: Long): String {
    val safe = ms.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d.%d", safe / 60_000, safe / 1000 % 60, safe % 1000 / 100)
}
