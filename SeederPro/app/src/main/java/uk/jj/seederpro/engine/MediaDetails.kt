// SPDX-License-Identifier: GPL-3.0-only
// Seeder Pro – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.seederpro.engine

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.util.Locale

/** Reads what a video or sound file is made of, so a listing can say it without the user typing it. Read on the phone, from the file itself. */
object MediaDetails {
    private val VIDEO = setOf("mp4", "mkv", "webm", "mov", "m4v", "avi", "ts", "3gp", "mpg", "mpeg")
    private val AUDIO = setOf("mp3", "flac", "m4a", "ogg", "opus", "wav", "aac", "mka", "m4b")
    fun handles(name: String) = Cleaner.ext(name).let { it in VIDEO || it in AUDIO }

    private fun codec(mime: String) = when (mime.substringAfter('/').lowercase()) {
        "avc" -> "H.264"; "hevc" -> "H.265"; "av01" -> "AV1"; "x-vnd.on2.vp9" -> "VP9"; "x-vnd.on2.vp8" -> "VP8"; "mp4v-es" -> "MPEG-4"; "dolby-vision" -> "Dolby Vision"
        "mp4a-latm" -> "AAC"; "mpeg" -> "MP3"; "flac" -> "FLAC"; "opus" -> "Opus"; "vorbis" -> "Vorbis"; "ac3" -> "Dolby Digital"; "eac3", "eac3-joc" -> "Dolby Digital Plus"; "raw" -> "PCM"; "vnd.dts", "vnd.dts.hd" -> "DTS"; "true-hd" -> "TrueHD"
        else -> mime.substringAfter('/').uppercase()
    }
    private fun channels(n: Int) = when (n) { 1 -> "mono"; 2 -> "stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n channels" }
    private fun length(ms: Long): String { val s = ms / 1000; return if (s >= 3600) String.format(Locale.UK, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.UK, "%d:%02d", s / 60, s % 60) }
    private fun MediaFormat.int(k: String) = if (containsKey(k)) runCatching { getInteger(k) }.getOrNull() else null

    /** One line, such as "24:36, 1920 × 1080, H.265, 5.2 Mbps, AAC stereo 48 kHz". Null if it can't be read. */
    fun line(f: File): String? = runCatching {
        val out = ArrayList<String>()
        val x = MediaExtractor()
        try {
            x.setDataSource(f.path)
            val tracks = (0 until x.trackCount).map { x.getTrackFormat(it) }
            var ms = tracks.mapNotNull { if (it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) / 1000 else null }.maxOrNull() ?: 0L
            if (ms == 0L) ms = MediaMetadataRetriever().run { try { setDataSource(f.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { release() } }
            if (ms > 0) out += length(ms)
            tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") }?.let { v ->
                val w = v.int(MediaFormat.KEY_WIDTH); val h = v.int(MediaFormat.KEY_HEIGHT); if (w != null && h != null) out += "$w × $h"
                out += codec(v.getString(MediaFormat.KEY_MIME)!!)
                v.int(MediaFormat.KEY_FRAME_RATE)?.let { if (it > 0) out += "$it fps" }
            }
            if (ms > 0) (f.length() * 8 / ms).let { kbps -> out += if (kbps >= 1000) String.format(Locale.UK, "%.1f Mbps", kbps / 1000.0) else "$kbps kbps" }
            val a = tracks.filter { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            a.firstOrNull()?.let { t -> out += listOfNotNull(codec(t.getString(MediaFormat.KEY_MIME)!!), t.int(MediaFormat.KEY_CHANNEL_COUNT)?.let(::channels), t.int(MediaFormat.KEY_SAMPLE_RATE)?.let { String.format(Locale.UK, "%.4g kHz", it / 1000.0).replace(".0 ", " ") }).joinToString(" ") + if (a.size > 1) " (+${a.size - 1} more)" else "" }
            val subs = tracks.count { it.getString(MediaFormat.KEY_MIME).orEmpty().let { m -> m.startsWith("text/") || "subrip" in m || "subtitle" in m || "pgs" in m } }
            if (subs > 0) out += "$subs subtitle track${if (subs == 1) "" else "s"}"
        } finally { x.release() }
        out.joinToString(", ").ifEmpty { null }
    }.getOrNull()

    /** Details of up to [max] video and sound files in a torrent. */
    fun describe(files: List<File>, max: Int = 12): String {
        val media = files.filter { handles(it.name) }
        val lines = media.take(max).mapNotNull { f -> line(f)?.let { if (media.size == 1) it else "${f.name}: $it" } }
        if (lines.isEmpty()) return ""
        return "Details: " + (if (lines.size == 1) lines[0] else "\n" + lines.joinToString("\n") { "• $it" }) + if (media.size > max) "\n…and ${media.size - max} more" else ""
    }
}
