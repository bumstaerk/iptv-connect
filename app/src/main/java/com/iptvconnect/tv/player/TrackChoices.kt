package com.iptvconnect.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import java.util.Locale

/** One audio or subtitle track the viewer can pick. */
class TrackChoice(
    val label: String,
    val selected: Boolean,
    /** The language alone, where it is known. */
    val short: String = label,
    val select: (Player) -> Unit,
)

/** The audio or subtitle tracks this TV can play, plus "Off" for subtitles. */
fun Tracks.choices(type: Int): List<TrackChoice> {
    val found = groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            val format = group.getTrackFormat(index)
            val label = format.describe()
            TrackChoice(label, group.isTrackSelected(index), format.languageName() ?: label) {
                it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    .build()
            }
        }
    }
    if (type != C.TRACK_TYPE_TEXT || found.isEmpty()) return found
    val off = TrackChoice("Off", found.none { it.selected }) {
        it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(type)
            .setTrackTypeDisabled(type, true)
            .build()
    }
    return listOf(off) + found
}

/** The formats of [type] when the file has some but this TV can't play any, otherwise null. */
fun Tracks.unplayable(type: Int): String? {
    val ofType = groups.filter { it.type == type }
    if (ofType.isEmpty() || ofType.any { it.isSupported }) return null
    return ofType.map { formatName(it.getTrackFormat(0)) }.distinct().joinToString(", ")
}

private fun Format.languageName() = language?.takeIf { it != C.LANGUAGE_UNDETERMINED }
    ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
    ?.takeIf { it.isNotBlank() }

private fun Format.describe(): String {
    val sound = when {
        channelCount == Format.NO_VALUE -> null
        channelCount == 1 -> "mono"
        channelCount == 2 -> "stereo"
        channelCount == 6 -> "5.1"
        channelCount == 8 -> "7.1"
        else -> "$channelCount channels"
    }
    val kind = if (sound == null) null else formatName(this)
    return listOfNotNull(languageName(), label, kind, sound).distinct().joinToString(" · ")
        .ifEmpty { "Unknown language" }
}

@OptIn(UnstableApi::class)
fun formatName(format: Format): String = when (val type = format.sampleMimeType) {
    MimeTypes.AUDIO_AC3 -> "Dolby Digital, AC-3"
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus, E-AC-3"
    MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
    MimeTypes.AUDIO_DTS -> "DTS"
    MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_X -> "DTS-HD"
    MimeTypes.AUDIO_AAC -> "AAC"
    MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MPEG audio"
    MimeTypes.VIDEO_H264 -> "H.264"
    MimeTypes.VIDEO_H265 -> "HEVC, H.265"
    MimeTypes.VIDEO_AV1 -> "AV1"
    MimeTypes.VIDEO_VP9 -> "VP9"
    MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
    MimeTypes.VIDEO_MP4V -> "MPEG-4, DivX or Xvid"
    MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
    null -> "unknown"
    else -> type.substringAfter('/')
}
