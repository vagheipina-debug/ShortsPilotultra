package com.shortspilot

import com.shortspilot.data.remote.YouTubeResumableUploader
import com.shortspilot.util.VideoUriHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
