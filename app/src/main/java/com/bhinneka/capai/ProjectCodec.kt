package com.bhinneka.capai

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Mengubah timeline menjadi teks JSON dan sebaliknya. */
object ProjectCodec {
    private const val VERSION = 1

    fun encode(timeline: Timeline): String {
        val clips = JSONArray()
        timeline.clips.forEach { clip ->
            clips.put(
                JSONObject()
                    .put("id", clip.id)
                    .put("uri", clip.uri)
                    .put("sourceDurationMs", clip.sourceDurationMs)
                    .put("width", clip.width)
                    .put("height", clip.height)
                    .put("hdr", clip.isHdr)
                    .put("fps", clip.fps)
                    .put("startMs", clip.startMs)
                    .put("endMs", clip.endMs)
                    .put("filter", clip.filter.name)
                    .put("speed", clip.speed.toDouble())
                    .put("transition", clip.transition.name),
            )
        }
        val texts = JSONArray()
        timeline.texts.forEach { text ->
            texts.put(
                JSONObject()
                    .put("id", text.id)
                    .put("content", text.content)
                    .put("startMs", text.startMs)
                    .put("endMs", text.endMs)
                    .put("x", text.x.toDouble())
                    .put("y", text.y.toDouble())
                    .put("size", text.size.toDouble())
                    .put("color", text.color),
            )
        }
        val stickers = JSONArray()
        timeline.stickers.forEach { sticker ->
            stickers.put(
                JSONObject()
                    .put("id", sticker.id)
                    .put("shape", sticker.shape.name)
                    .put("startMs", sticker.startMs)
                    .put("endMs", sticker.endMs)
                    .put("x", sticker.x.toDouble())
                    .put("y", sticker.y.toDouble())
                    .put("size", sticker.size.toDouble())
                    .put("color", sticker.color),
            )
        }
        val overlays = JSONArray()
        timeline.overlays.forEach { item ->
            overlays.put(
                JSONObject()
                    .put("id", item.id)
                    .put("uri", item.uri)
                    .put("sourceDurationMs", item.sourceDurationMs)
                    .put("width", item.width)
                    .put("height", item.height)
                    .put("sourceStartMs", item.sourceStartMs)
                    .put("startMs", item.startMs)
                    .put("endMs", item.endMs)
                    .put("x", item.x.toDouble())
                    .put("y", item.y.toDouble())
                    .put("size", item.size.toDouble()),
            )
        }
        val json = JSONObject()
            .put("version", VERSION)
            .put("clips", clips)
            .put("texts", texts)
            .put("stickers", stickers)
            .put("overlays", overlays)
            .put("videoVolume", timeline.videoVolume.toDouble())
        timeline.music?.let {
            json.put(
                "music",
                JSONObject().put("uri", it.uri).put("name", it.name)
                    .put("durationMs", it.durationMs).put("volume", it.volume.toDouble()),
            )
        }
        return json.toString()
    }

    /** Null kalau berkasnya rusak atau dibuat oleh versi aplikasi yang lebih baru. */
    fun decode(text: String): Timeline? = try {
        val json = JSONObject(text)
        val array = json.getJSONArray("clips")
        val clips = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            Clip(
                id = item.getLong("id"),
                uri = item.getString("uri"),
                sourceDurationMs = item.getLong("sourceDurationMs"),
                width = item.getInt("width"),
                height = item.getInt("height"),
                isHdr = item.optBoolean("hdr"),
                fps = item.optInt("fps", 30),
                startMs = item.getLong("startMs"),
                endMs = item.getLong("endMs"),
                // Nama filter yang tidak dikenal (dari versi lain) dianggap tanpa filter.
                filter = FilterType.entries.firstOrNull { it.name == item.optString("filter") } ?: FilterType.NONE,
                transition = TransitionType.entries.firstOrNull { it.name == item.optString("transition") } ?: TransitionType.NONE,
                speed = item.optDouble("speed", 1.0).toFloat().coerceIn(Timeline.MIN_SPEED, Timeline.MAX_SPEED),
            )
        }
        val valid = clips.all {
            it.startMs >= 0 && it.endMs > it.startMs && it.endMs <= it.sourceDurationMs &&
                it.width > 0 && it.height > 0
        }
        // Bagian di bawah ini tidak ada di proyek buatan versi lama.
        val textArray = json.optJSONArray("texts") ?: JSONArray()
        val texts = (0 until textArray.length()).map { index ->
            val item = textArray.getJSONObject(index)
            TextItem(
                id = item.getLong("id"),
                content = item.getString("content"),
                startMs = item.getLong("startMs"),
                endMs = item.getLong("endMs"),
                x = item.getDouble("x").toFloat(),
                y = item.getDouble("y").toFloat(),
                size = item.getDouble("size").toFloat(),
                color = item.getInt("color"),
            )
        }
        val stickerArray = json.optJSONArray("stickers") ?: JSONArray()
        val stickers = (0 until stickerArray.length()).mapNotNull { index ->
            val item = stickerArray.getJSONObject(index)
            // Bentuk yang tidak dikenal (dari versi lain) dilewati, bukan membatalkan seluruh proyek.
            val shape = StickerShape.entries.firstOrNull { it.name == item.optString("shape") } ?: return@mapNotNull null
            StickerItem(
                id = item.getLong("id"),
                shape = shape,
                startMs = item.getLong("startMs"),
                endMs = item.getLong("endMs"),
                x = item.getDouble("x").toFloat(),
                y = item.getDouble("y").toFloat(),
                size = item.getDouble("size").toFloat(),
                color = item.getInt("color"),
            )
        }
        val overlayArray = json.optJSONArray("overlays") ?: JSONArray()
        val overlays = (0 until overlayArray.length()).map { index ->
            val item = overlayArray.getJSONObject(index)
            OverlayClip(
                id = item.getLong("id"),
                uri = item.getString("uri"),
                sourceDurationMs = item.getLong("sourceDurationMs"),
                width = item.getInt("width"),
                height = item.getInt("height"),
                sourceStartMs = item.getLong("sourceStartMs"),
                startMs = item.getLong("startMs"),
                endMs = item.getLong("endMs"),
                x = item.getDouble("x").toFloat(),
                y = item.getDouble("y").toFloat(),
                size = item.getDouble("size").toFloat(),
            )
        }
        val music = json.optJSONObject("music")?.let {
            MusicTrack(
                uri = it.getString("uri"),
                name = it.getString("name"),
                durationMs = it.getLong("durationMs"),
                volume = it.getDouble("volume").toFloat(),
            )
        }
        val volume = json.optDouble("videoVolume", 1.0).toFloat()
        if (json.getInt("version") == VERSION && valid) Timeline(clips, texts, music, volume, stickers, overlays) else null
    } catch (e: JSONException) {
        null
    }
}
