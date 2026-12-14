package com.bhinneka.capai

enum class ExportQuality(val label: String, val shortSide: Int?) {
    ORIGINAL("Asli", null),
    P1080("1080p", 1080),
    P720("720p", 720),
}
