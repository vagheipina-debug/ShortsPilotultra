package com.shortspilot

import com.shortspilot.data.remote.InstagramReelsUploader
import com.shortspilot.util.InstagramAuthHelper
import com.shortspilot.util.InstagramCallbackParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramIntegrationTest {

    @Test
    fun parseCallbackFragment_extractsTokenExpiryAndState() {
        val parsed = InstagramAuthHelper.parseCallbackFragment(
            "access_token=IGQVJ_test_token&expires_in=5184000&state=csrf_nonce_123"
        )
        assertTrue(parsed is InstagramCallbackParseResult.Success)
        val ok = parsed as InstagramCallbackParseResult.Success
        assertEquals("IGQVJ_test_token", ok.accessToken)
        assertEquals(5_184_000L, ok.expiresInSeconds)
        assertEquals("csrf_nonce_123", ok.state)
    }

    @Test
    fun parseCallbackFragment_handlesErrorAndEmptyResponses() {
        val err = InstagramAuthHelper.parseCallbackFragment("error=access_denied&state=abc")
        assertTrue(err is InstagramCallbackParseResult.Error)
        assertEquals("access_denied", (err as InstagramCallbackParseResult.Error).message)

        val empty = InstagramAuthHelper.parseCallbackFragment("")
        assertTrue(empty is InstagramCallbackParseResult.Error)
    }

    @Test
    fun buildAuthorizeUrl_includesOfficialInstagramEndpointScopesAndState() {
        val url = InstagramAuthHelper.buildAuthorizeUrl(
            appId = "1234567890",
            redirectUri = "https://worker.example.dev/instagram/callback",
            state = "random_state_xyz"
        )
        assertTrue(url.startsWith("https://www.instagram.com/oauth/authorize?"))
        assertTrue(url.contains("client_id=1234567890"))
        assertTrue(url.contains("instagram_business_content_publish"))
        assertTrue(url.contains("state=random_state_xyz"))
    }

    @Test
    fun isAllowedMetaUploadUrl_enforcesHttpsAndOfficialMetaHosts() {
        assertTrue(InstagramReelsUploader.isAllowedMetaUploadUrl("https://rupload.facebook.com/ig-api-upload/v22.0/12345"))
        assertTrue(InstagramReelsUploader.isAllowedMetaUploadUrl("https://graph.instagram.com/v22.0/me"))
        assertFalse(InstagramReelsUploader.isAllowedMetaUploadUrl("http://rupload.facebook.com/ig-api-upload/v22.0/12345"))
        assertFalse(InstagramReelsUploader.isAllowedMetaUploadUrl("https://evil.example.com/upload"))
        assertFalse(InstagramReelsUploader.isAllowedMetaUploadUrl("https://169.254.169.254/latest/meta-data"))
        assertFalse(InstagramReelsUploader.isAllowedMetaUploadUrl("https://127.0.0.1/upload"))
    }

    @Test
    fun buildReelsCaption_appendsReelsHashtagAndRespectsLimit() {
        val caption = InstagramReelsUploader.buildReelsCaption(
            rawTitle = "Sunset Timelapse",
            rawDescription = "Shot on phone in 4K.",
            rawHashtags = "#travel #sunset"
        )
        assertTrue(caption.contains("Sunset Timelapse"))
        assertTrue(caption.contains("Shot on phone in 4K."))
        assertTrue(caption.contains("#Reels"))

        val existingReels = InstagramReelsUploader.buildReelsCaption(
            rawTitle = "Quick Tip",
            rawDescription = "",
            rawHashtags = "#reels #tips"
        )
        assertFalse(existingReels.contains("#Reels"))

        val hugeCaption = InstagramReelsUploader.buildReelsCaption(
            rawTitle = "A".repeat(3000),
            rawDescription = "B".repeat(500),
            rawHashtags = "#Reels"
        )
        assertTrue(hugeCaption.length <= 2_200)
    }

    @Test
    fun normalizeRedirectUri_appendsCallbackPathAndRejectsNonHttps() {
        assertEquals(
            "https://my-worker.workers.dev/instagram/callback",
            InstagramAuthHelper.normalizeRedirectUri("https://my-worker.workers.dev/")
        )
        assertEquals(
            "https://my-worker.workers.dev/instagram/callback",
            InstagramAuthHelper.normalizeRedirectUri("https://my-worker.workers.dev/instagram/callback")
        )
        assertEquals("", InstagramAuthHelper.normalizeRedirectUri("http://my-worker.workers.dev"))
        assertEquals("", InstagramAuthHelper.normalizeRedirectUri("javascript:alert(1)"))
        assertEquals("", InstagramAuthHelper.normalizeRedirectUri("YOUR_INSTAGRAM_REDIRECT_URI"))
    }

    @Test
    fun parseEmbedUrl_extractsClientIdAndRedirectUri() {
        val embedUrl = "https://www.instagram.com/oauth/authorize?force_reauth=true&client_id=987654321012345&redirect_uri=https%3A%2F%2Fmy-worker.workers.dev%2Finstagram%2Fcallback&response_type=code&scope=instagram_business_basic%2Cinstagram_business_content_publish"
        val parsed = InstagramAuthHelper.parseEmbedUrl(embedUrl)
        assertEquals("987654321012345" to "https://my-worker.workers.dev/instagram/callback", parsed)
        assertEquals(null, InstagramAuthHelper.parseEmbedUrl("https://example.com/no-client-id"))
        assertEquals(null, InstagramAuthHelper.parseEmbedUrl("not a url"))
    }

    @Test
    fun sanitizeAccessToken_cleansBearerPrefixAndRejectsShortOrWhitespaceInputs() {
        val sample = "IGAA_valid_sample_access_token_1234567890"
        assertEquals(sample, InstagramAuthHelper.sanitizeAccessToken("  Bearer \"$sample\"  "))
        assertEquals("", InstagramAuthHelper.sanitizeAccessToken("short"))
        assertEquals("", InstagramAuthHelper.sanitizeAccessToken("IGAA_has space inside_1234567890"))
    }

    @Test
    fun validateReelRequirements_enforcesMetaReelsLimitsAndWarnings() {
        val valid = com.shortspilot.util.VideoUriHelper.validateReelRequirements(
            width = 1080,
            height = 1920,
            durationMs = 30_000L,
            fileSizeBytes = 25 * 1024 * 1024L
        )
        assertTrue(valid.isValid)
        assertTrue(valid.warnings.isEmpty())

        val tooShort = com.shortspilot.util.VideoUriHelper.validateReelRequirements(
            width = 1080,
            height = 1920,
            durationMs = 2_000L,
            fileSizeBytes = 5 * 1024 * 1024L
        )
        assertFalse(tooShort.isValid)

        val tooLarge = com.shortspilot.util.VideoUriHelper.validateReelRequirements(
            width = 1080,
            height = 1920,
            durationMs = 45_000L,
            fileSizeBytes = 1_500_000_000L
        )
        assertFalse(tooLarge.isValid)

        val landscape = com.shortspilot.util.VideoUriHelper.validateReelRequirements(
            width = 1920,
            height = 1080,
            durationMs = 45_000L,
            fileSizeBytes = 20 * 1024 * 1024L
        )
        assertTrue(landscape.isValid)
        assertTrue(landscape.warnings.isNotEmpty())
    }

    @Test
    fun videoStatus_isActiveTransfer_tracksRealUploadStages() {
        assertTrue(com.shortspilot.domain.model.VideoStatus.isActiveTransfer(com.shortspilot.domain.model.VideoStatus.UPLOADING))
        assertTrue(com.shortspilot.domain.model.VideoStatus.isActiveTransfer(com.shortspilot.domain.model.VideoStatus.PROCESSING))
        assertTrue(com.shortspilot.domain.model.VideoStatus.isActiveTransfer(com.shortspilot.domain.model.VideoStatus.PUBLISHING))
        assertFalse(com.shortspilot.domain.model.VideoStatus.isActiveTransfer(com.shortspilot.domain.model.VideoStatus.READY))
        assertFalse(com.shortspilot.domain.model.VideoStatus.isActiveTransfer(com.shortspilot.domain.model.VideoStatus.PUBLISHED))
        assertFalse(com.shortspilot.domain.model.VideoStatus.isActiveTransfer(com.shortspilot.domain.model.VideoStatus.FAILED))
    }

    @Test
    fun formatFileSize_formatsMbAndGbAccurately() {
        assertEquals("0 MB", com.shortspilot.util.VideoUriHelper.formatFileSize(0L))
        assertEquals("10.0 MB", com.shortspilot.util.VideoUriHelper.formatFileSize(10L * 1024L * 1024L))
        assertEquals("1.50 GB", com.shortspilot.util.VideoUriHelper.formatFileSize((1.5 * 1024 * 1024 * 1024).toLong()))
    }
}
