package com.shortspilot

import com.google.android.gms.common.api.CommonStatusCodes
import com.shortspilot.util.YouTubeAuthHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeAuthHelperTest {

    @Test
    fun mapsDeveloperErrorAnd28444ToSha1AndPackageGuidance() {
        val msg10 = YouTubeAuthHelper.mapAuthStatusCode(CommonStatusCodes.DEVELOPER_ERROR)
        assertTrue(msg10.contains("com.shortspilot"))
        assertTrue(msg10.contains("SHA-1"))

        val msg28444 = YouTubeAuthHelper.mapAuthStatusCode(28444)
        assertTrue(msg28444.contains("28444"))
        assertTrue(msg28444.contains("com.shortspilot"))
        assertTrue(msg28444.contains("SHA-1"))
    }

    @Test
    fun mapsError12500ToConsentScreenTestUserGuidance() {
        val msg = YouTubeAuthHelper.mapAuthStatusCode(12500)
        assertTrue(msg.contains("OAuth Consent Screen"))
        assertTrue(msg.contains("Test Users"))
    }

    @Test
    fun mapsHttp401And403ChannelErrorsClearly() {
        val msg401 = YouTubeAuthHelper.mapChannelHttpError(401, "{}")
        assertTrue(msg401.contains("401"))
        assertTrue(msg401.contains("Reconnect"))

        val msg403Disabled = YouTubeAuthHelper.mapChannelHttpError(
            403,
            """{"error":{"errors":[{"reason":"accessNotConfigured"}]}}"""
        )
        assertTrue(msg403Disabled.contains("YouTube Data API v3 is not enabled"))

        val msg403Quota = YouTubeAuthHelper.mapChannelHttpError(
            403,
            """{"error":{"errors":[{"reason":"quotaExceeded"}]}}"""
        )
        assertTrue(msg403Quota.contains("daily quota"))
    }

    @Test
    fun parsesChannelTitleIdAndHttpsAvatarUrl() {
        val json = """
            {
              "items": [
                {
                  "id": "UC123456789",
                  "snippet": {
                    "title": "ShortsPilot Creator",
                    "thumbnails": {
                      "default": { "url": "https://yt3.ggpht.com/default.jpg" },
                      "high": { "url": "https://yt3.ggpht.com/high.jpg" }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val profile = YouTubeAuthHelper.parseChannelProfileJson(json, "creator@example.com")
        assertEquals("UC123456789", profile.channelId)
        assertEquals("ShortsPilot Creator", profile.channelTitle)
        assertEquals("https://yt3.ggpht.com/high.jpg", profile.avatarUrl)
        assertEquals("creator@example.com", profile.email)
    }

    @Test
    fun rejectsNonHttpsAvatarUrls() {
        val json = """
            {
              "items": [
                {
                  "id": "UC999",
                  "snippet": {
                    "title": "HttpAvatarChannel",
                    "thumbnails": {
                      "high": { "url": "http://insecure.example.com/pic.jpg" }
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val profile = YouTubeAuthHelper.parseChannelProfileJson(json, null)
        assertNull(profile.avatarUrl)
    }

    @Test(expected = IllegalStateException::class)
    fun throwsClearErrorWhenAccountHasNoYouTubeChannel() {
        YouTubeAuthHelper.parseChannelProfileJson("""{"items": []}""", "nochannel@example.com")
    }
}
