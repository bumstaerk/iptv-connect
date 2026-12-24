package com.iptvconnect.tv.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrackChoicesTest {
    private fun track(
        type: String,
        language: String? = null,
        channels: Int = Format.NO_VALUE,
        plays: Boolean = true,
        selected: Boolean = false,
    ) = Tracks.Group(
        TrackGroup(
            "$type $language $channels",
            Format.Builder().setSampleMimeType(type).setLanguage(language)
                .setChannelCount(channels).build(),
        ),
        false,
        intArrayOf(if (plays) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE),
        booleanArrayOf(selected),
    )

    private val audio = C.TRACK_TYPE_AUDIO
    private val text = C.TRACK_TYPE_TEXT

    @Test
    fun `lists what can be played, with language and sound`() {
        val tracks = Tracks(
            listOf(
                track("audio/mp4a-latm", "da", 2, selected = true),
                track("audio/ac3", "en", 6),
                track("audio/vnd.dts", "en", 6, plays = false),
            ),
        )
        val choices = tracks.choices(audio)
        assertEquals(
            listOf("Danish · AAC · stereo", "English · Dolby Digital, AC-3 · 5.1"),
            choices.map { it.label },
        )
        assertEquals(listOf(true, false), choices.map { it.selected })
        assertNull(tracks.unplayable(audio))
        assertTrue(tracks.choices(text).isEmpty())
    }

    @Test
    fun `subtitles can be switched off`() {
        val choices = Tracks(listOf(track("application/x-subrip", "en"), track("text/vtt")))
            .choices(text)
        assertEquals(listOf("Off", "English", "Unknown language"), choices.map { it.label })
        assertEquals(listOf(true, false, false), choices.map { it.selected })
    }

    @Test
    fun `names the formats when none can be played`() {
        val tracks = Tracks(
            listOf(track("audio/vnd.dts", plays = false), track("audio/true-hd", plays = false)),
        )
        assertEquals("DTS, Dolby TrueHD", tracks.unplayable(audio))
        assertNull(tracks.unplayable(C.TRACK_TYPE_VIDEO))
    }
}
