package com.shortspilot

import com.shortspilot.data.remote.YouTubeResumableUploader
import com.shortspilot.util.VideoTrimmer
import com.shortspilot.util.VideoUriHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsUploadMetadataTest {

    @Test
    fun buildShortsSnippetMetadata_appendsShortsTagToTitleAndDescription() {
        val result = YouTubeResumableUploader.buildShortsSnippetMetadata(
            rawTitle = "Morning Coffee Routine",
            rawDescription = "Quick espresso pour before work.",
            rawHashtags = "#coffee #espresso"
        )

        assertEquals("Morning Coffee Routine #Shorts", result.title)
        assertTrue(result.description.contains("#Shorts"))
        assertTrue(result.description.contains("#coffee #espresso"))
        assertTrue(result.tags.contains("shorts"))
        assertTrue(result.tags.contains("youtubeshorts"))
        assertTrue(result.tags.contains("coffee"))
        assertTrue(result.tags.contains("espresso"))
    }

    @Test
    fun buildShortsSnippetMetadata_doesNotDuplicateShortsInTitleOrTags() {
        val result = YouTubeResumableUploader.buildShortsSnippetMetadata(
            rawTitle = "Insane Trick Shot #shorts",
            rawDescription = "Watch till the end!",
            rawHashtags = "#Shorts #viral #SHORTS"
        )

        assertEquals("Insane Trick Shot #shorts", result.title)
        assertEquals(1, result.tags.count { it.equals("shorts", ignoreCase = true) })
        assertTrue(result.tags.contains("youtubeshorts"))
        assertTrue(result.tags.contains("viral"))
    }

    @Test
    fun buildShortsSnippetMetadata_truncatesLongTitleWithinYouTube100CharLimit() {
        val longTitle = "A".repeat(120)
        val result = YouTubeResumableUploader.buildShortsSnippetMetadata(
            rawTitle = longTitle,
            rawDescription = "",
            rawHashtags = ""
        )

        assertTrue(result.title.length <= 100)
        assertTrue(result.title.endsWith(" #Shorts"))
        assertEquals("#Shorts", result.description)
        assertEquals(listOf("shorts", "youtubeshorts"), result.tags)
    }

    @Test
    fun buildShortsSnippetMetadata_handlesBlankTitleWithDefaultShortTitle() {
        val result = YouTubeResumableUploader.buildShortsSnippetMetadata(
            rawTitle = "   ",
            rawDescription = "",
            rawHashtags = ""
        )

        assertEquals("New Short #Shorts", result.title)
        assertEquals("#Shorts", result.description)
    }

    @Test
    fun parseRangeNextOffset_parsesServerByteRangeAccurately() {
        assertEquals(8_388_608L, YouTubeResumableUploader.parseRangeNextOffset("bytes=0-8388607"))
        assertEquals(1L, YouTubeResumableUploader.parseRangeNextOffset("bytes=0-0"))
        assertNull(YouTubeResumableUploader.parseRangeNextOffset(null))
        assertNull(YouTubeResumableUploader.parseRangeNextOffset(""))
        assertNull(YouTubeResumableUploader.parseRangeNextOffset("invalid"))
    }

    @Test
    fun isShortsCompatible_acceptsVerticalAndSquareWithinThreeMinutes() {
        assertTrue(VideoUriHelper.isShortsCompatible(width = 1080, height = 1920, durationMs = 30_000L))
        assertTrue(VideoUriHelper.isShortsCompatible(width = 1080, height = 1920, durationMs = 180_000L))
        assertTrue(VideoUriHelper.isShortsCompatible(width = 1080, height = 1080, durationMs = 60_000L))
    }

    @Test
    fun isShortsCompatible_rejectsLandscapeOverThreeMinutesOrZeroDimensions() {
        assertFalse(VideoUriHelper.isShortsCompatible(width = 1920, height = 1080, durationMs = 30_000L))
        assertFalse(VideoUriHelper.isShortsCompatible(width = 1080, height = 1920, durationMs = 181_000L))
        assertFalse(VideoUriHelper.isShortsCompatible(width = 0, height = 1920, durationMs = 30_000L))
        assertFalse(VideoUriHelper.isShortsCompatible(width = 1080, height = 0, durationMs = 30_000L))
    }

    @Test
    fun formatDuration_formatsSecondsMinutesAndHoursCleanly() {
        assertEquals("0:45", VideoUriHelper.formatDuration(45_000L))
        assertEquals("2:05", VideoUriHelper.formatDuration(125_000L))
        assertEquals("1:05:03", VideoUriHelper.formatDuration(3_903_000L))
    }

    @Test
    fun clampTrimRangeMs_enforcesMinimumAndShortsMaximumWindow() {
        assertEquals(10_000L to 190_000L, VideoTrimmer.clampTrimRangeMs(10_000L, 400_000L, 500_000L))
        assertEquals(0L to 1_000L, VideoTrimmer.clampTrimRangeMs(-500L, 200L, 30_000L))
        assertEquals(5_000L to 59_000L, VideoTrimmer.clampTrimRangeMs(5_000L, 59_000L, 120_000L))
    }
}
