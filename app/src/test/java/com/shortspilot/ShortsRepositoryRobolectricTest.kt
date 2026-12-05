package com.shortspilot

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shortspilot.data.local.AppDatabase
import com.shortspilot.data.preferences.AppPreferences
import com.shortspilot.data.repository.EnqueueResult
import com.shortspilot.data.repository.ShortsRepository
import com.shortspilot.domain.model.VideoStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ShortsRepositoryRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: AppPreferences
    private lateinit var repo: ShortsRepository

    @Before
    fun setup() = runTest {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db.scheduleSlotDao().insertAll(AppDatabase.DEFAULT_SLOTS)
        prefs = AppPreferences(context)
        repo = ShortsRepository(db, prefs)
    }

    @After
    fun tearDown() = runTest {
        prefs.setAiModeEnabled(false)
        prefs.setApplySameMetadataToAll(false)
        prefs.saveDefaultMetadataTemplate("", "", "#Shorts")
        prefs.setConnectedAccount(null, null, null, null, needsReauth = false)
        prefs.setDailyUploadLimit(3)
        db.close()
    }

    @Test
    fun defaultModeNoAiIsEnabledByDefault() = runTest {
        val settings = repo.userSettings.first()
        assertFalse(settings.aiModeEnabled)
        assertFalse(settings.applySameMetadataToAll)
        assertEquals(3, settings.dailyUploadLimit)
    }

    @Test
    fun duplicateProtectionRejectsSameContentHash() = runTest {
        val first = repo.enqueueVideo(
            uri = "content://videos/1",
            contentHash = "sha256-abc",
            displayName = "clip1.mp4",
            durationMs = 15_000L,
            width = 1080,
            height = 1920,
            totalBytes = 4_000_000L
        )
        val second = repo.enqueueVideo(
            uri = "content://videos/1-copy",
            contentHash = "sha256-abc",
            displayName = "clip1_copy.mp4",
            durationMs = 15_000L,
            width = 1080,
            height = 1920,
            totalBytes = 4_000_000L
        )
        assertTrue(first is EnqueueResult.Added)
        assertTrue(second is EnqueueResult.Duplicate)
    }

    @Test
    fun applySameMetadataToAllAutoFillsNewVideosAndProtectsCustomEdits() = runTest {
        repo.saveDefaultMetadataTemplate("Daily Short", "Shared description", "#Shorts #Daily")
        repo.setApplySameMetadataToAll(true)

        val autoAdded = repo.enqueueVideo(
            uri = "content://videos/2",
            contentHash = "hash-2",
            displayName = "clip2.mp4",
            durationMs = 20_000L,
            width = 1080,
            height = 1920
        ) as EnqueueResult.Added
        assertTrue(autoAdded.autoFilledFromTemplate)

        val videoAuto = repo.getVideoById(autoAdded.id)!!
        assertEquals("Daily Short", videoAuto.title)
        assertEquals(VideoStatus.READY, videoAuto.status)
        assertNotNull(videoAuto.scheduledPublishAt)
        assertFalse(videoAuto.hasCustomMetadata)

        // Individually edit a second video
        val secondAdded = repo.enqueueVideo(
            uri = "content://videos/3",
            contentHash = "hash-3",
            displayName = "clip3.mp4",
            durationMs = 25_000L,
            width = 1080,
            height = 1920
        ) as EnqueueResult.Added

        repo.saveMetadataAndMarkReady(
            videoId = secondAdded.id,
            title = "Custom Edited Title",
            description = "Unique desc",
            hashtags = "#Custom",
            isCustomMetadata = true
        )

        // Update default template and apply WITHOUT overwriting custom edits
        repo.saveDefaultMetadataTemplate("Updated Default Title", "New desc", "#Shorts")
        val updatedKeepingCustom = repo.applyDefaultTemplateToQueue(overwriteCustomEdited = false)
        assertEquals(1, updatedKeepingCustom)

        assertEquals("Updated Default Title", repo.getVideoById(autoAdded.id)!!.title)
        assertEquals("Custom Edited Title", repo.getVideoById(secondAdded.id)!!.title)

        // Now explicitly confirm overwriting all videos
        val updatedAll = repo.applyDefaultTemplateToQueue(overwriteCustomEdited = true)
        assertEquals(2, updatedAll)
        assertEquals("Updated Default Title", repo.getVideoById(secondAdded.id)!!.title)
    }

    @Test
    fun connectedChannelAndAvatarPersistAndClearCleanly() = runTest {
        repo.setConnectedAccount(
            email = "creator@example.com",
            channelName = "Creator Lab",
            channelAvatarUrl = "https://yt3.ggpht.com/avatar.jpg",
            channelId = "UC123",
            needsReauth = false
        )
        val connected = repo.userSettings.first()
        assertTrue(connected.isYouTubeConnected)
        assertEquals("Creator Lab", connected.connectedChannelName)
        assertEquals("https://yt3.ggpht.com/avatar.jpg", connected.connectedChannelAvatarUrl)
        assertFalse(connected.authNeedsReauth)

        repo.setAuthNeedsReauth(true)
        assertTrue(repo.userSettings.first().authNeedsReauth)

        repo.setConnectedAccount(null, null, null, null, needsReauth = false)
        val disconnected = repo.userSettings.first()
        assertFalse(disconnected.isYouTubeConnected)
        assertNull(disconnected.connectedChannelName)
        assertNull(disconnected.connectedChannelAvatarUrl)
    }

    @Test
    fun retryFailedVideoReschedulesIntoFutureSlotAndClearsError() = runTest {
        val added = repo.enqueueVideo(
            uri = "content://videos/4",
            contentHash = "hash-4",
            displayName = "clip4.mp4",
            durationMs = 18_000L,
            width = 1080,
            height = 1920
        ) as EnqueueResult.Added

        repo.saveMetadataAndMarkReady(added.id, "Retry Title", "Desc", "#Shorts")
        repo.updateStatus(added.id, VideoStatus.FAILED, "Network drop")

        repo.retryFailedVideo(added.id)
        val retried = repo.getVideoById(added.id)!!
        assertEquals(VideoStatus.READY, retried.status)
        assertNull(retried.errorMessage)
        assertNotNull(retried.scheduledPublishAt)
        assertTrue(retried.scheduledPublishAt!! > System.currentTimeMillis())
    }

    @Test
    fun dailyUploadLimitSupportsUpToFiftyAndExtraScheduleSlots() = runTest {
        repo.setDailyUploadLimit(25)
        assertEquals(25, repo.userSettings.first().dailyUploadLimit)

        repo.setDailyUploadLimit(100)
        assertEquals(50, repo.userSettings.first().dailyUploadLimit)

        val extra = repo.addSlot(17, 30, "Late Afternoon Short")
        assertEquals(4, repo.scheduleSlots.first().size)

        repo.deleteSlot(extra.id)
        assertEquals(3, repo.scheduleSlots.first().size)
    }
}
