package com.subooli.app.engine

import com.subooli.app.model.SubtitleCue
import kotlin.math.max
import kotlin.math.roundToLong

object SubtitleFileExporter {
    private data class TimestampParts(
        val hours: Long,
        val minutes: Long,
        val secs: Long,
        val millis: Long,
    )

    private fun splitTimestamp(seconds: Double): TimestampParts {
        val safeSeconds = if (seconds.isFinite() && seconds > 0.0) seconds else 0.0
        val totalMs = (safeSeconds * 1000.0).roundToLong()
        val millis = totalMs % 1000L
        val totalSecs = totalMs / 1000L
        val secs = totalSecs % 60L
        val totalMins = totalSecs / 60L
        val minutes = totalMins % 60L
        val hours = totalMins / 60L
        return TimestampParts(hours, minutes, secs, millis)
    }

    private fun pad2(value: Long): String = value.toString().padStart(2, '0')
    private fun pad3(value: Long): String = value.toString().padStart(3, '0')

    fun formatSrtTime(seconds: Double): String {
        val p = splitTimestamp(seconds)
        return "${pad2(p.hours)}:${pad2(p.minutes)}:${pad2(p.secs)},${pad3(p.millis)}"
    }

    fun formatVttTime(seconds: Double): String {
        val p = splitTimestamp(seconds)
        return "${pad2(p.hours)}:${pad2(p.minutes)}:${pad2(p.secs)}.${pad3(p.millis)}"
    }

    private data class NormalizedCue(
        val start: Double,
        val end: Double,
        val text: String,
    )

    private fun normalizeCues(cues: List<SubtitleCue>): List<NormalizedCue> {
        return cues.mapNotNull { cue ->
            val text = cue.words
                .map { it.word.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")
                .trim()
            if (text.isEmpty()) return@mapNotNull null
            val start = max(0.0, cue.start)
            val end = max(start, cue.end)
            NormalizedCue(start, end, text)
        }.sortedBy { it.start }
    }

    fun generateSrt(cues: List<SubtitleCue>): String {
        val entries = normalizeCues(cues)
        if (entries.isEmpty()) return ""
        return entries.mapIndexed { idx, entry ->
            "${idx + 1}\n${formatSrtTime(entry.start)} --> ${formatSrtTime(entry.end)}\n${entry.text}"
        }.joinToString("\n\n") + "\n"
    }

    fun generateVtt(cues: List<SubtitleCue>): String {
        val entries = normalizeCues(cues)
        if (entries.isEmpty()) return "WEBVTT\n"
        val body = entries.joinToString("\n\n") { entry ->
            "${formatVttTime(entry.start)} --> ${formatVttTime(entry.end)}\n${entry.text}"
        }
        return "WEBVTT\n\n$body\n"
    }
}

fun formatSrtTime(seconds: Double): String = SubtitleFileExporter.formatSrtTime(seconds)
fun formatVttTime(seconds: Double): String = SubtitleFileExporter.formatVttTime(seconds)
fun generateSrt(cues: List<SubtitleCue>): String = SubtitleFileExporter.generateSrt(cues)
fun generateVtt(cues: List<SubtitleCue>): String = SubtitleFileExporter.generateVtt(cues)
